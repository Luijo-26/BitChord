/*
 * BitChord: lightweight groove-family classifier from the native analyzer's
 * 16-step bar-aligned onset fingerprints. Used by Automix to detect rhythmic
 * compatibility and clashes across urban, Latin, and electronic genres with
 * zero ML overhead.
 *
 * Copyright (C) 2026 Kushagra Singh
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or (at your
 * option) any later version.
 */

package com.music.bitchord.playback.smart

import kotlin.math.abs

enum class RhythmFamily(val label: String) {
    DEMBOW("dembow"),
    AFRO_DANCEHALL("afro/dancehall"),
    LATIN_PERCUSSION("latin"),
    FOUR_ON_FLOOR("4-on-floor"),
    HALFTIME_GROOVE("halftime"),
    FREE_PULSE("free pulse"),
    UNKNOWN("unknown"),
}

data class RhythmClassification(
    val family: RhythmFamily,
    val confidence: Double,
    val syncopation: Double,
)

object RhythmClassifier {
    private const val STEPS = 16

    fun classify(analysis: TrackAnalysis): RhythmClassification {
        if (!analysis.isUsable || analysis.rhythmProfile.size != STEPS) {
            return RhythmClassification(RhythmFamily.UNKNOWN, 0.0, 0.0)
        }
        val full = analysis.rhythmProfile
        val low = if (analysis.lowRhythmProfile.size == STEPS) analysis.lowRhythmProfile else full

        val maxVal = full.maxOrNull() ?: 0.0
        val minVal = full.minOrNull() ?: 0.0
        val contrast = maxVal - minVal
        val mean = full.average()
        val beatConfidence = analysis.tailBeats?.confidence
            ?: analysis.headBeats?.confidence
            ?: analysis.beatConfidence
        val bpm = analysis.bpm
        val syncopation = (
            full[1] + full[3] + full[6] + full[7] +
                full[10] + full[11] + full[14] + full[15]
            ) / 8.0

        if (beatConfidence < 0.42 || contrast < 0.15 || mean > 0.85) {
            return RhythmClassification(
                family = RhythmFamily.FREE_PULSE,
                confidence = (1.0 - contrast).coerceIn(0.2, 0.9),
                syncopation = syncopation.coerceIn(0.0, 1.0),
            )
        }

        val quarterLow = (low[0] + low[4] + low[8] + low[12]) / 4.0
        val minQuarterLow = minOf(low[0], low[4], low[8], low[12])
        val dembowSnare = (full[3] + full[6] + full[11] + full[14]) / 4.0
        val afroSync = (full[3] + full[6] + full[10] + full[14]) / 4.0
        val backbeat24 = (full[4] + full[12]) / 2.0
        val offbeat8th = (full[2] + full[6] + full[10] + full[14]) / 4.0
        val activeSteps = full.count { it >= 0.35 }
        val tumbaoLow = (low[6] + low[14]) / 2.0
        val halftimeSnare = full[8]

        // 1. Dembow / Reggaetón: boom-ch-boom-chick (four-on-floor low + 3,6,11,14 snare)
        val dembowTempo = bpm in 76.0..132.0 || bpm in 152.0..215.0
        if (dembowTempo &&
            dembowSnare >= 0.48 &&
            quarterLow >= 0.45 &&
            minQuarterLow >= 0.45 &&
            low[0] >= 0.5 &&
            low[8] >= 0.45 &&
            dembowSnare >= backbeat24 * 0.80
        ) {
            val conf = (0.5 * dembowSnare + 0.5 * quarterLow).coerceIn(0.0, 1.0)
            return RhythmClassification(RhythmFamily.DEMBOW, conf, syncopation.coerceIn(0.0, 1.0))
        }

        // 2. Latin percussion (salsa, bachata, merengue, cumbia): dense offbeats or tumbao bass
        if ((activeSteps >= 8 && offbeat8th >= 0.42) ||
            (tumbaoLow >= 0.45 && low[0] < 0.55 && activeSteps >= 6)
        ) {
            val densityScore = (activeSteps / 16.0).coerceIn(0.0, 1.0)
            val conf = (0.5 * maxOf(offbeat8th, tumbaoLow) + 0.5 * densityScore).coerceIn(0.0, 1.0)
            return RhythmClassification(RhythmFamily.LATIN_PERCUSSION, conf, syncopation.coerceIn(0.0, 1.0))
        }

        // 3. Afrobeat / Dancehall: syncopated tresillo/offbeat hits with broken low pulse
        if (bpm in 84.0..132.0 &&
            (afroSync >= 0.45 || dembowSnare >= 0.42) &&
            (minQuarterLow < 0.45 || low[4] < 0.45 || low[12] < 0.45 || low[6] >= 0.45 || low[10] >= 0.45)
        ) {
            val conf = (0.6 * maxOf(afroSync, dembowSnare) + 0.4 * syncopation).coerceIn(0.0, 1.0)
            return RhythmClassification(RhythmFamily.AFRO_DANCEHALL, conf, syncopation.coerceIn(0.0, 1.0))
        }

        // 4. Four-on-the-floor (house, techno, disco, pop dance)
        if (bpm in 106.0..158.0 &&
            minQuarterLow >= 0.50 &&
            quarterLow >= 0.68 &&
            dembowSnare < 0.45
        ) {
            val conf = (0.65 * quarterLow + 0.35 * (1.0 - dembowSnare)).coerceIn(0.0, 1.0)
            return RhythmClassification(RhythmFamily.FOUR_ON_FLOOR, conf, syncopation.coerceIn(0.0, 1.0))
        }

        // 5. Halftime groove (trap, drill, R&B, hip-hop half-feel)
        val kickOneHeavy = bpm < 102.0 && low[0] >= 0.55 && (low[0] - (low[4] + low[12]) * 0.5) >= 0.20
        if ((halftimeSnare >= 0.55 && halftimeSnare > backbeat24 * 1.15) || kickOneHeavy) {
            val snareLead = abs(halftimeSnare - backbeat24).coerceIn(0.0, 1.0)
            val conf = (0.6 * maxOf(halftimeSnare, low[0]) + 0.4 * snareLead).coerceIn(0.0, 1.0)
            return RhythmClassification(RhythmFamily.HALFTIME_GROOVE, conf, syncopation.coerceIn(0.0, 1.0))
        }

        // 6. Fallback
        return when {
            quarterLow >= 0.60 -> RhythmClassification(
                RhythmFamily.FOUR_ON_FLOOR,
                (quarterLow * 0.7).coerceIn(0.0, 1.0),
                syncopation.coerceIn(0.0, 1.0),
            )
            beatConfidence < 0.50 -> RhythmClassification(
                RhythmFamily.FREE_PULSE,
                (1.0 - beatConfidence).coerceIn(0.2, 0.7),
                syncopation.coerceIn(0.0, 1.0),
            )
            else -> RhythmClassification(
                RhythmFamily.UNKNOWN,
                0.0,
                syncopation.coerceIn(0.0, 1.0),
            )
        }
    }

    fun rhythmsClash(a: RhythmFamily, b: RhythmFamily): Boolean {
        if (a == RhythmFamily.UNKNOWN || b == RhythmFamily.UNKNOWN || a == b) return false
        if ((a == RhythmFamily.DEMBOW && b == RhythmFamily.AFRO_DANCEHALL) ||
            (a == RhythmFamily.AFRO_DANCEHALL && b == RhythmFamily.DEMBOW)
        ) {
            return false
        }
        return true
    }
}

package com.music.bitchord.playback.smart

/** Broad rhythmic groove families inferred from native 16-step bar-folded analysis. */
enum class RhythmFamily {
    DEMBOW,
    AFRO_DANCEHALL,
    LATIN_PERCUSSION,
    FOUR_ON_FLOOR,
    HALFTIME_GROOVE,
    FREE_PULSE,
    UNKNOWN,
}

/**
 * Classifies a track's rhythmic family from DSP groove metrics and decides
 * whether two consecutive tracks can hold a beat-locked groove blend or should
 * hand off via a crossover transition instead.
 */
object RhythmClassifier {
    fun classify(analysis: TrackAnalysis): RhythmFamily {
        if (!analysis.isUsable) return RhythmFamily.UNKNOWN
        val bpm = analysis.tailBeats?.bpm ?: analysis.headBeats?.bpm ?: analysis.bpm
        val conf = analysis.tailBeats?.confidence ?: analysis.headBeats?.confidence ?: analysis.beatConfidence
        if (conf < 0.50) return RhythmFamily.FREE_PULSE

        val hasGroove = analysis.pulseRegularity > 0.0 ||
            analysis.dembowSyncopation > 0.0 ||
            analysis.backbeatStrength > 0.0 ||
            analysis.offbeatBassRatio > 0.0
        if (!hasGroove) return RhythmFamily.UNKNOWN

        return when {
            analysis.offbeatBassRatio >= 0.45 && analysis.dembowSyncopation < 0.52 -> RhythmFamily.LATIN_PERCUSSION
            analysis.pulseRegularity >= 0.62 && analysis.dembowSyncopation >= 0.52 && bpm in 76.0..118.0 ->
                RhythmFamily.DEMBOW
            analysis.dembowSyncopation >= 0.52 && analysis.pulseRegularity < 0.62 && bpm in 80.0..128.0 ->
                RhythmFamily.AFRO_DANCEHALL
            analysis.dembowSyncopation >= 0.48 && bpm > 118.0 ->
                RhythmFamily.LATIN_PERCUSSION
            analysis.pulseRegularity >= 0.65 && analysis.dembowSyncopation < 0.52 ->
                RhythmFamily.FOUR_ON_FLOOR
            analysis.backbeatStrength >= 0.45 ->
                RhythmFamily.HALFTIME_GROOVE
            else -> RhythmFamily.UNKNOWN
        }
    }

    fun rhythmsClash(out: RhythmFamily, inn: RhythmFamily): Boolean {
        if (out == inn ||
            out == RhythmFamily.UNKNOWN || inn == RhythmFamily.UNKNOWN ||
            out == RhythmFamily.FREE_PULSE || inn == RhythmFamily.FREE_PULSE
        ) {
            return false
        }
        return when (out to inn) {
            RhythmFamily.DEMBOW to RhythmFamily.AFRO_DANCEHALL,
            RhythmFamily.AFRO_DANCEHALL to RhythmFamily.DEMBOW,
            RhythmFamily.FOUR_ON_FLOOR to RhythmFamily.HALFTIME_GROOVE,
            RhythmFamily.HALFTIME_GROOVE to RhythmFamily.FOUR_ON_FLOOR,
            -> false
            else -> true
        }
    }

    fun prefersSampleDrop(family: RhythmFamily): Boolean =
        family == RhythmFamily.DEMBOW ||
            family == RhythmFamily.AFRO_DANCEHALL ||
            family == RhythmFamily.FOUR_ON_FLOOR ||
            family == RhythmFamily.LATIN_PERCUSSION
}

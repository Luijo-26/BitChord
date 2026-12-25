package com.music.bitchord.playback.smart

import com.music.bitchord.data.settings.AutomixStylePreference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RhythmClassifierTest {

    private fun track(
        bpm: Double,
        full: List<Double>,
        low: List<Double> = full,
        beatConfidence: Double = 0.85,
        key: String = "A minor",
        keyConfidence: Double = 0.85,
        duration: Double = 210.0,
        outroStart: Double = 186.0,
    ) = TrackAnalysis(
        status = TrackAnalysis.STATUS_READY,
        duration = duration,
        bpm = bpm,
        beatInterval = 60.0 / bpm,
        beatConfidence = beatConfidence,
        downbeats = listOf(0.5),
        firstBeat = 0.5,
        key = key,
        keyConfidence = keyConfidence,
        introEndTime = 16.0,
        outroStartTime = outroStart,
        energyCurve = List(240) { EnergySample(it * duration / 240, 0.5) },
        rhythmProfile = full,
        lowRhythmProfile = low,
    )

    private val dembowFull = listOf(
        1.0, 0.1, 0.1, 0.78,
        0.9, 0.1, 0.82, 0.1,
        0.95, 0.1, 0.1, 0.80,
        0.9, 0.1, 0.80, 0.1,
    )
    private val dembowLow = listOf(
        1.0, 0.05, 0.05, 0.15,
        0.85, 0.05, 0.15, 0.05,
        0.95, 0.05, 0.05, 0.15,
        0.85, 0.05, 0.15, 0.05,
    )

    private val afroFull = listOf(
        0.95, 0.1, 0.25, 0.75,
        0.2, 0.1, 0.80, 0.15,
        0.7, 0.1, 0.70, 0.1,
        0.2, 0.1, 0.72, 0.1,
    )
    private val afroLow = listOf(
        1.0, 0.05, 0.1, 0.2,
        0.2, 0.05, 0.55, 0.05,
        0.65, 0.05, 0.55, 0.05,
        0.2, 0.05, 0.2, 0.05,
    )

    private val houseFull = listOf(
        1.0, 0.1, 0.3, 0.1,
        0.95, 0.1, 0.35, 0.1,
        1.0, 0.1, 0.3, 0.1,
        0.95, 0.1, 0.35, 0.1,
    )

    private val latinFull = listOf(
        0.5, 0.2, 0.75, 0.4,
        0.4, 0.2, 0.8, 0.45,
        0.5, 0.2, 0.75, 0.4,
        0.4, 0.2, 0.8, 0.45,
    )
    private val latinLow = listOf(
        0.35, 0.1, 0.3, 0.1,
        0.25, 0.1, 0.85, 0.1,
        0.3, 0.1, 0.3, 0.1,
        0.25, 0.1, 0.85, 0.1,
    )

    private val halftimeFull = listOf(
        1.0, 0.1, 0.15, 0.1,
        0.15, 0.1, 0.15, 0.1,
        0.95, 0.1, 0.15, 0.1,
        0.15, 0.1, 0.15, 0.1,
    )
    private val halftimeLow = listOf(
        1.0, 0.05, 0.1, 0.05,
        0.1, 0.05, 0.1, 0.05,
        0.25, 0.05, 0.1, 0.05,
        0.1, 0.05, 0.1, 0.05,
    )

    @Test
    fun classifiesAllRhythmFamilies() {
        assertEquals(RhythmFamily.UNKNOWN, RhythmClassifier.classify(TrackAnalysis()).family)
        assertEquals(RhythmFamily.DEMBOW, RhythmClassifier.classify(track(96.0, dembowFull, dembowLow)).family)
        assertEquals(RhythmFamily.AFRO_DANCEHALL, RhythmClassifier.classify(track(104.0, afroFull, afroLow)).family)
        assertEquals(RhythmFamily.FOUR_ON_FLOOR, RhythmClassifier.classify(track(124.0, houseFull)).family)
        assertEquals(RhythmFamily.LATIN_PERCUSSION, RhythmClassifier.classify(track(102.0, latinFull, latinLow)).family)
        assertEquals(RhythmFamily.HALFTIME_GROOVE, RhythmClassifier.classify(track(88.0, halftimeFull, halftimeLow)).family)
        assertEquals(
            RhythmFamily.FREE_PULSE,
            RhythmClassifier.classify(track(100.0, List(16) { 0.9 }, beatConfidence = 0.35)).family,
        )
    }

    @Test
    fun detectsCompatibleAndClashingGrooves() {
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.UNKNOWN, RhythmFamily.DEMBOW))
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.DEMBOW, RhythmFamily.DEMBOW))
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.DEMBOW, RhythmFamily.AFRO_DANCEHALL))
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.AFRO_DANCEHALL, RhythmFamily.DEMBOW))
        assertTrue(RhythmClassifier.rhythmsClash(RhythmFamily.DEMBOW, RhythmFamily.FOUR_ON_FLOOR))
        assertTrue(RhythmClassifier.rhythmsClash(RhythmFamily.LATIN_PERCUSSION, RhythmFamily.HALFTIME_GROOVE))
        assertTrue(RhythmClassifier.rhythmsClash(RhythmFamily.FREE_PULSE, RhythmFamily.FOUR_ON_FLOOR))
    }

    @Test
    fun routesCrossoverStrategiesAndPreferences() {
        val base = PairFacts(
            haveAnalysis = true,
            outGrid = true,
            beatLocked = false,
            keysClash = false,
            vocalClash = false,
            soft = false,
            strongEntry = false,
            runwaySec = 60.0,
            barsAvailable = 8,
            outId = "out",
            inId = "in",
            rhythmsClash = true,
            outRhythm = RhythmFamily.DEMBOW,
            inRhythm = RhythmFamily.FOUR_ON_FLOOR,
        )

        val melodic = MixStrategy.select(base)
        assertEquals("crossover", melodic.strategy)
        assertEquals(MixStyleId.MELODIC_BRIDGE, melodic.style.id)

        val tension = MixStrategy.select(base.copy(keysClash = true))
        assertEquals(MixStyleId.TENSION_CUT, tension.style.id)

        val buildup = MixStrategy.select(base.copy(strongEntry = true))
        assertEquals(MixStyleId.SAMPLE_BUILDUP_DROP, buildup.style.id)

        val club = MixStrategy.select(base.copy(stylePreference = AutomixStylePreference.CLUB_DJ))
        assertEquals(MixStyleId.SAMPLE_BUILDUP_DROP, club.style.id)

        val smoothVocal = MixStrategy.select(
            base.copy(
                beatLocked = true,
                rhythmsClash = false,
                vocalClash = true,
                stylePreference = AutomixStylePreference.SMOOTH,
            ),
        )
        assertEquals(MixStyleId.VOCAL_BRIDGE, smoothVocal.style.id)
    }

    @Test
    fun plannerPopulatesRhythmLabelsInTransitionPlan() {
        val dembow = track(96.0, dembowFull, dembowLow)
        val houseStrong = track(126.0, houseFull)
        val strongMix = MixPlanner.plan(
            MixPlanInput(
                out = dembow,
                into = houseStrong,
                outId = "dembow-1",
                inId = "house-1",
                outDurationSec = dembow.duration,
                inDurationSec = houseStrong.duration,
                earliestOutSec = 0.0,
            ),
        )
        assertEquals("crossover", strongMix.decision.strategy)
        assertEquals(MixStyleId.SAMPLE_BUILDUP_DROP, strongMix.style.id)
        val strongPlan = MixPlanner.toTransitionPlan(strongMix)
        assertEquals("dembow", strongPlan.outRhythm)
        assertEquals("4-on-floor", strongPlan.inRhythm)

        val houseSoftIntro = houseStrong.copy(
            energyCurve = List(240) { i ->
                val e = if (i < 40) 0.25 else 0.9
                EnergySample(i * houseStrong.duration / 240, e)
            },
        )
        val softMix = MixPlanner.plan(
            MixPlanInput(
                out = dembow,
                into = houseSoftIntro,
                outId = "dembow-1",
                inId = "house-2",
                outDurationSec = dembow.duration,
                inDurationSec = houseSoftIntro.duration,
                earliestOutSec = 0.0,
            ),
        )
        assertEquals("crossover", softMix.decision.strategy)
        assertEquals(MixStyleId.MELODIC_BRIDGE, softMix.style.id)
    }

    @Test
    fun reverbLaneHasValidBoundsAcrossCrossoverStyles() {
        val styles = listOf(
            MixStyleId.MELODIC_BRIDGE,
            MixStyleId.TENSION_CUT,
            MixStyleId.SAMPLE_BUILDUP_DROP,
            MixStyleId.BREAKDOWN_HANDOFF,
            MixStyleId.VOCAL_BRIDGE,
        )
        for (id in styles) {
            val style = MixStyles[id]
            assertTrue(style.reverbs, "${id.id} should define a reverb lane")
            val peak = listOf(0.0, 0.25, 0.48, 0.55, 0.6, 0.75, 1.0)
                .maxOf { MixStyles.value(style, outgoing = true, MixLane.REVERB, it) }
            assertTrue(peak > 0.2 && peak <= 1.0, "${id.id} reverb peak=$peak")
        }
    }
}

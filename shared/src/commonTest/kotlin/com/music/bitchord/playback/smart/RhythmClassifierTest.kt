package com.music.bitchord.playback.smart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RhythmClassifierTest {
    private fun track(
        bpm: Double = 100.0,
        conf: Double = 0.85,
        pulse: Double = 0.0,
        dembow: Double = 0.0,
        backbeat: Double = 0.0,
        offBass: Double = 0.0,
        status: String = TrackAnalysis.STATUS_READY,
    ) = TrackAnalysis(
        status = status,
        duration = 200.0,
        bpm = bpm,
        beatInterval = 60.0 / bpm,
        beatConfidence = conf,
        downbeats = listOf(0.5),
        firstBeat = 0.5,
        pulseRegularity = pulse,
        dembowSyncopation = dembow,
        backbeatStrength = backbeat,
        offbeatBassRatio = offBass,
    )

    @Test
    fun classifiesAllSevenRhythmFamilies() {
        assertEquals(
            RhythmFamily.DEMBOW,
            RhythmClassifier.classify(track(bpm = 95.0, pulse = 0.85, dembow = 0.65, backbeat = 0.30, offBass = 0.20)),
        )
        assertEquals(
            RhythmFamily.AFRO_DANCEHALL,
            RhythmClassifier.classify(track(bpm = 106.0, pulse = 0.40, dembow = 0.60, backbeat = 0.30, offBass = 0.15)),
        )
        assertEquals(
            RhythmFamily.LATIN_PERCUSSION,
            RhythmClassifier.classify(track(bpm = 90.0, pulse = 0.35, dembow = 0.15, backbeat = 0.50, offBass = 0.58)),
        )
        assertEquals(
            RhythmFamily.LATIN_PERCUSSION,
            RhythmClassifier.classify(track(bpm = 132.0, pulse = 0.50, dembow = 0.55, backbeat = 0.25, offBass = 0.20)),
        )
        assertEquals(
            RhythmFamily.FOUR_ON_FLOOR,
            RhythmClassifier.classify(track(bpm = 126.0, pulse = 0.90, dembow = 0.05, backbeat = 0.80, offBass = 0.05)),
        )
        assertEquals(
            RhythmFamily.HALFTIME_GROOVE,
            RhythmClassifier.classify(track(bpm = 74.0, pulse = 0.35, dembow = 0.10, backbeat = 0.70, offBass = 0.10)),
        )
        assertEquals(
            RhythmFamily.FREE_PULSE,
            RhythmClassifier.classify(track(bpm = 100.0, conf = 0.35, pulse = 0.80, dembow = 0.60)),
        )
        assertEquals(RhythmFamily.UNKNOWN, RhythmClassifier.classify(TrackAnalysis()))
        assertEquals(RhythmFamily.UNKNOWN, RhythmClassifier.classify(track(bpm = 120.0)))
    }

    @Test
    fun keepsReggaetonWithSyncopatedSubBassInDembowFamily() {
        val reggaetonWithOffBass = track(
            bpm = 96.0,
            pulse = 0.82,
            dembow = 0.65,
            backbeat = 0.30,
            offBass = 0.50,
        )
        assertEquals(RhythmFamily.DEMBOW, RhythmClassifier.classify(reggaetonWithOffBass))
    }

    @Test
    fun detectsCompatibleAndClashingPairs() {
        for (family in RhythmFamily.entries) {
            assertFalse(RhythmClassifier.rhythmsClash(family, family))
            assertFalse(RhythmClassifier.rhythmsClash(family, RhythmFamily.UNKNOWN))
            assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.UNKNOWN, family))
            assertFalse(RhythmClassifier.rhythmsClash(family, RhythmFamily.FREE_PULSE))
            assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.FREE_PULSE, family))
        }
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.DEMBOW, RhythmFamily.AFRO_DANCEHALL))
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.AFRO_DANCEHALL, RhythmFamily.DEMBOW))
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.FOUR_ON_FLOOR, RhythmFamily.HALFTIME_GROOVE))
        assertFalse(RhythmClassifier.rhythmsClash(RhythmFamily.HALFTIME_GROOVE, RhythmFamily.FOUR_ON_FLOOR))

        assertTrue(RhythmClassifier.rhythmsClash(RhythmFamily.DEMBOW, RhythmFamily.FOUR_ON_FLOOR))
        assertTrue(RhythmClassifier.rhythmsClash(RhythmFamily.DEMBOW, RhythmFamily.LATIN_PERCUSSION))
        assertTrue(RhythmClassifier.rhythmsClash(RhythmFamily.LATIN_PERCUSSION, RhythmFamily.FOUR_ON_FLOOR))
        assertTrue(RhythmClassifier.rhythmsClash(RhythmFamily.AFRO_DANCEHALL, RhythmFamily.HALFTIME_GROOVE))
    }

    @Test
    fun flagsFamiliesThatPreferSampleDrop() {
        assertTrue(RhythmClassifier.prefersSampleDrop(RhythmFamily.DEMBOW))
        assertTrue(RhythmClassifier.prefersSampleDrop(RhythmFamily.AFRO_DANCEHALL))
        assertTrue(RhythmClassifier.prefersSampleDrop(RhythmFamily.FOUR_ON_FLOOR))
        assertTrue(RhythmClassifier.prefersSampleDrop(RhythmFamily.LATIN_PERCUSSION))
        assertFalse(RhythmClassifier.prefersSampleDrop(RhythmFamily.HALFTIME_GROOVE))
        assertFalse(RhythmClassifier.prefersSampleDrop(RhythmFamily.FREE_PULSE))
        assertFalse(RhythmClassifier.prefersSampleDrop(RhythmFamily.UNKNOWN))
    }
}

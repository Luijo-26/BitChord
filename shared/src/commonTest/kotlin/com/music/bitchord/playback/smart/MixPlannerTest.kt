package com.music.bitchord.playback.smart

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The desktop player's planner.test.ts, on the phone's analysis: the two must mix a pair the same way. */
class MixPlannerTest {
    private fun analysis(
        bpm: Double = 120.0,
        duration: Double = 240.0,
        outroStart: Double = 216.0,
        contentEnd: Double = 0.0,
        audibleStart: Double? = null,
        tailBeats: BeatSide? = null,
        vocals: List<CurveWindow> = emptyList(),
    ) = TrackAnalysis(
        status = TrackAnalysis.STATUS_READY,
        duration = duration,
        bpm = bpm,
        beatInterval = 60 / bpm,
        beatConfidence = 0.9,
        downbeats = listOf(0.5),
        firstBeat = 0.5,
        key = "A minor",
        keyConfidence = 0.9,
        audibleStartTime = audibleStart,
        introEndTime = 16.0,
        outroStartTime = outroStart,
        contentEndTime = contentEnd,
        energyCurve = List(240) { EnergySample(it * duration / 240, 0.5) },
        tailBeats = tailBeats,
        vocalWindows = vocals,
    )

    private fun beats(confidence: Double) = BeatSide(emptyList(), emptyList(), 120.0, confidence)

    /** A vocal curve over [start, start + sec) at [level]. */
    private fun sung(start: Double, sec: Int, level: Float) = CurveWindow(start, 10.0, FloatArray(sec * 10) { level })

    private fun plan(
        out: TrackAnalysis,
        into: TrackAnalysis,
        earliest: Double = 0.0,
        seamReason: String? = null,
    ) = MixPlanner.plan(
        MixPlanInput(
            out = out, into = into, outId = "a", inId = "b",
            outDurationSec = out.duration, inDurationSec = into.duration,
            earliestOutSec = earliest, maxBars = 16, seamReason = seamReason,
        ),
    )

    private fun facts(
        haveAnalysis: Boolean = true,
        outGrid: Boolean = true,
        beatLocked: Boolean = true,
        keysClash: Boolean = false,
        vocalClash: Boolean = false,
        soft: Boolean = false,
        strongEntry: Boolean = false,
        runwaySec: Double = 60.0,
        barsAvailable: Int = 10,
        inId: String = "b",
        hasMelodicIntro: Boolean = false,
        vocalIntro: Boolean = false,
        stemsReady: Boolean = false,
        vocalsStemReady: Boolean = false,
        outRhythm: RhythmFamily = RhythmFamily.UNKNOWN,
        inRhythm: RhythmFamily = RhythmFamily.UNKNOWN,
        rhythmClash: Boolean = false,
        loopBridgeReady: Boolean = false,
        sampleBuildupReady: Boolean = false,
    ) = PairFacts(
        haveAnalysis = haveAnalysis,
        outGrid = outGrid,
        beatLocked = beatLocked,
        keysClash = keysClash,
        vocalClash = vocalClash,
        soft = soft,
        strongEntry = strongEntry,
        runwaySec = runwaySec,
        barsAvailable = barsAvailable,
        outId = "a",
        inId = inId,
        hasMelodicIntro = hasMelodicIntro,
        vocalIntro = vocalIntro,
        stemsReady = stemsReady,
        vocalsStemReady = vocalsStemReady,
        outRhythm = outRhythm,
        inRhythm = inRhythm,
        rhythmClash = rhythmClash,
        loopBridgeReady = loopBridgeReady,
        sampleBuildupReady = sampleBuildupReady,
    )

    private fun close(expected: Double, actual: Double, tolerance: Double = 1e-6) =
        assertTrue(abs(expected - actual) <= tolerance, "expected $expected, got $actual")

    // ---- the strategy ------------------------------------------------------------------------

    @Test
    fun joinsGaplessWithTooLittleRoomAndCrossfadesWithoutAnalysis() {
        assertEquals(MixStyleId.SEAM, MixStrategy.select(facts(runwaySec = 1.0)).style.id)
        assertEquals(MixStyleId.CROSSFADE, MixStrategy.select(facts(haveAnalysis = false)).style.id)
    }

    @Test
    fun routesEachKindOfPairToItsStrategy() {
        assertEquals("groove", MixStrategy.select(facts()).strategy)
        assertEquals("groove-clash", MixStrategy.select(facts(keysClash = true)).strategy)
        assertEquals(MixStyleId.BEAT_ECHO_OUT, MixStrategy.select(facts(vocalClash = true)).style.id)
        assertEquals("phrase", MixStrategy.select(facts(beatLocked = false)).strategy)
        assertEquals(MixStyleId.ECHO_OUT, MixStrategy.select(facts(beatLocked = false, vocalClash = true)).style.id)
        assertEquals(MixStyleId.SOFT_LANDING, MixStrategy.select(facts(soft = true)).style.id)
        assertEquals(MixStyleId.CROSSFADE, MixStrategy.select(facts(outGrid = false, beatLocked = false)).style.id)
    }

    @Test
    fun breaksATieByThePairTheSameWayEveryTime() {
        val picks = mutableSetOf<MixStyleId>()
        for (inId in listOf("b", "c", "d", "e", "f", "g")) {
            val first = MixStrategy.select(facts(inId = inId)).selected
            assertEquals(first, MixStrategy.select(facts(inId = inId)).selected)
            picks += first
        }
        assertEquals(setOf(MixStyleId.BASS_SWAP, MixStyleId.FILTER_SWEEP), picks)
        // djb2("a:b"), unsigned: the desktop's number, so a pair mixes the same on both
        assertEquals(193484642L, MixStrategy.pairHash("a", "b"))
    }

    @Test
    fun prefersTheEarlyHandoverWhenTheNextSongComesInStrong() {
        assertEquals(MixStyleId.EARLY_HANDOVER, MixStrategy.select(facts(strongEntry = true)).selected)
    }

    @Test
    fun swapsALongStyleForAShorterOneWhenItsBarsDoNotFit() {
        val d = MixStrategy.select(facts(barsAvailable = 4))
        assertEquals(MixStyleId.QUICK_SWAP, d.style.id)
        assertTrue(d.substitute!!.startsWith("short-runway ") && d.substitute!!.endsWith(" → quick-swap"))
    }

    // ---- the planner -------------------------------------------------------------------------

    @Test
    fun beatMatchesAPairOneTempoApartOnTheOutgoingPhrase() {
        val p = plan(analysis(), analysis(bpm = 118.0))
        assertTrue(p.style.beatMatched)
        close(120.0 / 118.0, p.rate)
        assertTrue(p.durationSec <= 20)
        // 8 bars at 120 BPM: 16 s
        assertEquals(8, p.bars)
        // on a phrase of the outgoing grid (8 bars = 16 s from the downbeat at 0.5)
        val phrases = (p.mixOutSec - 0.5) / 16
        close(0.0, phrases - Math.round(phrases))
        assertTrue(p.mixOutSec + p.durationSec <= 240)
    }

    @Test
    fun capsABlendAtAQuarterOfAShortSong() {
        val p = plan(analysis(duration = 40.0, outroStart = 36.0), analysis())
        assertTrue(p.durationSec <= 10, "${p.durationSec}")
    }

    @Test
    fun placesAPairItCannotStretchOnThePhraseAtTheIncomingTempo() {
        val p = plan(analysis(), analysis(bpm = 90.0))
        assertEquals("phrase", p.decision.strategy)
        assertEquals(1.0, p.rate)
    }

    @Test
    fun givesALoosePulseSongASoftLandingIntoItsAudibleEnd() {
        val out = analysis(tailBeats = beats(0.4), contentEnd = 231.0)
        val into = analysis(audibleStart = 1.2)
        val p = plan(out, into)
        assertEquals(MixStyleId.SOFT_LANDING, p.style.id)
        close(231 - 0.3, p.mixOutSec + p.durationSec)
        close(1.2, p.mixInSec)
    }

    @Test
    fun joinsTwoSongsFromOneAlbumGaplessWhenTold() {
        val p = plan(analysis(contentEnd = 238.0), analysis(), seamReason = "same album")
        assertEquals(MixStyleId.SEAM, p.style.id)
        assertTrue(p.durationSec < 0.2)
        close(238 - 0.08, p.mixOutSec)
    }

    @Test
    fun keepsTwoVocalsFromOverlapping() {
        val out = analysis(vocals = listOf(sung(170.0, 70, 0.6f)))
        val into = analysis(vocals = listOf(sung(0.0, 45, 0.6f)))
        val p = plan(out, into)
        assertTrue(p.facts.vocalClash)
        assertEquals("groove-clash", p.decision.strategy)
    }

    @Test
    fun neverStartsEarlierThanTheEarliestPointItIsGiven() {
        val p = plan(analysis(), analysis(), earliest = 230.0)
        assertTrue(p.mixOutSec >= 230)
        assertTrue(p.mixOutSec + p.durationSec <= 240)
    }

    @Test
    fun anUnanalysedPairCrossfadesAtTheEnd() {
        val p = plan(analysis(), TrackAnalysis())
        assertEquals(MixStyleId.CROSSFADE, p.style.id)
        close(240 - 0.3, p.mixOutSec + p.durationSec)
    }

    @Test
    fun readsKeysOntoTheCamelotWheel() {
        assertEquals(8 to true, MixPlanner.camelot("A minor"))
        assertEquals(8 to false, MixPlanner.camelot("C major"))
        assertEquals(4 to true, MixPlanner.camelot("F minor"))
        assertEquals(2 to false, MixPlanner.camelot("F♯ major"))
        assertEquals(0.0, MixPlanner.camelotScore(8 to true, 4 to true))
    }

    @Test
    fun anEchoOutCuesTheIncomingSongAndStartsItPartWayIn() {
        val out = analysis(vocals = listOf(sung(170.0, 70, 0.6f)))
        val into = analysis(bpm = 90.0, vocals = listOf(sung(0.0, 45, 0.6f)))
        val p = plan(out, into)
        assertEquals(MixStyleId.ECHO_OUT, p.style.id)
        val t = MixPlanner.toTransitionPlan(p)
        assertEquals(0.4, t.inStartFraction)
        assertTrue(t.echoSeconds > 0 && t.echoSeconds <= MAX_ECHO_SECONDS)
        assertEquals(TransitionStyle.DJ_FILTER, t.transitionStyle)
    }

    /** A level curve at 10 frames a second from [start]: [levels] in order, each for [sec] seconds. */
    private fun levels(start: Double, vararg levels: Pair<Double, Int>) = CurveWindow(
        start,
        10.0,
        levels.flatMap { (level, sec) -> List(sec * 10) { level.toFloat() } }.toFloatArray(),
    )

    @Test
    fun aGaplessJoinKeepsASoftIntroAndSkipsOnlySilence() {
        // Two seconds of silence, six of a soft intro 30 dB down, then the song.
        val soft = analysis(audibleStart = 8.0).copy(
            levelWindows = listOf(levels(0.0, 0.0 to 2, 0.45 to 6, 0.95 to 22)),
        )
        val p = plan(analysis(contentEnd = 238.0), soft, seamReason = "same album")
        assertEquals(MixStyleId.SEAM, p.style.id)
        close(2.0, p.mixInSec)
    }

    @Test
    fun aSongsSoundEndsAtItsLastAudibleMomentNotItsLastLoudOne() {
        // A fade-out to the end of the file: still sound, so the join waits for it.
        val fading = analysis(contentEnd = 225.0).copy(
            levelWindows = listOf(levels(0.0, 0.95 to 30), levels(210.0, 0.95 to 15, 0.4 to 15)),
        )
        val p = plan(fading, analysis(), seamReason = "same album")
        assertTrue(p.mixOutSec > 239.0, "joined at ${p.mixOutSec}")
    }

    // ---- the lanes ---------------------------------------------------------------------------

    @Test
    fun holdsTheEndsAndSweepsAFilterInReferences() {
        val keys = MixStyles[MixStyleId.FILTER_HANDOVER].out[MixLane.HP]
        assertEquals(20.0, MixStyles.laneValue(MixLane.HP, keys, 0.0))
        close(1800.0, MixStyles.laneValue(MixLane.HP, keys, 1.0))
        // halfway in references between 20 and 1800 Hz is their geometric mean
        close(sqrt(20.0 * 1800), MixStyles.laneValue(MixLane.HP, keys, 0.5))
        assertEquals(20.0, MixStyles.laneValue(MixLane.HP, null, 0.5))
    }

    @Test
    fun crossesGainsAtEqualPower() {
        val style = MixStyles[MixStyleId.BASS_SWAP]
        val out = MixStyles.value(style, true, MixLane.GAIN, 0.5)
        val into = MixStyles.value(style, false, MixLane.GAIN, 0.5)
        close(1.0, out * out + into * into)
    }

    @Test
    fun aMidSongOutroDoesNotPullTheMixIntoTheMiddle() {
        // the analyzer read an energy dip at 1:40 of a 4:00 song as its outro
        val p = plan(analysis(outroStart = 100.0, tailBeats = beats(0.9)), analysis())
        assertTrue(p.mixOutSec >= 0.75 * 240, "mixed at ${p.mixOutSec}")
        assertTrue(p.mixOutSec + p.durationSec <= 240)
        // ridden into the end instead, as with no outro at all
        assertTrue(p.mixOutSec + p.durationSec >= 240 - 0.3 - 2 * 2.0 - 16 * 2.0, "ended at ${p.mixOutSec + p.durationSec}")
    }

    @Test
    fun everyMixStartsInTheLastQuarter() {
        for (duration in listOf(40.0, 90.0, 180.0, 240.0, 420.0)) {
            for (outro in listOf(0.0, 0.3, 0.5, 0.7, 0.9).map { it * duration }) {
                for (tail in listOf(null, beats(0.3), beats(0.9))) {
                    val p = plan(analysis(duration = duration, outroStart = outro, tailBeats = tail), analysis())
                    assertTrue(
                        p.mixOutSec >= 0.75 * duration - 1e-6,
                        "${p.style.id} on a ${duration}s song, outro $outro: mixed at ${p.mixOutSec}",
                    )
                }
            }
        }
    }

    // ---- crossover & manual style selection --------------------------------------------------

    @Test
    fun routesNonBeatLockedPairsToCrossoverStrategies() {
        val melodic = MixStrategy.select(facts(beatLocked = false, hasMelodicIntro = true))
        assertEquals("crossover", melodic.strategy)
        assertEquals(MixStyleId.MELODIC_BRIDGE, melodic.selected)

        val breakdown = MixStrategy.select(facts(beatLocked = false, keysClash = false, stemsReady = true))
        assertEquals("crossover", breakdown.strategy)
        assertEquals(MixStyleId.BREAKDOWN_HANDOFF, breakdown.selected)

        val vocal = MixStrategy.select(
            facts(beatLocked = false, keysClash = true, vocalIntro = true, vocalsStemReady = true),
        )
        assertEquals("crossover", vocal.strategy)
        assertEquals(MixStyleId.VOCAL_BRIDGE, vocal.selected)

        val tension = MixStrategy.select(facts(beatLocked = false, keysClash = true, strongEntry = true))
        assertEquals("crossover", tension.strategy)
        assertEquals(MixStyleId.TENSION_CUT, tension.selected)
    }

    @Test
    fun detectsLowEndIntroDropAndAlignsOntoBassSwap() {
        val reggaeton = analysis(bpm = 95.0)
        val lowCurve = List(60) { i ->
            val t = i * 0.5
            EnergySample(t, if (t < 6.0) 0.1 else 0.9)
        }
        val bachata = analysis(bpm = 130.0).copy(
            downbeats = listOf(0.5, 2.35, 4.19, 6.04),
            lowEnergyCurve = lowCurve,
            energyCurve = List(240) { i ->
                val t = i.toDouble()
                EnergySample(t, if (t < 6.0) 0.35 else 0.9)
            },
        )
        val p = plan(reggaeton, bachata)
        assertEquals("crossover", p.decision.strategy)
        assertEquals(MixStyleId.MELODIC_BRIDGE, p.style.id)
        assertTrue(p.facts.hasMelodicIntro)
        assertEquals(1.0, p.rate)

        val detectedDrop = MixPlanner.introDropSec(bachata, 0.0, MixPlanner.gridFor(bachata, outgoing = false), bachata.duration)
        assertTrue(detectedDrop != null, "expected intro drop to be detected")
        close(6.04, detectedDrop!!, tolerance = 0.05)

        val dropInMix = p.mixInSec + ((p.bassSwapAt ?: 0.75) * p.durationSec - p.inStartDelaySec)
        close(detectedDrop, dropInMix, tolerance = 0.15)
        val t = MixPlanner.toTransitionPlan(p)
        close(p.inStartDelaySec / p.durationSec, t.inStartFraction, tolerance = 1e-6)
    }

    @Test
    fun scalesEchoDelayByEchoDivisionAndFlagsUsesStems() {
        fun forced(id: MixStyleId) = MixPlanner.toTransitionPlan(
            MixPlanner.plan(
                MixPlanInput(
                    out = analysis(bpm = 120.0),
                    into = analysis(bpm = 120.0),
                    outId = "a",
                    inId = "b",
                    outDurationSec = 240.0,
                    inDurationSec = 240.0,
                    earliestOutSec = 0.0,
                    forcedStyle = id,
                ),
            ),
        )
        close(0.375, forced(MixStyleId.MELODIC_BRIDGE).echoSeconds, tolerance = 1e-6)
        close(0.375, forced(MixStyleId.TENSION_CUT).echoSeconds, tolerance = 1e-6)
        close(0.5, forced(MixStyleId.ECHO_OUT).echoSeconds, tolerance = 1e-6)
        close(0.5, forced(MixStyleId.BEAT_ECHO_OUT).echoSeconds, tolerance = 1e-6)

        assertTrue(forced(MixStyleId.MELODIC_BRIDGE).usesStems)
        assertTrue(forced(MixStyleId.BREAKDOWN_HANDOFF).usesStems)
        assertTrue(forced(MixStyleId.VOCAL_BRIDGE).usesStems)
        assertEquals(false, forced(MixStyleId.TENSION_CUT).usesStems)
        assertEquals(false, forced(MixStyleId.CROSSFADE).usesStems)
        assertEquals(false, forced(MixStyleId.ECHO_OUT).usesStems)
    }

    @Test
    fun forcedStyleOverridesStrategyForAllStylesWithUnreachableTempiOrMissingGrids() {
        for (id in MixStyleId.entries) {
            val unreachable = MixPlanner.plan(
                MixPlanInput(
                    out = analysis(bpm = 95.0),
                    into = analysis(bpm = 130.0),
                    outId = "a",
                    inId = "b",
                    outDurationSec = 240.0,
                    inDurationSec = 240.0,
                    earliestOutSec = 0.0,
                    forcedStyle = id,
                ),
            )
            assertEquals(id, unreachable.style.id)
            assertEquals("manual", unreachable.decision.strategy)
            assertEquals(1.0, unreachable.rate)

            val noGrid = MixPlanner.plan(
                MixPlanInput(
                    out = TrackAnalysis(),
                    into = TrackAnalysis(),
                    outId = "a",
                    inId = "b",
                    outDurationSec = 240.0,
                    inDurationSec = 240.0,
                    earliestOutSec = 0.0,
                    forcedStyle = id,
                ),
            )
            assertEquals(id, noGrid.style.id)
            assertEquals("manual", noGrid.decision.strategy)
            assertEquals(1.0, noGrid.rate)
            assertTrue(noGrid.durationSec >= 0.0)
        }
    }

    @Test
    fun allMixStylesEvaluateFiniteBoundedValues() {
        for (id in MixStyleId.entries) {
            val style = MixStyles[id]
            for (outgoing in listOf(true, false)) {
                for (lane in MixLane.entries) {
                    for (x in listOf(0.0, 0.25, 0.5, 0.75, 1.0)) {
                        val v = MixStyles.value(style, outgoing, lane, x)
                        assertTrue(v.isFinite(), "$id outgoing=$outgoing $lane@$x was $v")
                        when (lane) {
                            MixLane.GAIN, MixLane.ECHO, MixLane.REVERB,
                            MixLane.STEM_DRUMS, MixLane.STEM_BASS, MixLane.STEM_OTHER, MixLane.STEM_VOCALS,
                            -> assertTrue(v in 0.0..1.0, "$id outgoing=$outgoing $lane@$x out of 0..1: $v")
                            MixLane.LOW, MixLane.MID, MixLane.HIGH ->
                                assertTrue(v in -36.0..12.0, "$id outgoing=$outgoing $lane@$x out of dB range: $v")
                            MixLane.HP, MixLane.LP ->
                                assertTrue(v in 20.0..20000.0, "$id outgoing=$outgoing $lane@$x out of Hz range: $v")
                        }
                    }
                }
            }
        }
    }

    // ---- Phase 2: groove clash & loop/sample-buildup routing --------------------------------

    @Test
    fun rhythmClashRoutesBeatLockedPairsToGrooveClash() {
        val withSampleDrop = MixStrategy.select(facts(beatLocked = true, rhythmClash = true, sampleBuildupReady = true))
        assertEquals("groove-clash", withSampleDrop.strategy)
        assertEquals(MixStyleId.SAMPLE_BUILDUP_DROP, withSampleDrop.selected)

        val withoutLoop = MixStrategy.select(facts(beatLocked = true, rhythmClash = true, sampleBuildupReady = false))
        assertEquals("groove-clash", withoutLoop.strategy)
        assertTrue(withoutLoop.selected == MixStyleId.QUICK_SWAP || withoutLoop.selected == MixStyleId.BEAT_ECHO_OUT)
    }

    @Test
    fun crossoverRoutesToLoopBridgeOrSampleBuildupDrop() {
        val bridge = MixStrategy.select(
            facts(beatLocked = false, keysClash = false, rhythmClash = false, loopBridgeReady = true),
        )
        assertEquals("crossover", bridge.strategy)
        assertEquals(MixStyleId.LOOP_BRIDGE, bridge.selected)

        val clashDrop = MixStrategy.select(
            facts(beatLocked = false, rhythmClash = true, loopBridgeReady = true, sampleBuildupReady = true),
        )
        assertEquals("crossover", clashDrop.strategy)
        assertEquals(MixStyleId.SAMPLE_BUILDUP_DROP, clashDrop.selected)

        val dembowDrop = MixStrategy.select(
            facts(
                beatLocked = false,
                outRhythm = RhythmFamily.DEMBOW,
                inRhythm = RhythmFamily.AFRO_DANCEHALL,
                sampleBuildupReady = true,
            ),
        )
        assertEquals("crossover", dembowDrop.strategy)
        assertEquals(MixStyleId.SAMPLE_BUILDUP_DROP, dembowDrop.selected)
    }

    @Test
    fun flagsUsesLoopOnlyForLoopRendererStyles() {
        for (id in MixStyleId.entries) {
            val t = MixPlanner.toTransitionPlan(
                MixPlanner.plan(
                    MixPlanInput(
                        out = analysis(bpm = 120.0),
                        into = analysis(bpm = 120.0),
                        outId = "a",
                        inId = "b",
                        outDurationSec = 240.0,
                        inDurationSec = 240.0,
                        earliestOutSec = 0.0,
                        forcedStyle = id,
                    ),
                ),
            )
            val expected = id == MixStyleId.LOOP_BRIDGE || id == MixStyleId.SAMPLE_BUILDUP_DROP
            assertEquals(expected, t.usesLoop, "usesLoop mismatch for $id")
        }
    }

    @Test
    fun endToEndPlanDetectsRhythmClashAtMatchingTempo() {
        val dembow = analysis(bpm = 110.0).copy(
            pulseRegularity = 0.85,
            dembowSyncopation = 0.65,
            backbeatStrength = 0.30,
            offbeatBassRatio = 0.12,
        )
        val house = analysis(bpm = 110.0).copy(
            pulseRegularity = 0.90,
            dembowSyncopation = 0.05,
            backbeatStrength = 0.85,
            offbeatBassRatio = 0.02,
        )
        val p = plan(dembow, house)
        assertEquals(RhythmFamily.DEMBOW, p.facts.outRhythm)
        assertEquals(RhythmFamily.FOUR_ON_FLOOR, p.facts.inRhythm)
        assertTrue(p.facts.rhythmClash)
        assertEquals("groove-clash", p.decision.strategy)
    }
}

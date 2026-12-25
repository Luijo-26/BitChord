package com.music.bitchord.playback

import androidx.media3.common.util.UnstableApi
import com.music.bitchord.playback.audio.AudioBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

@UnstableApi
class TransitionFilterReverbTest {

    @Test
    fun parkedReverbPassesAudioThroughUnchanged() {
        val processor = TransitionFilterProcessor()
        processor.configure(44_100, 2)
        val block = AudioBlock(channelCount = 2, capacityFrames = 256)
        block.reset(256)
        block.samples[0] = 0.75f
        block.samples[1] = -0.5f

        processor.process(block)

        assertFalse(processor.isReverbing)
        assertEquals(0.75f, block.samples[0], 1e-6f)
        assertEquals(-0.5f, block.samples[1], 1e-6f)
        assertEquals(0f, block.samples[200], 1e-6f)
    }

    @Test
    fun schroederReverbProducesFiniteNonZeroTailAndResetsCleanly() {
        val processor = TransitionFilterProcessor()
        processor.configure(44_100, 2)
        processor.setReverb(send = 0.8f, dry = 1.0f)
        assertTrue(processor.isReverbing)

        // Feed a short impulse burst so the send ramp reaches non-zero levels.
        val framesPerBlock = 2048
        val block = AudioBlock(channelCount = 2, capacityFrames = framesPerBlock)
        var tailPeak = 0f
        for (b in 0 until 8) {
            block.clear()
            block.reset(framesPerBlock)
            if (b == 1) {
                for (f in 0 until 32) {
                    val v = if (f % 2 == 0) 0.9f else -0.9f
                    block.samples[f * 2] = v
                    block.samples[f * 2 + 1] = v
                }
            }
            processor.process(block)
            for (i in 0 until block.sampleCount) {
                val sample = block.samples[i]
                assertTrue("Sample must be finite at block $b index $i", sample.isFinite())
                if (b >= 2) {
                    val mag = abs(sample)
                    if (mag > tailPeak) tailPeak = mag
                }
            }
        }
        assertTrue("Expected audible reverb tail after impulse, got $tailPeak", tailPeak > 1e-3f)

        processor.parkReverb()
        assertFalse(processor.isReverbing)

        processor.reset()
        assertFalse(processor.isReverbing)
    }
}

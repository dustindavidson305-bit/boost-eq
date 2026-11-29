package com.delukz.boosteq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class BiquadTest {

    @Before
    fun resetState() {
        EqState.applyGains(FloatArray(EqState.BAND_COUNT))
        EqState.preampDb = 0f
        EqState.eqEnabled = true
    }

    @Test
    fun coefficientsMatchRbJReference() {
        // Reference values computed independently for Fs=48000, f=1000, Q=1.0, +6 dB.
        val bq = PeakingBiquad()
        bq.setParams(48000, 1000.0, 1.0, 6.0)
        assertEquals(1.0439530870, bq.b0, 1e-6)
        assertEquals(-1.8953207239, bq.b1, 1e-6)
        assertEquals(0.8677222848, bq.b2, 1e-6)
        assertEquals(-1.8953207239, bq.a1, 1e-6)
        assertEquals(0.9116753718, bq.a2, 1e-6)
    }

    @Test
    fun zeroGainIsPassThrough() {
        val bq = PeakingBiquad()
        bq.setParams(48000, 1000.0, 1.41, 0.0)
        assertEquals(1.0, bq.b0, 0.0)
        assertEquals(0.0, bq.b1, 0.0)
        assertEquals(0.0, bq.a1, 0.0)
        var out = 0.0
        for (i in 0 until 100) out = bq.process(0, 0.5)
        assertEquals(0.5, out, 1e-9)
    }

    @Test
    fun dcGainIsUnityForPeakingFilter() {
        val bq = PeakingBiquad()
        bq.setParams(44100, 250.0, 1.41, 9.0)
        var out = 0.0
        // Peaking filters have unity gain at DC once settled.
        for (i in 0 until 20000) out = bq.process(0, 0.25)
        assertEquals(0.25, out, 1e-3)
    }

    @Test
    fun centerFrequencyGetsFullGain() {
        val sampleRate = 48000
        val freq = 1000.0
        val bq = PeakingBiquad()
        bq.setParams(sampleRate, freq, 1.0, 6.0)
        var sumSq = 0.0
        var n = 0
        for (i in 0 until sampleRate) { // 1 second of sine at the center frequency
            val x = 0.5 * sin(2.0 * PI * freq * i / sampleRate)
            val y = bq.process(0, x)
            if (i > sampleRate - 4800) { // measure the last 100 ms, fully settled
                sumSq += y * y
                n++
            }
        }
        val rms = sqrt(sumSq / n)
        val expectedRms = (0.5 / sqrt(2.0)) * 1.9953 // +6 dB ~= x1.9953
        assertEquals(expectedRms, rms, expectedRms * 0.03)
    }

    @Test
    fun softClipperIsLinearBelowKneeAndBoundedAbove() {
        assertEquals(0.5f, SoftClipper.clip(0.5f), 0.0f)
        assertEquals(-0.5f, SoftClipper.clip(-0.5f), 0.0f)
        assertEquals(SoftClipper.KNEE, SoftClipper.clip(SoftClipper.KNEE), 0.0f)
        val hot = SoftClipper.clip(4.0f)
        assertTrue("soft-clipped output must never exceed 1.0, was $hot", hot <= 1.0f)
        assertTrue("soft-clipped output should still be loud, was $hot", hot > 0.95f)
        val hotNeg = SoftClipper.clip(-4.0f)
        assertTrue(hotNeg >= -1.0f && hotNeg < -0.95f)
    }

    @Test
    fun chainAppliesPreampGain() {
        EqState.preampDb = 6f
        val chain = EqChain()
        chain.configure(48000)
        val samples = FloatArray(4800) { 0.25f }
        chain.processInterleaved(samples, 1)
        // +6 dB on 0.25 -> ~0.499, peaking bands are flat so only the preamp acts.
        assertEquals(0.499f, samples[4799], 0.01f)
    }

    @Test
    fun chainBoostsBassBandAndCountsClips() {
        EqState.setBand(2, 15f) // 63 Hz band at max
        EqState.preampDb = 15f
        val chain = EqChain()
        chain.configure(48000)
        val sr = 48000
        val samples = FloatArray(sr) { i ->
            (0.5 * sin(2.0 * PI * 63.0 * i / sr)).toFloat()
        }
        chain.processInterleaved(samples, 1)
        assertTrue("heavy boost should register clip events", chain.clipCount > 0)
        val maxOut = samples.maxOrNull() ?: 0f
        assertTrue("soft clipper must keep output bounded, max was $maxOut", maxOut <= 1.0f)
    }

    @Test
    fun frequencyTableHas15IsoBands() {
        assertEquals(15, EqState.BAND_COUNT)
        assertEquals(15, EqState.FREQUENCIES_HZ.size)
        assertEquals(25, EqState.FREQUENCIES_HZ.first())
        assertEquals(16000, EqState.FREQUENCIES_HZ.last())
        assertEquals(1000, EqState.FREQUENCIES_HZ[8])
        assertEquals(EqState.FREQUENCIES_HZ.size, EqState.FREQUENCY_LABELS.size)
    }

    @Test
    fun everyPresetHas15Bands() {
        for (preset in Presets.BUILT_INS) {
            assertEquals("preset ${preset.name}", EqState.BAND_COUNT, preset.gains.size)
        }
        assertEquals(9, Presets.BUILT_INS.size)
    }
}

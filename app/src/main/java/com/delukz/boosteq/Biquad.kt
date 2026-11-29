package com.delukz.boosteq

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * One RBJ-cookbook peaking biquad filter. Coefficients are stored normalized
 * (a0 == 1). Direct Form I with per-channel state for up to 2 channels.
 */
class PeakingBiquad {
    var b0: Double = 1.0
        private set
    var b1: Double = 0.0
        private set
    var b2: Double = 0.0
        private set
    var a1: Double = 0.0
        private set
    var a2: Double = 0.0
        private set

    private val x1 = DoubleArray(2)
    private val x2 = DoubleArray(2)
    private val y1 = DoubleArray(2)
    private val y2 = DoubleArray(2)

    /** Recompute coefficients for a peaking filter. gainDb == 0 gives a true pass-through. */
    fun setParams(sampleRate: Int, freqHz: Double, q: Double, gainDb: Double) {
        if (gainDb == 0.0 || sampleRate <= 0) {
            b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
            return
        }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz / sampleRate
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val nb0 = 1.0 + alpha * a
        val nb1 = -2.0 * cosW0
        val nb2 = 1.0 - alpha * a
        val na0 = 1.0 + alpha / a
        val na1 = -2.0 * cosW0
        val na2 = 1.0 - alpha / a
        b0 = nb0 / na0
        b1 = nb1 / na0
        b2 = nb2 / na0
        a1 = na1 / na0
        a2 = na2 / na0
    }

    fun reset() {
        x1.fill(0.0); x2.fill(0.0); y1.fill(0.0); y2.fill(0.0)
    }

    /** Process one sample on the given channel (0 or 1). */
    fun process(channel: Int, input: Double): Double {
        val out = b0 * input + b1 * x1[channel] + b2 * x2[channel] - a1 * y1[channel] - a2 * y2[channel]
        x2[channel] = x1[channel]
        x1[channel] = input
        y2[channel] = y1[channel]
        y1[channel] = out
        return out
    }
}

/** Soft clipper: linear up to +/-KNEE, then a tanh curve that asymptotically approaches +/-1. */
object SoftClipper {
    const val KNEE: Float = 0.9f

    fun clip(x: Float): Float {
        val ax = if (x < 0f) -x else x
        if (ax <= KNEE) return x
        val over = (ax - KNEE) / (1f - KNEE)
        val shaped = KNEE + (1f - KNEE) * tanh(over.toDouble()).toFloat()
        return if (x < 0f) -shaped else shaped
    }
}

/**
 * The full in-app DSP chain: preamp gain -> 15 peaking biquads -> soft clipper.
 * Works on plain sample arrays so it is unit-testable without Android.
 */
class EqChain {
    val filters: Array<PeakingBiquad> = Array(EqState.BAND_COUNT) { PeakingBiquad() }

    @Volatile
    var clipCount: Long = 0
        private set

    @Volatile
    var peakSinceReset: Float = 0f
        private set

    fun resetClipStats() {
        clipCount = 0
        peakSinceReset = 0f
    }

    /** (Re)build all filter coefficients for the given sample rate from EqState gains. */
    fun configure(sampleRate: Int) {
        for (i in 0 until EqState.BAND_COUNT) {
            filters[i].setParams(
                sampleRate,
                EqState.FREQUENCIES_HZ[i].toDouble(),
                EqState.BAND_Q,
                EqState.bandGainsDb[i].toDouble()
            )
        }
    }

    fun resetState() {
        for (f in filters) f.reset()
    }

    /**
     * Process interleaved samples in place.
     * channels: 1 or 2. Returns nothing; samples are modified in [samples].
     */
    fun processInterleaved(samples: FloatArray, channels: Int) {
        val preamp = EqState.preampLinear
        val ch = if (channels <= 1) 1 else 2
        var i = 0
        while (i < samples.size) {
            for (c in 0 until ch) {
                val idx = i + c
                if (idx >= samples.size) break
                var s = samples[idx] * preamp
                for (f in filters) {
                    s = f.process(c, s.toDouble()).toFloat()
                }
                val a = if (s < 0f) -s else s
                if (a > peakSinceReset) peakSinceReset = a
                if (a > 1.0f) clipCount++
                samples[idx] = SoftClipper.clip(s)
            }
            i += ch
        }
    }
}

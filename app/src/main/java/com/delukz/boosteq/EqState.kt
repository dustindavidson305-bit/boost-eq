package com.delukz.boosteq

import kotlin.math.pow

/**
 * Shared, mutable EQ state read live by the in-app DSP chain and by the
 * system-wide service (via persisted copies in EqStore).
 */
object EqState {
    const val BAND_COUNT = 15

    /** 15 ISO-style center frequencies (Hz). */
    val FREQUENCIES_HZ: IntArray = intArrayOf(
        25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10000, 16000
    )

    val FREQUENCY_LABELS: Array<String> = arrayOf(
        "25", "40", "63", "100", "160", "250", "400", "630", "1k", "1.6k", "2.5k", "4k", "6.3k", "10k", "16k"
    )

    /** Bandwidth of each peaking band, in Q terms (~1.1 octaves). */
    const val BAND_Q: Double = 1.41

    const val MIN_DB: Float = -15f
    const val MAX_DB: Float = 15f
    const val MAX_PREAMP_DB: Float = 15f

    @Volatile
    var bandGainsDb: FloatArray = FloatArray(BAND_COUNT)

    @Volatile
    var preampDb: Float = 0f

    @Volatile
    var eqEnabled: Boolean = true

    val preampLinear: Float
        get() = 10.0.pow((preampDb / 20.0).toDouble()).toFloat()

    fun setBand(index: Int, db: Float) {
        bandGainsDb[index] = db.coerceIn(MIN_DB, MAX_DB)
    }

    fun applyGains(gains: FloatArray) {
        require(gains.size == BAND_COUNT) { "need $BAND_COUNT gains" }
        for (i in 0 until BAND_COUNT) bandGainsDb[i] = gains[i].coerceIn(MIN_DB, MAX_DB)
    }

    fun isFlat(): Boolean = bandGainsDb.all { it == 0f } && preampDb == 0f
}

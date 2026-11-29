package com.delukz.boosteq

/** Built-in presets: 15 gain values in dB, in EqState.FREQUENCIES_HZ order. */
object Presets {
    data class Preset(val name: String, val gains: FloatArray)

    val BUILT_INS: List<Preset> = listOf(
        Preset("Flat", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
        Preset("Bass Boost", floatArrayOf(11f, 10f, 9f, 7f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
        Preset("Treble Boost", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 7f, 9f, 10f, 11f)),
        Preset("Vocal", floatArrayOf(-4f, -3f, -2f, -1f, 2f, 4f, 6f, 7f, 6f, 4f, 2f, 0f, -1f, -2f, -2f)),
        Preset("Rock", floatArrayOf(7f, 6f, 5f, 3f, 1f, -1f, -1f, 1f, 3f, 5f, 6f, 7f, 8f, 8f, 8f)),
        Preset("Pop", floatArrayOf(-2f, -1f, 0f, 2f, 4f, 5f, 5f, 4f, 2f, 0f, -1f, -2f, -2f, -2f, -2f)),
        Preset("Dance", floatArrayOf(9f, 8f, 7f, 5f, 3f, 1f, 0f, 0f, 1f, 2f, 3f, 4f, 5f, 6f, 6f)),
        Preset("Jazz", floatArrayOf(5f, 4f, 3f, 2f, 1f, 1f, 2f, 2f, 3f, 3f, 4f, 4f, 5f, 5f, 5f)),
        Preset("Classical", floatArrayOf(5f, 4f, 3f, 2f, 0f, -1f, -1f, 0f, 1f, 2f, 3f, 4f, 5f, 6f, 6f))
    )

    fun byName(name: String): Preset? = BUILT_INS.firstOrNull { it.name == name }
}

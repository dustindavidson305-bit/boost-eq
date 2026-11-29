package com.delukz.boosteq

import android.content.Context

/** Persists EQ state and user presets in SharedPreferences. */
class EqStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveState() {
        val gains = EqState.bandGainsDb.joinToString(",") { it.toString() }
        prefs.edit()
            .putString(KEY_GAINS, gains)
            .putFloat(KEY_PREAMP, EqState.preampDb)
            .putBoolean(KEY_ENABLED, EqState.eqEnabled)
            .apply()
    }

    fun loadState() {
        val raw = prefs.getString(KEY_GAINS, null)
        if (raw != null) {
            val parts = raw.split(",")
            if (parts.size == EqState.BAND_COUNT) {
                val gains = FloatArray(EqState.BAND_COUNT) { parts[it].toFloatOrNull() ?: 0f }
                EqState.applyGains(gains)
            }
        }
        EqState.preampDb = prefs.getFloat(KEY_PREAMP, 0f).coerceIn(0f, EqState.MAX_PREAMP_DB)
        EqState.eqEnabled = prefs.getBoolean(KEY_ENABLED, true)
    }

    fun customPresets(): List<Presets.Preset> {
        val raw = prefs.getString(KEY_CUSTOM, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { entry ->
            val bits = entry.split("|")
            if (bits.size != 2) return@mapNotNull null
            val gains = bits[1].split(",").mapNotNull { it.toFloatOrNull() }
            if (gains.size != EqState.BAND_COUNT) return@mapNotNull null
            Presets.Preset(bits[0], gains.toFloatArray())
        }
    }

    fun saveCustomPreset(name: String, gains: FloatArray) {
        val all = customPresets().filter { it.name != name } + Presets.Preset(name, gains.copyOf())
        writeCustom(all)
    }

    fun deleteCustomPreset(name: String) {
        writeCustom(customPresets().filter { it.name != name })
    }

    private fun writeCustom(list: List<Presets.Preset>) {
        val raw = list.joinToString(";") { p ->
            p.name.replace("|", " ").replace(";", " ") + "|" +
                p.gains.joinToString(",") { it.toString() }
        }
        prefs.edit().putString(KEY_CUSTOM, raw).apply()
    }

    companion object {
        const val PREFS_NAME = "boosteq"
        private const val KEY_GAINS = "gains"
        private const val KEY_PREAMP = "preamp"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_CUSTOM = "custom_presets"
    }
}

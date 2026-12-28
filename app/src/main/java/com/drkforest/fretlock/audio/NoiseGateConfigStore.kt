package com.drkforest.fretlock.audio

import android.content.Context

class NoiseGateConfigStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun load(): NoiseGateConfig {
        val defaults = NoiseGateConfig()
        return parseNoiseGateConfig(
            enabled = preferences.getBoolean(KEY_ENABLED, defaults.enabled),
            modeName = preferences.getString(KEY_MODE, defaults.mode.name),
            manualThresholdDb = preferences.getFloat(
                KEY_MANUAL_THRESHOLD_DB,
                defaults.manualThresholdDb,
            ),
        )
    }

    fun save(config: NoiseGateConfig) {
        preferences.edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putString(KEY_MODE, config.mode.name)
            .putFloat(KEY_MANUAL_THRESHOLD_DB, config.manualThresholdDb)
            .apply()
    }

    companion object {
        internal const val PREFERENCES_NAME = "fretlock_noise_gate"
        internal const val KEY_ENABLED = "enabled"
        internal const val KEY_MODE = "mode"
        internal const val KEY_MANUAL_THRESHOLD_DB = "manual_threshold_db"
    }
}

internal fun parseNoiseGateConfig(
    enabled: Boolean?,
    modeName: String?,
    manualThresholdDb: Float?,
): NoiseGateConfig {
    val defaults = NoiseGateConfig()
    val mode = NoiseGateMode.entries
        .firstOrNull { it.name == modeName }
        ?: defaults.mode
    val thresholdDb = manualThresholdDb
        ?.takeIf { it.isFinite() }
        ?.coerceIn(
            NoiseGateConfig.MIN_MANUAL_THRESHOLD_DB,
            NoiseGateConfig.MAX_MANUAL_THRESHOLD_DB,
        )
        ?: defaults.manualThresholdDb
    return NoiseGateConfig(
        enabled = enabled ?: defaults.enabled,
        mode = mode,
        manualThresholdDb = thresholdDb,
    )
}

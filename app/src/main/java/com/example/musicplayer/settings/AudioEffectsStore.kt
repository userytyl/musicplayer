package com.example.musicplayer.settings

import android.content.Context
import androidx.annotation.MainThread
import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.playback.effects.AudioEffectPresets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class AudioEffectSettings(val enabled: Boolean, val preset: AudioEffectPreset) {
    val activePreset: AudioEffectPreset? get() = if (enabled) preset else null
}

internal class AudioEffectsStore(context: Context) {
    private val preferences = context.getSharedPreferences("audio_effects", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(
        AudioEffectSettings(
            enabled = preferences.getBoolean("enabled", false),
            preset = AudioEffectPresets.fromId(preferences.getString("preset", null))
        )
    )
    val settings = current.asStateFlow()

    @MainThread
    fun setEnabled(enabled: Boolean) = save(current.value.copy(enabled = enabled))

    @MainThread
    fun select(preset: AudioEffectPreset) = save(AudioEffectSettings(enabled = true, preset = preset))

    private fun save(settings: AudioEffectSettings) {
        if (current.value == settings) return
        preferences.edit().putBoolean("enabled", settings.enabled).putString("preset", settings.preset.id).apply()
        current.value = settings
    }
}

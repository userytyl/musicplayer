package com.example.musicplayer.playback.effects

import com.example.musicplayer.playback.effects.dsp.StereoEffect
import com.example.musicplayer.playback.effects.presets.ElectronicPreset
import com.example.musicplayer.playback.effects.presets.LiveStagePreset
import com.example.musicplayer.playback.effects.presets.OrbitSurroundPreset
import com.example.musicplayer.playback.effects.presets.SuperBassPreset
import com.example.musicplayer.playback.effects.presets.WideSurroundPreset

internal class AudioEffectPreset(
    val id: String,
    val name: String,
    val description: String,
    val spatializesMono: Boolean = false,
    val create: (sampleRate: Int) -> StereoEffect
)

internal object AudioEffectPresets {
    val all = listOf(ElectronicPreset, WideSurroundPreset, OrbitSurroundPreset, SuperBassPreset, LiveStagePreset)
    val default = SuperBassPreset

    fun fromId(id: String?): AudioEffectPreset = all.firstOrNull { it.id == id } ?: default
}

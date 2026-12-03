package com.example.musicplayer.settings

import android.content.Context

internal enum class Appearance(val label: String) {
    System("跟随系统"), Light("浅色"), Dark("深色")
}

internal data class PlayerSettings(
    val appearance: Appearance = Appearance.System,
    val autoLyrics: Boolean = false,
    val autoArtwork: Boolean = false
)

internal class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("player_settings", Context.MODE_PRIVATE)

    fun load() = PlayerSettings(
        appearance = Appearance.entries.firstOrNull {
            it.name == preferences.getString("appearance", null)
        } ?: Appearance.System,
        autoLyrics = preferences.getBoolean("auto_lyrics", false),
        autoArtwork = preferences.getBoolean("auto_artwork", false)
    )

    fun save(value: PlayerSettings) {
        preferences.edit().putString("appearance", value.appearance.name)
            .putBoolean("auto_lyrics", value.autoLyrics)
            .putBoolean("auto_artwork", value.autoArtwork).apply()
    }
}

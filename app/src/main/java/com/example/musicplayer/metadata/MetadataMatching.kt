package com.example.musicplayer.metadata

import com.example.musicplayer.library.Track
import com.example.musicplayer.library.UnknownArtist
import java.text.Normalizer
import java.util.Locale

private val artistSeparator = Regex("[/／、,，;；&＆]")

internal fun String.metadataKey(): String =
    Normalizer.normalize(this, Normalizer.Form.NFKC).lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

internal fun String.matchesCredits(other: String): Boolean {
    val credits = split(artistSeparator).map(String::metadataKey).filter(String::isNotEmpty).toSet()
    return credits.isNotEmpty() &&
        credits == other.split(artistSeparator).map(String::metadataKey).filter(String::isNotEmpty).toSet()
}

internal val Track.knownArtist: String?
    get() = artist.takeIf { it.isNotBlank() && it != UnknownArtist }

internal val Track.leadArtist: String?
    get() = knownArtist?.split(artistSeparator, limit = 2)?.first()?.trim()?.takeIf(String::isNotEmpty)

internal fun Track.searchTerms(): String = listOfNotNull(title, leadArtist).joinToString(" ").trim()

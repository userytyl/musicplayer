package com.example.musicplayer.playback

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.example.musicplayer.library.Track

private const val SourceId = "queue_source_id"
private const val SourceName = "queue_source_name"

internal fun MediaItem.queueSource(): QueueSource {
    val extras = mediaMetadata.extras ?: return QueueSource.Library
    return QueueSource(
        extras.getString(SourceId, QueueSource.Library.id),
        extras.getString(SourceName, QueueSource.Library.name)
    )
}

internal fun queuedMediaItem(id: String, source: QueueSource): MediaItem =
    MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply {
            putString(SourceId, source.id)
            putString(SourceName, source.name)
        }).build()).build()

internal fun Track.playableItem(source: QueueSource): MediaItem {
    val contentUri = checkNotNull(uri) { "Track has no local audio" }
    val queued = queuedMediaItem(id, source)
    return queued.buildUpon().setUri(contentUri).setMediaMetadata(
        queued.mediaMetadata.buildUpon().setTitle(title).setArtist(artist)
            .setAlbumTitle(album.takeIf(String::isNotBlank))
            .setIsPlayable(true).setIsBrowsable(false).build()
    ).build()
}

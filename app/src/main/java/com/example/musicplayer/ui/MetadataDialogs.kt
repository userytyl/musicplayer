package com.example.musicplayer.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.ArtworkMatch
import com.example.musicplayer.metadata.LyricsMatch
import com.example.musicplayer.metadata.MetadataBackoffException
import com.example.musicplayer.metadata.TrackMetadata
import com.example.musicplayer.metadata.rethrowCancellation
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.net.SocketTimeoutException

internal enum class MetadataType(val label: String) { Lyrics("歌词"), Artwork("封面") }

@Composable
internal fun MetadataDialog(
    track: Track,
    type: MetadataType,
    repository: TrackMetadata,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    val busy = searching || saving
    var error by remember { mutableStateOf<String?>(null) }
    var lyrics by remember { mutableStateOf<List<LyricsMatch>?>(null) }
    var artwork by remember { mutableStateOf<List<ArtworkMatch>?>(null) }

    fun save(message: String, operation: suspend () -> Unit) {
        if (saving) return
        searchJob?.cancel()
        saving = true
        error = null
        scope.launch {
            try {
                val result = runCatching { operation() }.rethrowCancellation()
                if (result.isSuccess) onSaved("已保存${type.label}") else error = message
            } finally {
                saving = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) save("无法读取这个${type.label}文件，请换一个文件") {
            when (type) {
                MetadataType.Lyrics -> repository.setLyrics(track, uri)
                MetadataType.Artwork -> repository.setArtwork(track, uri)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("查找${type.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${track.title} · ${track.artist}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    query, { query = it.take(140) }, singleLine = true, enabled = !busy,
                    placeholder = { Text(if (type == MetadataType.Artwork) "歌名、歌手或专辑名" else "可输入歌名和歌手") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (lyrics?.isEmpty() == true || artwork?.isEmpty() == true) {
                    Text("没有匹配结果，可以换关键词或选择本地文件")
                }
                lyrics?.takeIf { it.isNotEmpty() }?.let { matches ->
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(matches) { match ->
                            MatchRow(
                                match.title,
                                listOf(match.artist, match.album, playTime((match.seconds * 1000).toInt()),
                                    when {
                                        match.wordTiming != null && match.translation != null -> "双语逐字歌词"
                                        match.wordTiming != null -> "逐字歌词"
                                        match.translation != null -> "双语同步歌词"
                                        match.synced -> "同步歌词"
                                        else -> "文本"
                                    }).filter { it.isNotBlank() }.joinToString(" · "),
                                enabled = !saving
                            ) { save("保存歌词失败，请重试") { repository.setLyrics(track, match) } }
                        }
                    }
                }
                artwork?.takeIf { it.isNotEmpty() }?.let { matches ->
                    LazyColumn(Modifier.heightIn(max = 250.dp)) {
                        items(matches.take(8), key = ArtworkMatch::id) { match ->
                            val thumbnail by produceState<Bitmap?>(null, match) {
                                value = runCatching { repository.previewArtwork(match) }.rethrowCancellation().getOrNull()
                            }
                            val title = match.title.ifBlank { match.album }
                            val album = match.album.takeUnless { it == title }.orEmpty()
                            val duration = match.durationMs.takeIf { it > 0 }?.let(::playTime).orEmpty()
                            MatchRow(title, listOf(match.artist, album, duration, match.date, match.source)
                                .filter(String::isNotBlank).joinToString(" · "),
                                thumbnail, !busy) {
                                save("这个版本的封面暂时无法获取，请试试其他版本") { repository.setArtwork(track, match) }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                val formats = when (type) {
                    MetadataType.Lyrics -> arrayOf("text/*", "application/octet-stream", "application/x-lrc")
                    MetadataType.Artwork -> arrayOf("image/*")
                }
                picker.launch(formats)
            }) { Text("选择本地文件") }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                if (searching || saving) return@Button
                searching = true
                error = null
                lyrics = null
                artwork = null
                searchJob = scope.launch {
                    try {
                        runCatching {
                            when (type) {
                                MetadataType.Lyrics -> lyrics = repository.findLyrics(track, query) { lyrics = it }
                                MetadataType.Artwork -> artwork = repository.findArtwork(track, query)
                            }
                        }.rethrowCancellation().onFailure {
                            error = when (it) {
                                is MetadataBackoffException -> "搜索源暂时繁忙，请稍后重试"
                                is SocketTimeoutException -> "连接搜索源超时，请稍后重试"
                                else -> "暂时无法联网查询，稍后重试或选择本地文件"
                            }
                        }
                    } finally {
                        searching = false
                    }
                }
            }) { Text("在线搜索") }
        }
    )
}

@Composable
private fun MatchRow(
    title: String, detail: String, thumbnail: Bitmap? = null,
    enabled: Boolean, onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (thumbnail != null) Image(
            thumbnail.asImageBitmap(), null,
            Modifier.size(45.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
            contentScale = ContentScale.Crop
        )
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 2)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

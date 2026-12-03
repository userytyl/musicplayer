package com.example.musicplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicplayer.library.FavoritesId
import com.example.musicplayer.library.Playlist
import com.example.musicplayer.library.Track

@Composable
internal fun ScreenHeader(
    title: String,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        leading?.invoke()
        Text(title, Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

@Composable
internal fun LibraryImportRow(songCount: Int, busy: Boolean, onImport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onImport, enabled = !busy,
        shape = RoundedCornerShape(18.dp), color = colors.primaryContainer
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).background(colors.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Glyph("plus", colors.onPrimary, Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (busy) "正在导入" else "导入歌曲", color = colors.onPrimaryContainer, fontWeight = FontWeight.Bold)
                Text(
                    "曲库中有 $songCount 首歌曲",
                    color = colors.onPrimaryContainer, style = MaterialTheme.typography.bodySmall
                )
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Glyph("forward", colors.onPrimaryContainer, Modifier.size(19.dp))
        }
    }
}

@Composable
internal fun TrackRow(
    track: Track, playing: Boolean, onPlay: () -> Unit, onMore: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .clickable(enabled = track.playable, role = Role.Button, onClick = onPlay).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TrackCover(track, Modifier.size(50.dp), 12.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(track.title, fontWeight = FontWeight.SemiBold, color = if (playing) colors.primary else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (track.playable) track.artist else "音频不可用，请重新导入",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (playing) Glyph("equalizer", colors.primary, Modifier.size(18.dp))
        }
        GlyphButton("more", "${track.title}的更多操作", onClick = onMore)
    }
    HorizontalDivider(Modifier.padding(start = 59.dp), color = colors.outlineVariant)
}

@Composable
internal fun PlaylistRow(playlist: Playlist, art: Track?, onDelete: (() -> Unit)? = null, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val openMenu: (() -> Unit)? = onDelete?.let { { menuOpen = true } }
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).combinedClickable(
                role = Role.Button, onClick = onOpen, onLongClick = openMenu,
                onLongClickLabel = if (onDelete != null) "打开歌单操作" else null
            ).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            PlaylistCover(playlist, art, Modifier.size(56.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(playlist.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${playlist.tracks.size} 首歌曲", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Glyph("forward", colors.onSurfaceVariant, Modifier.padding(end = 8.dp).size(18.dp))
        }
        if (onDelete != null) {
            Box(Modifier.align(Alignment.BottomEnd)) {
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("删除歌单", color = colors.error) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
    HorizontalDivider(Modifier.padding(start = 69.dp), color = colors.outlineVariant)
}

@Composable
internal fun PlaylistCover(playlist: Playlist, track: Track?, modifier: Modifier) {
    if (track != null) {
        TrackCover(track, modifier, 13.dp)
    } else {
        val colors = MaterialTheme.colorScheme
        Box(modifier.background(colors.primaryContainer, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
            Glyph(if (playlist.id == FavoritesId) "heart-filled" else "music", colors.primary, Modifier.size(24.dp))
        }
    }
}

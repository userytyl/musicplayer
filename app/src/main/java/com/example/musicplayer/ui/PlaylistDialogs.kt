package com.example.musicplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.library.Playlist
import com.example.musicplayer.library.Track

@Composable
internal fun MenuAction(label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Text(label, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 13.dp), color = color)
}

@Composable
internal fun NewPlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建歌单") },
        text = {
            OutlinedTextField(
                name, { if (it.length <= 40) name = it }, label = { Text("歌单名称") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name.trim()) }) { Text("创建") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddToPlaylistSheet(
    songIds: List<String>,
    playlists: List<Playlist>,
    tracksById: Map<String, Track>,
    onDismiss: () -> Unit,
    onCreate: (() -> Unit)? = null,
    onSelect: (Playlist) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val background = if (colors.surface.luminance() < .5f) colors.surfaceContainer else Color(0xFFEBF0F1)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = background,
        contentColor = colors.onSurface,
        scrimColor = Color.Black.copy(alpha = .56f),
        dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.68f)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (onCreate != null) "已选定${songIds.size}首添加到" else "加入歌单",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
                )
                if (onCreate != null) TextButton(onClick = onDismiss) { Text("取消", color = colors.onSurface) }
                else GlyphButton("close", "关闭", onClick = onDismiss)
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                if (onCreate != null) item {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onCreate)
                            .padding(horizontal = 20.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(56.dp).background(colors.surface, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Glyph("plus", colors.onSurface, Modifier.size(30.dp))
                        }
                        Text("新建歌单")
                    }
                }
                items(playlists, key = Playlist::id) { playlist ->
                    val added = remember(playlist.tracks, songIds) {
                        val existing = playlist.tracks.toHashSet()
                        songIds.all { it in existing }
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = !added, role = Role.Button) { onSelect(playlist) }
                            .alpha(if (added) .45f else 1f)
                            .padding(horizontal = 20.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val coverTrack = playlist.tracks.firstNotNullOfOrNull(tracksById::get)
                        PlaylistCover(playlist, coverTrack, Modifier.size(56.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${playlist.tracks.size} 首",
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (added) {
                            Text("已添加", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}


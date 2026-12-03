package com.example.musicplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.library.Playlist
import com.example.musicplayer.library.Track

@Composable
internal fun QueuePlaylistSelection(
    tracks: List<Track>,
    playlists: List<Playlist>,
    tracksById: Map<String, Track>,
    onDone: () -> Unit,
    onAdd: (Playlist, List<String>) -> Unit,
    onCreate: (String, List<String>) -> Unit
) {
    var deselected by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    var creatingPlaylist by rememberSaveable { mutableStateOf(false) }
    val excluded = remember(deselected) { deselected.toHashSet() }
    val selectedIds = remember(tracks, excluded) { tracks.map(Track::id).filterNot(excluded::contains) }
    val allSelected = tracks.isNotEmpty() && selectedIds.size == tracks.size
    val colors = MaterialTheme.colorScheme

    BackHandler(onBack = onDone)
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            Surface(color = colors.background) {
                Box(
                    Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(
                        enabled = tracks.isNotEmpty(),
                        onClick = { deselected = if (allSelected) ArrayList(tracks.map(Track::id)) else arrayListOf() },
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Text(if (allSelected) "全不选" else "全选", color = LocalContentColor.current)
                    }
                    Text(
                        "已选定${selectedIds.size}首", Modifier.padding(horizontal = 84.dp),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = onDone, modifier = Modifier.align(Alignment.CenterEnd)) {
                        Text("完成", color = colors.onSurface)
                    }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(tracks, key = Track::id) { track ->
                    val checked = track.id !in excluded
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                            deselected = ArrayList(if (it) deselected - track.id else deselected + track.id)
                        }.heightIn(min = 66.dp).padding(horizontal = 22.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QueueSelectionMark(checked)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (track.album.isBlank()) track.artist else "${track.artist} · ${track.album}",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Surface(color = colors.surface) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Column(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = selectedIds.isNotEmpty(), role = Role.Button) { choosingPlaylist = true }
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val tint = colors.onSurface.copy(alpha = if (selectedIds.isEmpty()) .38f else 1f)
                        Surface(
                            Modifier.size(28.dp), color = Color.Transparent, shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(2.dp, tint)
                        ) {
                            Box(contentAlignment = Alignment.Center) { Glyph("plus", tint, Modifier.size(22.dp)) }
                        }
                        Text("添加到", style = MaterialTheme.typography.bodyMedium, color = tint)
                    }
                }
            }
        }
    }
    if (choosingPlaylist && selectedIds.isNotEmpty()) {
        AddToPlaylistSheet(
            songIds = selectedIds,
            playlists = playlists,
            tracksById = tracksById,
            onDismiss = { choosingPlaylist = false },
            onCreate = { choosingPlaylist = false; creatingPlaylist = true }
        ) { playlist ->
            choosingPlaylist = false
            onAdd(playlist, selectedIds)
            onDone()
        }
    }
    if (creatingPlaylist && selectedIds.isNotEmpty()) {
        NewPlaylistDialog(
            onDismiss = { creatingPlaylist = false; choosingPlaylist = true },
            onCreate = { name ->
                creatingPlaylist = false
                onCreate(name, selectedIds)
                onDone()
            }
        )
    }
}

@Composable
private fun QueueSelectionMark(checked: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.size(23.dp), shape = CircleShape,
        color = if (checked) colors.primary else Color.Transparent,
        border = if (checked) null else BorderStroke(1.5.dp, colors.outline)
    ) {
        if (checked) Canvas(Modifier.fillMaxSize()) {
            val corner = Offset(size.width * .43f, size.height * .65f)
            val stroke = 1.7.dp.toPx()
            drawLine(colors.onPrimary, Offset(size.width * .26f, size.height * .48f), corner, stroke, StrokeCap.Round)
            drawLine(colors.onPrimary, corner, Offset(size.width * .74f, size.height * .34f), stroke, StrokeCap.Round)
        }
    }
}

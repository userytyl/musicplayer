package com.example.musicplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicplayer.library.FavoritesId
import com.example.musicplayer.library.Playlist
import com.example.musicplayer.library.Track
import com.example.musicplayer.playback.PlaybackHistory

private enum class SongSource(val label: String, val empty: String) {
    Completed("最近听完", "还没有听完的歌曲"),
    Recent("最近播放", "还没有播放记录"),
    Library("全部歌曲", "曲库还没有歌曲")
}

private val SourceGreen = Color(0xFF00C76C)
private val PickerBackground = Color(0xFFF7F7F7)

@Composable
internal fun AddPlaylistSongsScreen(
    target: Playlist,
    playlists: List<Playlist>,
    tracksById: Map<String, Track>,
    history: PlaybackHistory,
    onClose: () -> Unit,
    onAdd: (Track) -> Unit
) {
    var source by rememberSaveable(target.id) { mutableStateOf(SongSource.Completed) }
    var query by rememberSaveable(target.id) { mutableStateOf("") }
    var browsingPlaylists by rememberSaveable(target.id) { mutableStateOf(false) }
    var sourceId by rememberSaveable(target.id) { mutableStateOf<String?>(null) }
    val favorites = playlists.firstOrNull { it.id == FavoritesId && it.id != target.id }
    val otherPlaylists = remember(playlists, target.id) {
        playlists.filter { it.id != FavoritesId && it.id != target.id }
    }
    val sourcePlaylist = playlists.firstOrNull { it.id == sourceId }
    val home = sourcePlaylist == null && !browsingPlaylists
    val added = remember(target.tracks) { target.tracks.toHashSet() }
    val search = query.trim()
    val listState = key(sourceId, browsingPlaylists, source, search.isNotEmpty()) { rememberLazyListState() }
    val songs = remember(sourcePlaylist, tracksById, search, source, history) {
        when {
            sourcePlaylist != null -> sourcePlaylist.tracks.mapNotNull(tracksById::get)
            search.isNotEmpty() -> tracksById.values.filter {
                it.title.contains(search, ignoreCase = true) || it.artist.contains(search, ignoreCase = true) ||
                    it.album.contains(search, ignoreCase = true)
            }
            source == SongSource.Completed -> history.completedTrackIds.mapNotNull(tracksById::get)
            source == SongSource.Recent -> history.tracks.mapNotNull { tracksById[it.id] }
            else -> tracksById.values.toList()
        }.distinctBy(Track::id)
    }
    val goBack = {
        when {
            sourceId != null -> sourceId = null
            browsingPlaylists -> browsingPlaylists = false
            else -> onClose()
        }
    }
    BackHandler(onBack = goBack)

    val appColors = MaterialTheme.colorScheme
    val colors = if (appColors.background.luminance() < .5f) appColors else appColors.copy(
        background = PickerBackground,
        surface = Color.White,
        onSurface = Color(0xFF141414),
        onSurfaceVariant = Color(0xFF575757),
        outline = Color(0xFF777777),
        outlineVariant = Color(0xFFD9D9D9)
    )

    MaterialTheme(colorScheme = colors) {
        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        ) {
            PickerHeader(
                title = sourcePlaylist?.name ?: if (browsingPlaylists) "自建歌单" else "添加歌曲到歌单",
                modifier = Modifier.background(if (home) colors.surface else colors.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
                onBack = if (home) null else goBack,
                onClose = onClose
            )
            if (home) {
                SongSearchField(query) { query = it }
            }

            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                if (browsingPlaylists && sourcePlaylist == null) {
                    if (otherPlaylists.isEmpty()) item { SourceEmpty("还没有其他自建歌单") }
                    items(otherPlaylists, key = { it.id }) { playlist ->
                        val art = playlist.tracks.firstNotNullOfOrNull(tracksById::get)
                        SourceRow(playlist.name, "${playlist.tracks.size}首", { sourceId = playlist.id }, category = false) {
                            PlaylistCover(playlist, art, Modifier.size(60.dp))
                        }
                    }
                } else {
                    if (home && search.isEmpty()) {
                        if (favorites != null) item {
                            SourceRow("我喜欢", "${favorites.tracks.size}首", { sourceId = favorites.id }) {
                                Glyph("heart-filled", Color.White, Modifier.size(28.dp))
                            }
                        }
                        item {
                            SourceRow("自建歌单", "${otherPlaylists.size}个歌单", { browsingPlaylists = true }) {
                                Box(Modifier.size(24.dp).background(Color.White, RoundedCornerShape(5.dp)),
                                    contentAlignment = Alignment.Center) {
                                    Glyph("plus", SourceGreen, Modifier.size(19.dp))
                                }
                            }
                        }
                        item { SongSourceTabs(source) { source = it } }
                    }
                    if (songs.isEmpty()) item {
                        SourceEmpty(
                            when {
                                sourcePlaylist != null -> "这份歌单还没有歌曲"
                                search.isNotEmpty() -> "未找到匹配的歌曲"
                                else -> source.empty
                            }
                        )
                    }
                    items(songs, key = { it.id }) { song ->
                        AddSongRow(song, song.id in added, showDivider = sourcePlaylist != null) { onAdd(song) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerHeader(title: String, modifier: Modifier, onBack: (() -> Unit)?, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().heightIn(min = 54.dp), contentAlignment = Alignment.Center) {
        Text(
            title, Modifier.fillMaxWidth().padding(horizontal = 68.dp, vertical = 10.dp),
            color = colors.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (onBack != null) {
            GlyphButton("back", "返回", modifier = Modifier.align(Alignment.CenterStart), onClick = onBack)
        }
        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 7.dp)) {
            Text("关闭", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Normal)
        }
    }
}

@Composable
private fun SongSearchField(query: String, onQueryChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val label = "搜索歌曲、歌手、专辑"
    val textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, color = colors.onSurface)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)
            .clip(CircleShape).background(colors.surface).heightIn(min = 40.dp)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        decorationBox = { input ->
            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                if (query.isEmpty() && !focused) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Glyph("search", colors.outline, Modifier.size(19.dp))
                        Text(label, style = textStyle, color = colors.onSurfaceVariant)
                    }
                }
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (focused || query.isNotEmpty()) Glyph("search", colors.outline, Modifier.size(19.dp))
                    Box(Modifier.weight(1f)) { input() }
                    if (query.isNotEmpty()) GlyphButton("close", "清空搜索") { onQueryChange("") }
                }
            }
        }
    )
}

@Composable
private fun SourceRow(
    title: String, detail: String, onOpen: () -> Unit, category: Boolean = true,
    cover: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.CenterStart) {
            val size = if (category) 54.dp else 60.dp
            Box(Modifier.offset(x = 4.dp).size(size).background(colors.outlineVariant.copy(alpha = .45f), RoundedCornerShape(9.dp)))
            if (category) {
                Box(Modifier.size(size).background(SourceGreen, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    cover()
                }
            } else {
                cover()
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = colors.onSurface, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
        Glyph("forward", colors.outline.copy(alpha = .75f), Modifier.size(16.dp))
    }
}

@Composable
private fun SongSourceTabs(selected: SongSource, onSelect: (SongSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.widthIn(max = 300.dp).fillMaxWidth().padding(start = 20.dp, top = 12.dp, bottom = 8.dp).selectableGroup()) {
        SongSource.entries.forEach { source ->
            val current = source == selected
            Box(Modifier.weight(1f).heightIn(min = 48.dp).selectable(current, role = Role.Tab) { onSelect(source) },
                contentAlignment = Alignment.CenterStart) {
                Column(Modifier.width(IntrinsicSize.Max)) {
                    Text(
                        source.label, color = if (current) colors.onSurface else colors.onSurfaceVariant,
                        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (current) SourceGreen else Color.Transparent, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun AddSongRow(song: Track, added: Boolean, showDivider: Boolean, onAdd: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = if (showDivider) 16.dp else 20.dp, end = 13.dp, top = 5.dp, bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        TrackCover(song, Modifier.size(60.dp), 8.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(song.title, color = if (song.playable) colors.onSurface else colors.outline,
                fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (song.playable) listOf(song.artist, song.album).filter(String::isNotBlank).joinToString(" · ") else "音频不可用",
                color = colors.onSurfaceVariant, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Box(Modifier.widthIn(min = 48.dp), contentAlignment = Alignment.Center) {
            if (added) {
                Text("已添加", color = colors.onSurfaceVariant, fontSize = 14.sp)
            } else {
                IconButton(onClick = onAdd, enabled = song.playable) {
                    val iconColor = colors.outline.copy(alpha = if (song.playable) .75f else .38f)
                    Surface(
                        Modifier.size(17.dp), color = Color.Transparent, shape = RoundedCornerShape(3.dp),
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, iconColor)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Glyph("plus", iconColor, Modifier.size(13.dp), "添加${song.title}")
                        }
                    }
                }
            }
        }
    }
    if (showDivider) HorizontalDivider(thickness = .5.dp, color = colors.outlineVariant)
}

@Composable
private fun SourceEmpty(message: String) {
    Text(
        message, Modifier.fillMaxWidth().padding(vertical = 24.dp), textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

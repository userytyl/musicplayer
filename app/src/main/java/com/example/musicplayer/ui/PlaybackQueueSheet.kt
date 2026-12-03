package com.example.musicplayer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicplayer.library.Track
import com.example.musicplayer.playback.PlaybackHistory
import com.example.musicplayer.playback.QueueCheckpoint
import com.example.musicplayer.playback.QueueSource
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Immutable
private data class QueueColors(
    val background: Color, val title: Color, val secondary: Color,
    val playing: Color, val favorite: Color, val dot: Color
)

private data class PlayedQueue(val checkpoint: QueueCheckpoint, val tracks: List<Track>)
private val QueueTabs = listOf("正在播放", "已播歌曲", "已播歌单")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackQueueSheet(
    current: List<Track>, active: Track?, ready: Boolean,
    history: PlaybackHistory, library: List<Track>, favorites: List<String>, shuffle: Boolean,
    onDismiss: () -> Unit, onPlayCurrent: (Track) -> Unit,
    onPlay: (Track, List<Track>, QueueSource, Long) -> Unit,
    onFavorite: (Track) -> Unit, onRemove: (Track) -> Unit, onShuffle: () -> Unit,
    onClear: () -> Unit, onAddToPlaylist: () -> Unit, onForget: (String) -> Unit
) {
    val byId = remember(library) { library.associateBy(Track::id) }
    val played = remember(history.tracks, byId) {
        history.tracks.mapNotNull { entry -> byId[entry.id]?.let { it to entry.playedAt } }
    }
    val playedQueues = remember(history.queues, byId) {
        history.queues.mapNotNull { queue ->
            val tracks = queue.ids.mapNotNull(byId::get)
            tracks.takeIf { it.isNotEmpty() }?.let { PlayedQueue(queue, it) }
        }
    }
    val liked = remember(favorites) { favorites.toSet() }
    val colors = queueColors()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pager = rememberPagerState { QueueTabs.size }
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet,
        shape = RoundedCornerShape(topStart = 15.dp, topEnd = 15.dp),
        containerColor = colors.background, contentColor = colors.title,
        scrimColor = Color.Black.copy(alpha = .59f), dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.63f)) {
            QueueTabBar(pager.currentPage, listOf(current.size, played.size, playedQueues.size), colors) {
                scope.launch { pager.animateScrollToPage(it) }
            }
            HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f)) { page ->
                when (page) {
                    0 -> CurrentQueue(
                        current, active, ready, liked, shuffle, colors,
                        onPlayCurrent, onFavorite, onRemove, onShuffle,
                        onAdd = onAddToPlaylist, onClear = { confirmClear = true }
                    )
                    1 -> RecentSongs(played, active, ready, liked, colors, onFavorite) { track ->
                        onPlay(track, played.map { it.first }, QueueSource.Recent, 0)
                    }
                    else -> PlayedQueues(playedQueues, active, ready, liked, colors, onFavorite, onForget) { track, queue, position ->
                        onPlay(track, queue.tracks, queue.checkpoint.source, position)
                        scope.launch { pager.animateScrollToPage(0) }
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空播放队列？") },
            text = { Text("当前队列里的歌曲将全部移出，音频文件和歌单会保留。") },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClear()
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}

@Composable
private fun queueColors(): QueueColors =
    if (MaterialTheme.colorScheme.background.luminance() < .22f) QueueColors(
        Color(0xFF1D2324), Color(0xFFF3F5F5), Color(0xFFA8B1B1),
        Color(0xFF45DAA6), Color(0xFFFF626A), Color(0xFF535E5F)
    ) else QueueColors(
        Color(0xFFEBF0F1), Color(0xFF101416), Color(0xFF6C7576),
        Color(0xFF008961), Color(0xFFF64851), Color(0xFFB9C0C2)
    )

@Composable
private fun QueueTabBar(selectedIndex: Int, counts: List<Int>, colors: QueueColors, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 21.dp, end = 15.dp, top = 21.dp).selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        QueueTabs.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val color = if (selected) colors.title else colors.secondary
            Column(
                Modifier.selectable(selected, role = Role.Tab, onClick = { onSelect(index) })
                    .heightIn(min = 48.dp).padding(top = 9.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, color = color, fontSize = 17.sp, lineHeight = 23.sp, maxLines = 1)
                    Text(counts[index].toString(), color = color, fontSize = 11.sp, maxLines = 1)
                }
                Spacer(Modifier.width(68.dp).height(2.dp).background(if (selected) color else Color.Transparent, CircleShape))
            }
        }
    }
}

@Composable
private fun CurrentQueue(
    tracks: List<Track>, active: Track?, ready: Boolean, liked: Set<String>, shuffle: Boolean, colors: QueueColors,
    onPlay: (Track) -> Unit, onFavorite: (Track) -> Unit, onRemove: (Track) -> Unit,
    onShuffle: () -> Unit, onAdd: () -> Unit, onClear: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.heightIn(min = 44.dp).clickable(enabled = ready, role = Role.Button, onClick = onShuffle),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Glyph(if (shuffle) "shuffle" else "order", colors.secondary, Modifier.size(20.dp))
                Text(if (shuffle) "随机播放" else "顺序播放", color = colors.secondary, fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            QueueAction("plus", "将队列歌曲添加到歌单", colors.secondary, tracks.isNotEmpty(), outlined = true, onClick = onAdd)
            QueueAction("trash", "清空队列", colors.secondary, ready && tracks.isNotEmpty(), onClick = onClear)
        }
        if (tracks.isEmpty()) QueueEmpty("当前队列为空", colors)
        else {
            val listState = rememberLazyListState((tracks.indexOfFirst { it.id == active?.id } - 1).coerceAtLeast(0))
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 8.dp)) {
                items(tracks, key = Track::id) { track ->
                    QueueSongRow(track, track.id == active?.id, track.id in liked, ready, colors,
                        onPlay = { onPlay(track) }, onFavorite = { onFavorite(track) }, onRemove = { onRemove(track) })
                }
            }
        }
    }
}

@Composable
private fun RecentSongs(
    songs: List<Pair<Track, Long>>, active: Track?, ready: Boolean, liked: Set<String>, colors: QueueColors,
    onFavorite: (Track) -> Unit, onPlay: (Track) -> Unit
) {
    if (songs.isEmpty()) {
        QueueEmpty("还没有播放记录", colors)
        return
    }
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val groups = remember(songs, zone) {
        songs.groupBy { (_, time) -> Instant.ofEpochMilli(time).atZone(zone).toLocalDate() }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 5.dp, bottom = 8.dp)) {
        groups.forEach { (day, entries) ->
            item(key = day.toString()) {
                val heading = when (day) {
                    today -> "今天"
                    today.minusDays(1) -> "昨天"
                    else -> "${day.monthValue}月${day.dayOfMonth}日"
                }
                Text(heading, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 7.dp),
                    color = colors.secondary, fontSize = 14.sp)
            }
            items(entries, key = { it.first.id }) { (track, _) ->
                QueueSongRow(track, track.id == active?.id, track.id in liked, ready, colors,
                    onPlay = { onPlay(track) }, onFavorite = { onFavorite(track) })
            }
        }
    }
}

@Composable
private fun PlayedQueues(
    queues: List<PlayedQueue>, active: Track?, ready: Boolean, liked: Set<String>, colors: QueueColors,
    onFavorite: (Track) -> Unit, onForget: (String) -> Unit, onPlay: (Track, PlayedQueue, Long) -> Unit
) {
    if (queues.isEmpty()) {
        QueueEmpty("还没有已播歌单", colors)
        return
    }
    val pager = rememberPagerState { queues.size }
    val scope = rememberCoroutineScope()
    HorizontalPager(
        state = pager, modifier = Modifier.fillMaxSize(), userScrollEnabled = queues.size > 1,
        key = { queues[it].checkpoint.source.id }
    ) { page ->
        val queue = queues[page]
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${queue.checkpoint.source.name}(${queue.tracks.size}首)", Modifier.weight(1f),
                    color = colors.secondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                QueueAction("play", "继续播放此歌单", colors.secondary, ready, outlined = true) {
                    val saved = queue.tracks.firstOrNull { it.id == queue.checkpoint.trackId }
                    onPlay(saved ?: queue.tracks.first(), queue, if (saved == null) 0 else queue.checkpoint.position)
                }
                QueueAction("trash", "移除这条歌单记录", colors.secondary) { onForget(queue.checkpoint.source.id) }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 4.dp)) {
                items(queue.tracks, key = Track::id) { track ->
                    QueueSongRow(track, track.id == active?.id, track.id in liked, ready, colors,
                        onPlay = { onPlay(track, queue, 0) }, onFavorite = { onFavorite(track) })
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 17.dp).selectableGroup(),
                horizontalArrangement = Arrangement.Center
            ) {
                queues.indices.forEach { index ->
                    val selected = pager.currentPage == index
                    Box(
                        Modifier.size(width = 22.dp, height = 44.dp)
                            .selectable(selected, onClick = { scope.launch { pager.animateScrollToPage(index) } })
                            .semantics { contentDescription = "第 ${index + 1} 个歌单" },
                        contentAlignment = Alignment.Center
                    ) {
                        Spacer(Modifier.size(6.dp).background(if (selected) colors.secondary else colors.dot, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSongRow(
    track: Track, active: Boolean, liked: Boolean, ready: Boolean, colors: QueueColors,
    onPlay: () -> Unit, onFavorite: () -> Unit, onRemove: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 50.dp).clickable(enabled = ready, role = Role.Button, onClick = onPlay),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (active) colors.playing else colors.title)) { append(track.title) }
                    if (track.artist.isNotBlank()) {
                        withStyle(SpanStyle(color = colors.secondary, fontSize = 13.sp)) { append(" - ${track.artist}") }
                    }
                },
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, lineHeight = 22.sp
            )
            if (active) Glyph("equalizer", colors.playing, Modifier.size(17.dp), "当前歌曲")
        }
        QueueAction(if (liked) "heart-filled" else "heart",
            if (liked) "取消喜欢 ${track.title}" else "喜欢 ${track.title}",
            if (liked) colors.favorite else colors.secondary, onClick = onFavorite)
        if (onRemove != null) QueueAction("close", "移出队列 ${track.title}", colors.secondary, ready, onClick = onRemove)
    }
}

@Composable
private fun QueueAction(
    icon: String, label: String, tint: Color, enabled: Boolean = true, outlined: Boolean = false, onClick: () -> Unit
) {
    Box(
        Modifier.size(40.dp, 46.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        val color = if (enabled) tint else tint.copy(alpha = .35f)
        if (outlined) {
            Surface(Modifier.size(19.dp), shape = RoundedCornerShape(5.dp), color = Color.Transparent,
                border = BorderStroke(1.dp, color)) {
                Box(contentAlignment = Alignment.Center) { Glyph(icon, color, Modifier.size(15.dp)) }
            }
        } else Glyph(icon, color, Modifier.size(if (icon == "trash") 20.dp else 18.dp))
    }
}

@Composable
private fun QueueEmpty(message: String, colors: QueueColors) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = colors.secondary, fontSize = 15.sp)
    }
}

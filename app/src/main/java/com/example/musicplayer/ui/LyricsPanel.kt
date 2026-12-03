package com.example.musicplayer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.LyricLine
import com.example.musicplayer.metadata.TrackLyrics

@Composable
internal fun LyricsPanel(
    track: Track,
    state: TrackLyrics?,
    position: Int,
    playing: Boolean,
    readPosition: () -> Int,
    onSeek: (Int) -> Unit,
    onFind: () -> Unit,
    modifier: Modifier,
    playbackControl: @Composable () -> Unit
) {
    val repository = LocalTrackMetadata.current
    val colors = MaterialTheme.colorScheme
    val leadingEdge = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 0f else 1f
    val highlight = colors.primary
    val unsung = lerp(colors.onSurfaceVariant, colors.background, .19f)
    val inactive = lerp(colors.onSurfaceVariant, colors.background, .33f)
    val lyrics = state?.lyrics
    val timed = lyrics != null && lyrics.lines.isNotEmpty()
    val scroll = rememberLazyListState()
    val dragging by scroll.interactionSource.collectIsDraggedAsState()
    var following by remember { mutableStateOf(true) }
    var adjusting by remember { mutableStateOf(false) }
    val wordSynced = remember(lyrics) { lyrics?.lines?.any { it.words.isNotEmpty() } == true }
    var framePosition by remember { mutableIntStateOf(position) }
    val livePosition: () -> Int = {
        if (playing && wordSynced) framePosition else position
    }
    val active by remember(state, playing, wordSynced, position) {
        derivedStateOf { lyrics?.lineAt(livePosition(), state.delayMs) ?: -1 }
    }

    LaunchedEffect(track.id, playing, wordSynced) {
        if (playing && wordSynced) {
            framePosition = readPosition()
            while (true) withFrameNanos { framePosition = readPosition() }
        }
    }

    LaunchedEffect(dragging, timed) {
        if (dragging && timed) following = false
    }
    LaunchedEffect(active, following, timed) {
        if (timed && following) scroll.animateScrollToItem((active - 2).coerceAtLeast(0))
    }

    Column(modifier.fillMaxWidth().padding(top = 12.dp)) {
        when {
            state == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(25.dp))
            }
            lyrics == null -> Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("还没有歌词", color = colors.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onFind) { Text("查找歌词") }
            }
            else -> LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), state = scroll,
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                if (!timed) {
                    item { Text(lyrics.text, fontSize = 20.sp, lineHeight = 32.sp, color = colors.onSurface) }
                } else {
                    itemsIndexed(lyrics.lines, key = { _, line -> line.timeMs }) { index, line ->
                        val selected = index == active
                        val emphasis by animateFloatAsState(if (selected) 1f else 0f, tween(220), label = "Lyric emphasis")
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSeek((line.timeMs + state.delayMs).coerceAtLeast(0))
                                    following = true
                                }
                                .padding(horizontal = 2.dp, vertical = 10.dp)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(leadingEdge, .5f)
                                    scaleX = .97f + .03f * emphasis
                                    scaleY = scaleX
                                }
                        ) {
                            if (selected && line.words.isNotEmpty()) {
                                KaraokeLine(line, highlight, unsung) { livePosition() - state.delayMs }
                            } else {
                                Text(
                                    line.text.ifBlank { "· · ·" },
                                    color = if (selected) highlight else inactive,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 24.sp, lineHeight = 34.sp
                                )
                            }
                            line.translation?.let { translation ->
                                Text(
                                    translation, Modifier.padding(top = 4.dp),
                                    color = if (selected) colors.onSurface else inactive,
                                    fontSize = 15.sp, lineHeight = 23.sp
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowRow(Modifier.weight(1f)) {
                if (timed && !following) TextButton(onClick = { following = true }) { Text("回到当前句") }
                if (timed) TextButton(onClick = { adjusting = true }) { Text("调时间") }
                if (lyrics != null) TextButton(onClick = onFind) { Text("更换歌词") }
            }
            playbackControl()
        }
    }
    if (adjusting && state != null) {
        AlertDialog(
            onDismissRequest = { adjusting = false },
            title = { Text("歌词时间") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val sign = if (state.delayMs > 0) "+" else ""
                    Text("${sign}${state.delayMs} 毫秒", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { repository?.setLyricsDelay(track, state.delayMs - 250) }) { Text("提前") }
                        TextButton(onClick = { repository?.setLyricsDelay(track, 0) }) { Text("重置") }
                        TextButton(onClick = { repository?.setLyricsDelay(track, state.delayMs + 250) }) { Text("延后") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { adjusting = false }) { Text("完成") } }
        )
    }
}

@Composable
private fun KaraokeLine(line: LyricLine, highlight: Color, unsung: Color, position: () -> Int) {
    var layout by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        line.text,
        Modifier.drawWithContent {
            drawContent()
            val result = layout ?: return@drawWithContent
            val time = position()
            val current = line.words.firstOrNull { it.endMs > time }
            val glow = Shadow(highlight.copy(alpha = .3f), blurRadius = 3.dp.toPx())
            val completed = current?.start ?: line.text.length
            if (completed > 0) {
                clipPath(result.getPathForRange(0, completed)) { drawText(result, color = highlight) }
            }
            if (current == null || time <= current.startMs) return@drawWithContent
            val progress = (time - current.startMs).toFloat() / (current.endMs - current.startMs)
            val firstRow = result.getLineForOffset(current.start)
            val lastRow = result.getLineForOffset(current.end - 1)
            val rowCount = lastRow - firstRow + 1
            for (row in firstRow..lastRow) {
                val fill = (progress * rowCount - (row - firstRow)).coerceIn(0f, 1f)
                if (fill == 0f) break
                val start = maxOf(current.start, result.getLineStart(row))
                val end = minOf(current.end, result.getLineEnd(row))
                if (end <= start) continue
                val first = result.getBoundingBox(start)
                val last = result.getBoundingBox(end - 1)
                val left = minOf(first.left, last.left)
                val right = maxOf(first.right, last.right)
                val width = (right - left) * fill
                val rtl = result.getBidiRunDirection(start) == ResolvedTextDirection.Rtl
                clipPath(result.getPathForRange(start, end)) {
                    clipRect(left = if (rtl) right - width else left, right = if (rtl) right else left + width) {
                        drawText(result, color = highlight, shadow = glow)
                    }
                }
            }
        },
        color = unsung, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 34.sp,
        onTextLayout = { layout = it }
    )
}

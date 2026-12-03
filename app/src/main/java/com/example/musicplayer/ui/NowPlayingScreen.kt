package com.example.musicplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.TrackArtwork
import com.example.musicplayer.metadata.TrackLyrics
import com.example.musicplayer.metadata.LyricLine
import com.example.musicplayer.playback.Playback
import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.settings.AudioEffectsStore
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NowPlaying(
    song: Track, artwork: TrackArtwork?, playback: Playback, favorite: Boolean, contentPadding: PaddingValues,
    trackLyrics: TrackLyrics?, currentLyric: LyricLine?, audioEffects: AudioEffectsStore,
    onBack: () -> Unit, onMore: () -> Unit, onLyrics: () -> Unit, onFavorite: () -> Unit, onQueue: () -> Unit
) {
    val effectSettings by audioEffects.settings.collectAsState()
    var effectsOpen by rememberSaveable { mutableStateOf(false) }
    val pager = rememberPagerState { 2 }
    BackHandler(effectsOpen) { effectsOpen = false }
    if (effectsOpen) {
        AudioEffectsScreen(effectSettings, contentPadding, { effectsOpen = false }, audioEffects::setEnabled, audioEffects::select)
        return
    }

    val colors = MaterialTheme.colorScheme
    val tint = playerCoverTint(song, artwork)
    val lyricsBackdrop by animateFloatAsState(if (pager.currentPage == 1) 1f else 0f, tween(260), label = "Lyrics background")
    val backdrop = Brush.verticalGradient(
        0f to colors.background,
        .62f to lerp(colors.background, colors.primaryContainer, .10f * lyricsBackdrop),
        1f to lerp(
            lerp(colors.background, tint, .26f),
            lerp(colors.background, colors.primaryContainer, .20f),
            lyricsBackdrop
        )
    )
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().background(backdrop).padding(contentPadding)
            .padding(horizontal = 24.dp).padding(top = 4.dp, bottom = 12.dp)
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            GlyphButton("down", "收起播放器", modifier = Modifier.align(Alignment.CenterStart), onClick = onBack)
            Row(
                Modifier.clip(CircleShape).background(colors.surfaceContainer)
                    .selectableGroup().padding(3.dp)
            ) {
                listOf("封面", "歌词").forEachIndexed { index, label ->
                    val selected = pager.currentPage == index
                    Text(
                        label,
                        Modifier.clip(CircleShape).background(if (selected) colors.surface else Color.Transparent)
                            .selectable(selected, role = Role.Tab) { scope.launch { pager.animateScrollToPage(index) } }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) colors.primary else colors.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
            GlyphButton("more", "歌曲操作", modifier = Modifier.align(Alignment.CenterEnd), onClick = onMore)
        }

        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            if (page == 0) {
                CoverPage(song, artwork, playback, favorite, currentLyric, trackLyrics, effectSettings.activePreset,
                    onFavorite, onQueue, onEffects = { effectsOpen = true })
            } else {
                Column(Modifier.fillMaxSize().padding(top = 18.dp)) {
                    SongHeading(song, favorite, onFavorite)
                    key(song.id) {
                        LyricsPanel(
                            song, trackLyrics, playback.position, playback.playing, playback::currentPositionMs,
                            playback::seek, onLyrics, Modifier.weight(1f)
                        ) {
                            PlayPauseButton(playback, compact = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverPage(
    song: Track, artwork: TrackArtwork?, playback: Playback, favorite: Boolean,
    currentLyric: LyricLine?, trackLyrics: TrackLyrics?,
    activePreset: AudioEffectPreset?, onFavorite: () -> Unit, onQueue: () -> Unit, onEffects: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight && maxHeight < 440.dp) {
            Row(
                Modifier.fillMaxSize().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerCover(song, artwork, Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f)) {
                    SongHeading(song, favorite, onFavorite)
                    CoverLyric(trackLyrics, currentLyric)
                    AudioEffectsButton(activePreset, onEffects)
                    PlaybackProgress(song, playback)
                    TransportControls(playback, onQueue)
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(top = 20.dp, bottom = 14.dp),
                    contentAlignment = BiasAlignment(0f, -.55f)
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        PlayerCover(song, artwork, Modifier.weight(1f, fill = false).fillMaxWidth().padding(bottom = 22.dp))
                        SongHeading(song, favorite, onFavorite)
                        CoverLyric(trackLyrics, currentLyric)
                    }
                }
                AudioEffectsButton(activePreset, onEffects)
                PlaybackProgress(song, playback)
                TransportControls(playback, onQueue)
            }
        }
    }
}

@Composable
private fun PlayerCover(song: Track, artwork: TrackArtwork?, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight, 520.dp)
        if (side > 0.dp) {
            RecordCover(song, side, artwork)
        }
    }
}

@Composable
private fun SongHeading(song: Track, favorite: Boolean, onFavorite: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    song.title, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text(
                    song.artist, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            GlyphButton(
                if (favorite) "heart-filled" else "heart", if (favorite) "取消喜欢" else "加入我喜欢",
                tint = if (favorite) colors.primary else colors.onSurface, onClick = onFavorite
            )
        }
    }
}

@Composable
private fun CoverLyric(state: TrackLyrics?, line: LyricLine?) {
    val lines = state?.lyrics?.lines.orEmpty()
    if (lines.isEmpty()) return
    val hasTranslation = remember(lines) { lines.any { it.translation != null } }
    Text(
        line?.text?.lineSequence()?.firstOrNull { it.isNotBlank() }.orEmpty(),
        Modifier.fillMaxWidth().padding(top = 14.dp),
        style = MaterialTheme.typography.bodyLarge, minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
    if (hasTranslation) {
        Text(
            line?.translation?.lineSequence()?.firstOrNull { it.isNotBlank() }.orEmpty(),
            Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium, minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackProgress(song: Track, playback: Playback) {
    val colors = MaterialTheme.colorScheme
    var scrubbing by remember(song.id) { mutableStateOf<Float?>(null) }
    val duration = playback.duration.coerceAtLeast(1).toFloat()
    val position = (scrubbing ?: playback.position.toFloat()).coerceIn(0f, duration)
    val enabled = playback.ready && playback.duration > 0
    val progressColor = if (enabled) colors.primary else colors.outline
    val thumbSize = 10.dp
    Slider(
        value = position,
        onValueChange = { scrubbing = it },
        onValueChangeFinished = {
            scrubbing?.let { playback.seek(it.toInt()) }
            scrubbing = null
        },
        valueRange = 0f..duration, enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        thumb = { Box(Modifier.size(thumbSize).background(progressColor, CircleShape)) },
        track = {
            // Match the thumb's measured height so both are centered on the same pixel row.
            Canvas(Modifier.fillMaxWidth().height(thumbSize)) {
                val stroke = 3.dp.toPx()
                val rtl = layoutDirection == LayoutDirection.Rtl
                val start = Offset(if (rtl) size.width else 0f, center.y)
                val end = Offset(if (rtl) 0f else size.width, center.y)
                drawLine(colors.outline.copy(alpha = .35f), start, end, stroke, StrokeCap.Round)
                if (position > 0f) {
                    val progress = start + (end - start) * (position / duration)
                    drawLine(progressColor, start, progress, stroke, StrokeCap.Round)
                }
            }
        }
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(playTime(position.toInt()), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(playTime(playback.duration), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TransportControls(playback: Playback, onQueue: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            GlyphButton("previous", "上一首", enabled = playback.ready) { playback.skip(-1) }
        }
        PlayPauseButton(playback)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            GlyphButton("next", "下一首", enabled = playback.ready) { playback.skip(1) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            GlyphButton("queue", "播放列表", onClick = onQueue)
        }
    }
}

@Composable
private fun PlayPauseButton(playback: Playback, compact: Boolean = false) {
    FilledIconButton(
        onClick = playback::toggle, enabled = playback.ready,
        modifier = Modifier.size(if (compact) 52.dp else 64.dp), shape = CircleShape
    ) {
        Glyph(
            if (playback.playing) "pause" else "play", LocalContentColor.current,
            Modifier.size(if (compact) 24.dp else 30.dp), if (playback.playing) "暂停" else "播放"
        )
    }
}

internal fun playTime(ms: Int): String {
    val seconds = ms / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

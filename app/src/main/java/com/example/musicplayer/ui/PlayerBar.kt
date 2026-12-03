package com.example.musicplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.LyricLine
import com.example.musicplayer.metadata.TrackArtwork

private val tabs = listOf("曲库" to "music", "歌单" to "list", "我的" to "person")

@Composable
internal fun PlayerBar(
    tab: String, track: Track?, artwork: TrackArtwork?, playing: Boolean, ready: Boolean, favorite: Boolean,
    currentLyric: LyricLine?,
    onOpen: () -> Unit, onFavorite: () -> Unit, onToggle: () -> Unit, onQueue: () -> Unit,
    onTab: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(shadowElevation = 6.dp, color = colors.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            if (track != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
                    color = colors.surfaceContainer, shape = RoundedCornerShape(19.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button, onClickLabel = "打开正在播放", onClick = onOpen)
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackCover(track, Modifier.size(43.dp), 12.dp, artwork = artwork)
                            val original = when {
                                !playing -> "${track.title} - ${track.artist}"
                                else -> currentLyric?.text?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: track.title
                            }
                            val translation = currentLyric?.translation?.lineSequence()?.firstOrNull { it.isNotBlank() }
                            Column(Modifier.weight(1f)) {
                                key(track.id, playing, original, translation) {
                                    Text(
                                        original, Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE),
                                        style = MaterialTheme.typography.titleSmall, maxLines = 1
                                    )
                                    if (translation != null) {
                                        Text(
                                            translation, Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant, maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        GlyphButton(if (favorite) "heart-filled" else "heart",
                            if (favorite) "取消喜欢" else "喜欢",
                            tint = if (favorite) colors.primary else colors.onSurface, onClick = onFavorite)
                        GlyphButton(if (playing) "pause" else "play", if (playing) "暂停" else "播放",
                            enabled = ready, onClick = onToggle)
                        GlyphButton("queue", "播放列表", onClick = onQueue)
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("暂无播放", Modifier.weight(1f), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    GlyphButton("queue", "播放列表", onClick = onQueue)
                }
            }
            Row(Modifier.fillMaxWidth().selectableGroup().padding(top = 3.dp)) {
                tabs.forEach { (label, glyph) ->
                    val selected = tab == label
                    val tint = if (selected) colors.primary else colors.onSurfaceVariant
                    Column(
                        Modifier.weight(1f).selectable(selected, role = Role.Tab, onClick = { onTab(label) })
                            .padding(top = 5.dp, bottom = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.size(width = 42.dp, height = 26.dp)
                                .background(if (selected) colors.primaryContainer else colors.surface, CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Glyph(glyph, tint, Modifier.size(20.dp)) }
                        Text(label, color = tint, style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

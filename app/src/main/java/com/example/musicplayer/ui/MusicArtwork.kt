package com.example.musicplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.TrackArtwork
import com.example.musicplayer.metadata.TrackMetadata
import com.example.musicplayer.metadata.rethrowCancellation
import kotlinx.coroutines.flow.collectLatest

internal val LocalTrackMetadata = staticCompositionLocalOf<TrackMetadata?> { null }

@Composable
internal fun rememberTrackArtwork(track: Track?): TrackArtwork? {
    val repository = LocalTrackMetadata.current
    if (repository == null || track?.uri == null) return TrackArtwork.Missing

    val artwork = remember(repository, track.id) { mutableStateOf(repository.cachedArtwork(track)) }
    LaunchedEffect(repository, track) {
        repository.artworkRevision.collectLatest {
            artwork.value = runCatching { TrackArtwork(repository.artwork(track)) }
                .rethrowCancellation().getOrElse { artwork.value ?: TrackArtwork.Missing }
        }
    }
    return artwork.value
}

@Composable
internal fun playerCoverTint(track: Track, artwork: TrackArtwork?): Color {
    if (artwork == null) return MaterialTheme.colorScheme.background
    val bitmap = artwork.bitmap
    return remember(bitmap, track.art) {
        bitmap?.let { Color(it.getPixel(it.width / 2, it.height / 3)) }
            ?: coverColors[track.art.mod(coverColors.size)][1]
    }
}

@Composable
internal fun TrackCover(
    track: Track?, modifier: Modifier, corner: Dp, artwork: TrackArtwork? = rememberTrackArtwork(track)
) {
    val bitmap = artwork?.bitmap
    Box(modifier.clip(RoundedCornerShape(corner))) {
        when {
            bitmap != null -> Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            artwork != null -> CoverArt(track?.art ?: 0, Modifier.fillMaxSize(), corner)
            else -> Spacer(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
        }
    }
}

private val coverColors = listOf(
    listOf(Color(0xFFD1E7AC), Color(0xFF759F75), Color(0xFF20513B), Color(0xFFFFF1BE)),
    listOf(Color(0xFFFFCB9B), Color(0xFF5F9BA3), Color(0xFF153E56), Color(0xFFFFE9C2)),
    listOf(Color(0xFF897AAD), Color(0xFF55528E), Color(0xFF232847), Color(0xFFEAD6FF))
)

@Composable
internal fun CoverArt(index: Int, modifier: Modifier, corner: Dp) {
    val (sky, middle, ground, sun) = coverColors[index.mod(coverColors.size)]
    Canvas(modifier.clip(RoundedCornerShape(corner))) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(sky, middle, ground)))
        drawCircle(sun.copy(alpha = .18f), w * .22f, Offset(w * .68f, h * .31f))
        drawCircle(sun, w * .115f, Offset(w * .68f, h * .31f))
        val distant = Path().apply {
            moveTo(0f, h * .61f)
            cubicTo(w * .19f, h * .48f, w * .27f, h * .79f, w * .55f, h * .57f)
            cubicTo(w * .76f, h * .42f, w * .88f, h * .47f, w, h * .51f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(distant, Brush.verticalGradient(listOf(middle, ground), startY = h * .43f, endY = h))
        val near = Path().apply {
            moveTo(0f, h * .72f)
            cubicTo(w * .26f, h * .57f, w * .40f, h * .79f, w * .63f, h * .83f)
            cubicTo(w * .81f, h * .87f, w * .92f, h * .76f, w, h * .70f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(near, ground)
        repeat(7) { i ->
            val y = h * (.55f + i * .052f)
            val contour = Path().apply {
                moveTo(w * -.05f, y)
                cubicTo(w * .18f, y - h * .08f, w * .37f, y + h * .23f, w * 1.08f, y - h * .02f)
            }
            drawPath(contour, sun.copy(alpha = .22f), style = Stroke(width = (w * .008f).coerceAtLeast(.6f)))
        }
    }
}

@Composable
internal fun GlyphButton(
    kind: String,
    label: String,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Glyph(kind, if (enabled) tint else tint.copy(alpha = .38f), Modifier.size(23.dp), label)
    }
}

@Composable
internal fun Glyph(kind: String, tint: Color, modifier: Modifier, label: String? = null) {
    val semantics = if (label == null) Modifier else Modifier.semantics { contentDescription = label }
    Canvas(modifier.then(semantics)) {
        val u = size.minDimension / 24f
        fun point(x: Number, y: Number) = Offset(x.toFloat() * u, y.toFloat() * u)
        fun line(x1: Number, y1: Number, x2: Number, y2: Number, width: Float = 1.9f) =
            drawLine(tint, point(x1, y1), point(x2, y2), width * u, StrokeCap.Round)
        fun dot(x: Number, y: Number, radius: Float = 1.55f) = drawCircle(tint, radius * u, point(x, y))
        fun triangle(x: Float, direction: Int) {
            val path = Path().apply {
                moveTo(x * u, 4.5f * u)
                lineTo((x + direction * 12f) * u, 12f * u)
                lineTo(x * u, 19.5f * u)
                close()
            }
            drawPath(path, tint)
        }
        when (kind) {
            "play" -> triangle(7f, 1)
            "pause" -> {
                line(8, 5, 8, 19, 3.4f)
                line(16, 5, 16, 19, 3.4f)
            }
            "next" -> { triangle(5f, 1); line(19, 5, 19, 19, 2.5f) }
            "previous" -> { triangle(19f, -1); line(5, 5, 5, 19, 2.5f) }
            "plus" -> { line(12, 5, 12, 19); line(5, 12, 19, 12) }
            "search" -> {
                drawCircle(tint, 6.2f * u, point(10, 10), style = Stroke(1.9f * u))
                line(14.6, 14.6, 20, 20)
            }
            "more" -> { dot(5, 12); dot(12, 12); dot(19, 12) }
            "back" -> { line(6, 12, 19, 12); line(6, 12, 12, 6); line(6, 12, 12, 18) }
            "forward" -> { line(9, 6, 15, 12); line(15, 12, 9, 18) }
            "down" -> { line(5, 9, 12, 16); line(12, 16, 19, 9) }
            "equalizer" -> { line(5, 10, 5, 18); line(12, 5, 12, 18); line(19, 8, 19, 18) }
            "list" -> { line(4, 6, 20, 6); line(4, 12, 20, 12); line(4, 18, 15, 18) }
            "queue" -> {
                line(4, 5.5, 20, 5.5)
                line(4, 11, 20, 11)
                line(4, 16.5, 11, 16.5)
                val play = Path().apply {
                    moveTo(15 * u, 14 * u)
                    lineTo(21 * u, 18 * u)
                    lineTo(15 * u, 22 * u)
                    close()
                }
                drawPath(play, tint)
            }
            "close" -> { line(6, 6, 18, 18); line(18, 6, 6, 18) }
            "trash" -> {
                line(4, 6, 20, 6)
                line(9, 3, 15, 3)
                drawPath(Path().apply {
                    moveTo(6 * u, 6 * u)
                    lineTo(7 * u, 20 * u)
                    quadraticTo(7.2f * u, 21 * u, 9 * u, 21 * u)
                    lineTo(15 * u, 21 * u)
                    quadraticTo(16.8f * u, 21 * u, 17 * u, 20 * u)
                    lineTo(18 * u, 6 * u)
                }, tint, style = Stroke(1.7f * u, cap = StrokeCap.Round))
                line(10, 10, 10.5, 17, 1.6f)
                line(14, 10, 13.5, 17, 1.6f)
            }
            "shuffle" -> {
                val width = 1.8f * u
                drawPath(Path().apply {
                    moveTo(3 * u, 6 * u)
                    cubicTo(10 * u, 6 * u, 13 * u, 18 * u, 18 * u, 18 * u)
                    lineTo(21 * u, 18 * u)
                }, tint, style = Stroke(width, cap = StrokeCap.Round))
                drawPath(Path().apply {
                    moveTo(3 * u, 18 * u)
                    quadraticTo(6 * u, 18 * u, 9 * u, 14.5f * u)
                    moveTo(13 * u, 9.5f * u)
                    quadraticTo(16 * u, 6 * u, 18 * u, 6 * u)
                    lineTo(21 * u, 6 * u)
                }, tint, style = Stroke(width, cap = StrokeCap.Round))
                line(18, 3, 21, 6, 1.8f); line(21, 6, 18, 9, 1.8f)
                line(18, 15, 21, 18, 1.8f); line(21, 18, 18, 21, 1.8f)
            }
            "order" -> {
                line(4, 6, 20, 6)
                line(4, 12, 20, 12)
                line(4, 18, 14, 18)
                line(17, 15, 20, 18)
                line(20, 18, 17, 21)
            }
            "person" -> {
                drawCircle(tint, 3.3f * u, point(12, 7), style = Stroke(1.8f * u))
                drawPath(Path().apply {
                    moveTo(4.5f * u, 20 * u)
                    cubicTo(5f * u, 12 * u, 19f * u, 12 * u, 19.5f * u, 20 * u)
                }, tint, style = Stroke(1.8f * u, cap = StrokeCap.Round))
            }
            "settings" -> {
                line(4, 6, 20, 6); line(4, 12, 20, 12); line(4, 18, 20, 18)
                dot(8, 6, 2.7f); dot(16, 12, 2.7f); dot(11, 18, 2.7f)
            }
            "music" -> {
                drawOval(tint, point(4, 14), Size(8 * u, 6 * u))
                line(11, 16, 11, 4)
                line(11, 4, 19, 7)
            }
            "heart", "heart-filled" -> {
                val path = Path().apply {
                    moveTo(12 * u, 20.5f * u)
                    cubicTo(7 * u, 17 * u, 3 * u, 13.5f * u, 3 * u, 9 * u)
                    cubicTo(3 * u, 4 * u, 9 * u, 2.5f * u, 12 * u, 7 * u)
                    cubicTo(15 * u, 2.5f * u, 21 * u, 4 * u, 21 * u, 9 * u)
                    cubicTo(21 * u, 13.5f * u, 17 * u, 17 * u, 12 * u, 20.5f * u)
                    close()
                }
                if (kind == "heart-filled") drawPath(path, tint)
                else drawPath(path, tint, style = Stroke(1.8f * u, join = StrokeJoin.Round))
            }
        }
    }
}

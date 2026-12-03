package com.example.musicplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.TrackArtwork

@Composable
internal fun RecordCover(song: Track, side: Dp, artwork: TrackArtwork?) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    Surface(Modifier.size(side), shape = RoundedCornerShape(20.dp), shadowElevation = 6.dp) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val unit = size.minDimension
                val recordCenter = center
                val rimRadius = unit * .425f
                val recordRadius = unit * .399f
                val metal = if (dark) {
                    listOf(Color(0xFF565D62), Color(0xFF33393D), Color(0xFF4A5055))
                } else {
                    listOf(Color(0xFFE0E5E8), Color(0xFFAAB3B9), Color(0xFFCCD2D6))
                }
                drawRect(Brush.linearGradient(metal, end = Offset(unit * .87f, unit)))
                drawCircle(Color.Black.copy(alpha = .22f), rimRadius + unit * .012f, recordCenter + Offset(0f, unit * .012f))
                drawCircle(
                    Brush.linearGradient(
                        listOf(Color(0xFFE0E6E8), Color(0xFF596167), Color(0xFFB8C1C7)),
                        start = Offset(unit * .12f, unit * .12f), end = Offset(unit * .88f, unit * .88f)
                    ),
                    rimRadius, recordCenter
                )
                drawCircle(Color(0xFF08090A), recordRadius, recordCenter)
                drawCircle(
                    Brush.sweepGradient(
                        0f to Color(0xFF24282C), .13f to Color(0xFF0D0F11),
                        .35f to Color(0xFF070809), .54f to Color(0xFF3F444A),
                        .66f to Color(0xFF0A0B0D), .88f to Color(0xFF0E1012),
                        1f to Color(0xFF24282C),
                        center = recordCenter
                    ),
                    recordRadius - unit * .005f, recordCenter
                )
                repeat(32) { groove ->
                    val radius = unit * (.248f + groove * .0045f)
                    drawCircle(
                        Color.White.copy(alpha = if (groove % 6 == 0) .16f else .065f),
                        radius, recordCenter, style = Stroke(width = unit * .0013f)
                    )
                }
                drawCircle(Color(0xFF34383D), unit * .247f, recordCenter)
            }
            TrackCover(song, Modifier.size(side * .45f).clip(CircleShape), 0.dp, artwork = artwork)
            Canvas(Modifier.fillMaxSize()) {
                val unit = size.minDimension
                val pivot = Offset(unit * .875f, unit * .131f)
                val cartridge = Offset(unit * .785f, unit * .812f)
                val arm = Path().apply {
                    moveTo(pivot.x, pivot.y)
                    lineTo(unit * .874f, unit * .579f)
                    cubicTo(unit * .874f, unit * .677f, unit * .823f, unit * .754f, cartridge.x, cartridge.y)
                }
                val armWidth = unit * .016f
                drawPath(arm, Color(0xFF33383D), style = Stroke(armWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(
                    arm, Color(0xFFC4CCD0), style = Stroke(armWidth * .46f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawCircle(Color(0xFF25292D), unit * .063f, pivot)
                drawCircle(
                    Brush.radialGradient(listOf(Color(0xFF9BA4AB), Color(0xFF383F45)), pivot, unit * .048f),
                    unit * .046f, pivot
                )
                drawCircle(Color(0xFFB2BBC0), unit * .044f, pivot, style = Stroke(unit * .004f))
                rotate(35f, cartridge) {
                    val width = unit * .042f
                    val height = unit * .075f
                    val topLeft = Offset(cartridge.x - width / 2, cartridge.y - height / 2)
                    drawRect(Color(0xFF34393D), topLeft, Size(width, height))
                    drawRect(
                        Color(0xFFBCC4C8), topLeft + Offset(width * .14f, height * .57f),
                        Size(width * .72f, height * .26f)
                    )
                }
            }
        }
    }
}

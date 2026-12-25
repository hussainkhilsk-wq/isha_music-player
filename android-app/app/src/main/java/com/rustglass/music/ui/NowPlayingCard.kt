package com.rustglass.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rustglass.music.theme.ThemeEngine
import kotlin.math.min

@Composable
fun NowPlayingCard(
    state: NowPlayingState,
    theme: ThemeEngine,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    loopA: Long?,
    loopB: Long?,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
) {
    val accent = theme.accentColor()
    val radius = theme.cornerRadius.dp
    Surface(
        color = theme.surfaceColor(),
        shape = RoundedCornerShape(radius),
        border = androidx.compose.foundation.BorderStroke(1.dp, theme.borderColor()),
        modifier = Modifier.fillMaxSize().shadow((theme.shadowDepth * 18).dp, RoundedCornerShape(radius)),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 17.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("NOW PLAYING", color = Color(0xFF9296A0), fontSize = 9.sp, letterSpacing = 1.4.sp)
                    Text(theme.presetName, color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Text("RUST  /  OFFLINE", color = Color(0xFF777C86), fontSize = 8.sp, letterSpacing = 0.8.sp)
            }

            val pulseScale = 1f + min(state.spectrum.maxOrNull() ?: 0f, 1f) * 0.04f * theme.glowIntensity
            Box(
                Modifier.size(230.dp).shadow(22.dp, CircleShape).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF343139), Color(0xFF17171A), Color(0xFF0E0E10))))
                    .border((1.5f + pulseScale).dp, accent.copy(alpha = 0.18f + theme.glowIntensity * 0.32f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize().padding(15.dp)) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radiusPx = min(size.width, size.height) * 0.47f
                    for (ring in 0..10) {
                        drawCircle(
                            color = Color.White.copy(alpha = if (ring % 3 == 0) 0.08f else 0.035f),
                            radius = radiusPx * (0.32f + ring * 0.061f),
                            center = center,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                        )
                    }
                    val bandCount = state.spectrum.size.coerceAtLeast(1)
                    state.spectrum.forEachIndexed { index, magnitude ->
                        val angle = (index.toFloat() / bandCount) * 360f
                        val length = (5f + magnitude.coerceIn(0f, 1f) * 13f * theme.glowIntensity).dp.toPx()
                        val radians = Math.toRadians(angle.toDouble())
                        val start = Offset(center.x + kotlin.math.cos(radians).toFloat() * radiusPx * 0.9f, center.y + kotlin.math.sin(radians).toFloat() * radiusPx * 0.9f)
                        val end = Offset(center.x + kotlin.math.cos(radians).toFloat() * (radiusPx * 0.9f + length), center.y + kotlin.math.sin(radians).toFloat() * (radiusPx * 0.9f + length))
                        drawLine(accent.copy(alpha = 0.35f + magnitude.coerceIn(0f, 1f) * 0.6f), start, end, strokeWidth = 2.dp.toPx())
                    }
                }
                Box(
                    Modifier.size(78.dp).shadow(12.dp, CircleShape).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFFF7D6C1), accent, Color(0xFF542B42)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("RG", color = Color(0xFF21191B), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(state.title, color = Color(0xFFF4F1F4), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(state.artist, color = Color(0xFF9B98A0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                state.error?.takeIf(String::isNotBlank)?.let {
                    Spacer(Modifier.height(5.dp))
                    Text(it, color = Color(0xFFFF9E83), fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            Column(Modifier.fillMaxWidth()) {
                val duration = state.durationMs.coerceAtLeast(0)
                val progress = if (duration > 0) state.positionMs.toFloat().coerceIn(0f, duration.toFloat()) else 0f
                Slider(
                    value = progress,
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                    enabled = duration > 0,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Color(0xFF34343A)),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(state.positionMs), color = Color(0xFF99959D), fontSize = 10.sp)
                    val loopLabel = when {
                        loopA == null -> "A–B  OFF"
                        loopB == null -> "SET POINT B"
                        else -> "A–B  ON"
                    }
                    Text(
                        loopLabel,
                        color = if (loopA == null) Color(0xFF99959D) else accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            when {
                                loopA == null -> onSetLoopA()
                                loopB == null -> onSetLoopB()
                                else -> onClearLoop()
                            }
                        },
                    )
                    Text(formatTime(duration), color = Color(0xFF99959D), fontSize = 10.sp)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                TextControl("PREV", theme, false, onPrevious)
                TextControl(if (state.isPlaying) "Ⅱ" else "▶", theme, true, onPlayPause)
                TextControl("NEXT", theme, false, onNext)
            }
        }
    }
}

@Composable
private fun TextControl(label: String, theme: ThemeEngine, primary: Boolean, onClick: () -> Unit) {
    val shape = if (primary) CircleShape else RoundedCornerShape(50)
    Box(
        Modifier
            .size(if (primary) 68.dp else 52.dp)
            .shadow(10.dp, shape)
            .clip(shape)
            .background(if (primary) theme.accentColor() else Color(0xFF222329))
            .border(1.dp, if (primary) theme.accentColor() else theme.borderColor(), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) Color(0xFF241A19) else Color(0xFFE7E2E8), fontSize = if (primary) 19.sp else 10.sp, fontWeight = FontWeight.Bold)
    }
}

fun formatTime(milliseconds: Long): String {
    val seconds = (milliseconds.coerceAtLeast(0) / 1000)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

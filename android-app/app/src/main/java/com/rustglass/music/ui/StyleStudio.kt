package com.rustglass.music.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rustglass.music.RustBridge
import com.rustglass.music.theme.ThemeEngine

@Composable
fun StyleStudio(theme: ThemeEngine, onImport: () -> Unit, onExport: () -> Unit) {
    Surface(
        color = theme.surfaceColor(),
        shape = RoundedCornerShape(theme.cornerRadius.dp),
        border = BorderStroke(1.dp, theme.borderColor()),
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(19.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("STYLE STUDIO  /  ${theme.presetName}", color = theme.accentColor(), fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            StyleSlider("GLASS BLEND", theme.glassBlend, { theme.glassBlend = it }, theme)
            StyleSlider("SHADOW DEPTH", theme.shadowDepth, { theme.shadowDepth = it }, theme)
            StyleSlider("DISC GLOW", theme.glowIntensity, { theme.glowIntensity = it }, theme)
            StyleSlider("ACCENT TONE", theme.accentHue, { theme.accentHue = it }, theme)
            StyleSlider("CORNER RADIUS", theme.cornerRadius, { theme.cornerRadius = it }, theme, 8f..36f)
            var gain by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
            StyleSlider("PRE-AMP GAIN", gain, { gain = it; RustBridge.nativeSetGain(it) }, theme, 0f..2f)
            var speed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
            StyleSlider("PLAYBACK SPEED", speed, { speed = it; RustBridge.nativeSetSpeed(it) }, theme, 0.5f..2f)
            Spacer(Modifier.height(2.dp))
            Text("10-BAND EQUALIZER", color = Color.White, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            val frequencies = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                frequencies.forEachIndexed { index, label ->
                    ColumnEqualizerSlider(label, index, theme)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        repeat(10) { RustBridge.nativeSetEqBand(it, 0f) }
                        RustBridge.nativeSetGain(1f)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF292A30)),
                    modifier = Modifier.weight(1f),
                ) { Text("FLAT EQ", fontSize = 10.sp) }
                Button(
                    onClick = { theme.save() },
                    colors = ButtonDefaults.buttonColors(containerColor = theme.accentColor()),
                    modifier = Modifier.weight(1f),
                ) { Text("SAVE STYLE", color = Color(0xFF21191B), fontSize = 10.sp) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onImport, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF292A30))) {
                    Text("IMPORT JSON", fontSize = 9.sp)
                }
                Button(onClick = onExport, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF292A30))) {
                    Text("EXPORT JSON", fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun StyleSlider(
    label: String,
    value: Float,
    onValue: (Float) -> Unit,
    theme: ThemeEngine,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color(0xFFE8E5E9), fontSize = 9.sp)
            Text("%.2f".format(value), color = theme.accentColor(), fontSize = 9.sp)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValue,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = theme.accentColor(), activeTrackColor = theme.accentColor()),
        )
    }
}

@Composable
private fun ColumnEqualizerSlider(label: String, band: Int, theme: ThemeEngine) {
    var gain by remember { mutableFloatStateOf(0f) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(width = 40.dp, height = 88.dp), contentAlignment = Alignment.Center) {
            Slider(
                value = gain,
                onValueChange = {
                    gain = it
                    RustBridge.nativeSetEqBand(band, it)
                },
                valueRange = -12f..12f,
                modifier = Modifier.width(82.dp).graphicsLayer { rotationZ = -90f },
                colors = SliderDefaults.colors(thumbColor = theme.accentColor(), activeTrackColor = theme.accentColor()),
            )
        }
        Text(label, color = Color(0xFFAAA5AE), fontSize = 8.sp)
    }
}

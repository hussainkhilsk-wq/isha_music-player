package com.rustglass.music.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import org.json.JSONObject

class ThemeEngine(context: Context) {
    private val preferences = context.getSharedPreferences("rustglass-style", Context.MODE_PRIVATE)
    var glassBlend by mutableFloatStateOf(preferences.getFloat("glassBlend", 0.25f))
    var shadowDepth by mutableFloatStateOf(preferences.getFloat("shadowDepth", 0.65f))
    var glowIntensity by mutableFloatStateOf(preferences.getFloat("glowIntensity", 0.65f))
    var accentHue by mutableFloatStateOf(preferences.getFloat("accentHue", 0.12f))
    var cornerRadius by mutableFloatStateOf(preferences.getFloat("cornerRadius", 22f))
    var presetName by mutableStateOf(preferences.getString("presetName", "EMBER GLASS") ?: "EMBER GLASS")

    fun accentColor(): Color = when {
        accentHue < 0.33f -> Color(0xFFE87449)
        accentHue < 0.66f -> Color(0xFFCA5C43)
        else -> Color(0xFFD59A64)
    }

    fun surfaceColor() = Color(0xFF1A1C20).copy(alpha = 0.98f - glassBlend * 0.3f)
    fun borderColor() = accentColor().copy(alpha = 0.12f + glassBlend * 0.5f)

    fun toJson(): String = JSONObject().apply {
        put("presetName", presetName)
        put("glassBlend", glassBlend.toDouble())
        put("shadowDepth", shadowDepth.toDouble())
        put("glowIntensity", glowIntensity.toDouble())
        put("accentHue", accentHue.toDouble())
        put("cornerRadius", cornerRadius.toDouble())
    }.toString(2)

    fun save() {
        preferences.edit().putFloat("glassBlend", glassBlend).putFloat("shadowDepth", shadowDepth)
            .putFloat("glowIntensity", glowIntensity).putFloat("accentHue", accentHue)
            .putFloat("cornerRadius", cornerRadius).putString("presetName", presetName).apply()
    }

    fun loadJson(json: String) {
        val preset = JSONObject(json)
        presetName = preset.optString("presetName", "CUSTOM")
        glassBlend = preset.optDouble("glassBlend", glassBlend.toDouble()).toFloat().coerceIn(0f, 1f)
        shadowDepth = preset.optDouble("shadowDepth", shadowDepth.toDouble()).toFloat().coerceIn(0f, 1f)
        glowIntensity = preset.optDouble("glowIntensity", glowIntensity.toDouble()).toFloat().coerceIn(0f, 1f)
        accentHue = preset.optDouble("accentHue", accentHue.toDouble()).toFloat().coerceIn(0f, 1f)
        cornerRadius = preset.optDouble("cornerRadius", cornerRadius.toDouble()).toFloat().coerceIn(8f, 36f)
        save()
    }
}

package com.rustglass.music

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rustglass.music.theme.ThemeEngine
import com.rustglass.music.ui.MainTabs

class MainActivity : ComponentActivity() {
    private lateinit var theme: ThemeEngine
    private var hasLibraryPermission by mutableStateOf(false)

    private val requestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasLibraryPermission = granted
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme = ThemeEngine(this)
        val permission = audioPermission()
        hasLibraryPermission = checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasLibraryPermission) {
            requestPermission.launch(permission)
        }
        setContent {
            MaterialTheme {
                MainTabs(theme, hasLibraryPermission)
            }
        }
    }

    private fun audioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
}

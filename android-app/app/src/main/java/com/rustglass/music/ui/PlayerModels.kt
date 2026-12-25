package com.rustglass.music.ui

import android.net.Uri

data class AudioTrack(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val folder: String,
    val durationMs: Long,
    val fileName: String = "",
)

data class NowPlayingState(
    val trackId: Long? = null,
    val title: String = "Nothing playing",
    val artist: String = "Choose local audio to begin",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val spectrum: List<Float> = List(16) { 0f },
    val error: String? = null,
)

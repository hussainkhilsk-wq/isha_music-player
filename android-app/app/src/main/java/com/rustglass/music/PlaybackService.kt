package com.rustglass.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.rustglass.music.ui.AudioTrack
import com.rustglass.music.ui.NowPlayingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

class PlaybackService : Service() {
    private lateinit var mediaSession: MediaSession
    private val decoderExecutor = Executors.newSingleThreadExecutor()
    private var currentTrack: AudioTrack? = null
    private var endHandledTrackId: Long? = null
    private var poller: Thread? = null
    private val notificationManager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(null, false))
        if (!RustBridge.nativeInit()) {
            updateState { copy(error = RustBridge.nativeLastError().ifBlank { "Could not start the native audio output." }) }
        }
        mediaSession = MediaSession(this, "RustGlassMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = play()
                override fun onPause() = pause()
                override fun onSkipToNext() = skip(1)
                override fun onSkipToPrevious() = skip(-1)
                override fun onSeekTo(position: Long) = RustBridge.nativeSeekToMs(position.coerceAtLeast(0))
            })
            isActive = true
        }
        startPoller()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LOAD -> intent.data?.let(::loadTrack)
            ACTION_PLAY -> play()
            ACTION_PAUSE -> pause()
            ACTION_NEXT -> skip(1)
            ACTION_PREVIOUS -> skip(-1)
            ACTION_STOP -> {
                RustBridge.nativePause()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun loadTrack(uri: Uri) {
        decoderExecutor.execute {
            val track = runCatching { resolveTrack(uri) }.getOrElse { error ->
                updateState { copy(error = "Unable to open audio: ${error.message}") }
                return@execute
            }
            val descriptor = try {
                contentResolver.openFileDescriptor(uri, "r")
            } catch (error: Exception) {
                updateState { copy(error = "Unable to read audio: ${error.message}") }
                return@execute
            }
            if (descriptor == null) {
                updateState { copy(error = "The selected audio file is no longer available.") }
                return@execute
            }
            val extension = track.fileName.substringAfterLast('.', "")
            val decoded = descriptor.use { RustBridge.nativeLoad(it.fd, extension) }
            if (!decoded) {
                updateState { copy(error = RustBridge.nativeLastError().ifBlank { "This audio file could not be decoded." }) }
                return@execute
            }
            currentTrack = track
            endHandledTrackId = null
            RustBridge.nativePlay()
            updateState {
                NowPlayingState(
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    isPlaying = true,
                    durationMs = RustBridge.nativeDurationMs(),
                )
            }
            startForeground(NOTIFICATION_ID, buildNotification(track, true))
            updateMediaSession(track, true)
        }
    }

    private fun resolveTrack(uri: Uri): AudioTrack {
        var fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Unknown audio"
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) fileName = cursor.getString(index) ?: fileName
            }
        }
        playbackQueue.firstOrNull { it.uri == uri }?.let { return it.copy(fileName = fileName) }
        return AudioTrack(
            id = uri.hashCode().toLong(),
            uri = uri,
            title = fileName.substringBeforeLast('.', fileName),
            artist = "Local audio",
            album = "On device",
            folder = "Selected files",
            durationMs = 0,
            fileName = fileName,
        )
    }

    private fun play() {
        RustBridge.nativePlay()
        val track = currentTrack
        if (track != null) {
            updateState { copy(isPlaying = true, error = null) }
            startForeground(NOTIFICATION_ID, buildNotification(track, true))
            updateMediaSession(track, true)
        }
    }

    private fun pause() {
        RustBridge.nativePause()
        val track = currentTrack
        updateState { copy(isPlaying = false) }
        startForeground(NOTIFICATION_ID, buildNotification(track, false))
        if (track != null) updateMediaSession(track, false)
    }

    private fun skip(direction: Int) {
        val queue = playbackQueue
        if (queue.isEmpty()) return
        val index = queue.indexOfFirst { it.id == currentTrack?.id }.let { if (it < 0) 0 else it }
        val next = (index + direction + queue.size) % queue.size
        loadTrack(queue[next].uri)
    }

    private fun updateMediaSession(track: AudioTrack, playing: Boolean) {
        mediaSession.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, RustBridge.nativeDurationMs())
                .build(),
        )
        mediaSession.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, RustBridge.nativePositionMs(), 1f)
                .build(),
        )
    }

    private fun buildNotification(track: AudioTrack?, playing: Boolean): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (playing) "Pause" else "Play"
        val action = if (playing) ACTION_PAUSE else ACTION_PLAY
        val toggle = serviceIntent(1, action)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track?.title ?: "RustGlass Music")
            .setContentText(track?.artist ?: "Ready for offline playback")
            .setContentIntent(openApp)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, title, toggle)
        if (::mediaSession.isInitialized) {
            builder.setStyle(MediaStyle().setMediaSession(mediaSession.sessionToken).setShowActionsInCompactView(0))
        }
        return builder.build()
    }

    private fun serviceIntent(requestCode: Int, action: String) = PendingIntent.getService(
        this, requestCode, Intent(this, PlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Music playback", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun startPoller() {
        poller?.interrupt()
        poller = Thread {
            while (!Thread.currentThread().isInterrupted) {
                val track = currentTrack
                if (track != null) {
                    val playing = RustBridge.nativeIsPlaying()
                    val position = RustBridge.nativePositionMs()
                    val duration = RustBridge.nativeDurationMs()
                    updateState {
                        copy(
                            isPlaying = playing,
                            positionMs = position,
                            durationMs = duration,
                            spectrum = RustBridge.nativeSpectrum().toList(),
                        )
                    }
                    if (!playing && duration > 0 && position >= duration && endHandledTrackId != track.id) {
                        endHandledTrackId = track.id
                        val queue = playbackQueue
                        val index = queue.indexOfFirst { it.id == track.id }
                        if (queue.size > 1 && index >= 0 && index < queue.lastIndex) loadTrack(queue[index + 1].uri)
                    }
                }
                try {
                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }.apply {
            name = "rustglass-playback-state"
            isDaemon = true
            start()
        }
    }

    private fun updateState(transform: NowPlayingState.() -> NowPlayingState) {
        _nowPlaying.value = _nowPlaying.value.transform()
    }

    override fun onDestroy() {
        poller?.interrupt()
        decoderExecutor.shutdownNow()
        if (::mediaSession.isInitialized) mediaSession.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_LOAD = "com.rustglass.music.LOAD"
        const val ACTION_PLAY = "com.rustglass.music.PLAY"
        const val ACTION_PAUSE = "com.rustglass.music.PAUSE"
        const val ACTION_NEXT = "com.rustglass.music.NEXT"
        const val ACTION_PREVIOUS = "com.rustglass.music.PREVIOUS"
        const val ACTION_STOP = "com.rustglass.music.STOP"
        private const val CHANNEL_ID = "rustglass-playback"
        private const val NOTIFICATION_ID = 101
        private val _nowPlaying = MutableStateFlow(NowPlayingState())
        val nowPlaying = _nowPlaying.asStateFlow()
        @Volatile private var playbackQueue: List<AudioTrack> = emptyList()

        fun setQueue(tracks: List<AudioTrack>) {
            playbackQueue = tracks.toList()
        }

        fun load(context: android.content.Context, uri: Uri) {
            val intent = Intent(context, PlaybackService::class.java).setAction(ACTION_LOAD).setData(uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun control(context: android.content.Context, action: String) {
            val intent = Intent(context, PlaybackService::class.java).setAction(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }
    }
}

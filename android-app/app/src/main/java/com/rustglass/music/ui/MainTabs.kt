package com.rustglass.music.ui

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rustglass.music.PlaybackService
import com.rustglass.music.RustBridge
import com.rustglass.music.theme.ThemeEngine

private val Background = Color(0xFF0D0E11)
private val Muted = Color(0xFF9EA4B0)

@Composable
fun MainTabs(theme: ThemeEngine, canScanLibrary: Boolean) {
    val context = LocalContext.current
    val nowPlaying by PlaybackService.nowPlaying.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(emptyList<AudioTrack>()) }
    var favourites by remember { mutableStateOf(emptySet<Long>()) }
    var loopA by remember { mutableLongStateOf(-1L) }
    var loopB by remember { mutableLongStateOf(-1L) }

    val openAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val selected = uris.map { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            trackFromUri(context, uri)
        }
        tracks = (selected + tracks).distinctBy { it.uri }
        selected.firstOrNull()?.let { PlaybackService.load(context, it.uri) }
        PlaybackService.setQueue(tracks)
    }
    val openTheme = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                theme.loadJson(reader.readText())
            }
        }
    }
    val saveTheme = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                writer.write(theme.toJson())
            }
        }
    }

    LaunchedEffect(canScanLibrary) {
        if (canScanLibrary) {
            tracks = (loadMediaLibrary(context) + tracks).distinctBy { it.uri }
        }
        PlaybackService.setQueue(tracks)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF191B1F), Background)))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        RustGlassTopTabs(selectedTab = selectedTab, accent = theme.accentColor()) { selectedTab = it }
        Spacer(Modifier.height(12.dp))
        when (selectedTab) {
            0 -> NowPlayingCard(
                state = nowPlaying,
                theme = theme,
                onPlayPause = {
                    if (nowPlaying.isPlaying) PlaybackService.control(context, PlaybackService.ACTION_PAUSE)
                    else if (nowPlaying.trackId != null) PlaybackService.control(context, PlaybackService.ACTION_PLAY)
                    else openAudio.launch(arrayOf("audio/*"))
                },
                onNext = { playNext(context, tracks, nowPlaying.trackId, 1) },
                onPrevious = { playNext(context, tracks, nowPlaying.trackId, -1) },
                onSeek = RustBridge::nativeSeekToMs,
                loopA = loopA.takeIf { it >= 0 },
                loopB = loopB.takeIf { it >= 0 },
                onSetLoopA = { loopA = nowPlaying.positionMs; loopB = -1 },
                onSetLoopB = { loopB = nowPlaying.positionMs },
                onClearLoop = { loopA = -1; loopB = -1 },
            )
            1 -> TrackListView(
                tracks = tracks,
                activeTrackId = nowPlaying.trackId,
                favourites = favourites,
                theme = theme,
                onOpenFiles = { openAudio.launch(arrayOf("audio/*")) },
                onTrack = { track -> PlaybackService.load(context, track.uri) },
                onFavourite = { track ->
                    favourites = if (track.id in favourites) favourites - track.id else favourites + track.id
                    context.getSharedPreferences("rustglass-favourites", Context.MODE_PRIVATE)
                        .edit().putStringSet("trackIds", favourites.map { it.toString() }.toSet()).apply()
                },
            )
            2 -> FolderBrowser(
                tracks = tracks,
                theme = theme,
                onTrack = { track -> PlaybackService.load(context, track.uri) },
                onOpenFiles = { openAudio.launch(arrayOf("audio/*")) },
            )
            3 -> StyleStudio(
                theme = theme,
                onImport = { openTheme.launch(arrayOf("application/json", "text/*")) },
                onExport = { saveTheme.launch("rustglass-theme.json") },
            )
        }
    }

    LaunchedEffect(Unit) {
        val saved = context.getSharedPreferences("rustglass-favourites", Context.MODE_PRIVATE)
            .getStringSet("trackIds", emptySet()).orEmpty()
        favourites = saved.mapNotNull(String::toLongOrNull).toSet()
    }

    LaunchedEffect(nowPlaying.positionMs, loopA, loopB) {
        if (loopA >= 0 && loopB > loopA && nowPlaying.positionMs >= loopB) {
            RustBridge.nativeSeekToMs(loopA)
        }
    }
}

@Composable
private fun RustGlassTopTabs(selectedTab: Int, accent: Color, onSelect: (Int) -> Unit) {
    val labels = listOf("NOW PLAYING", "TRACKS", "FOLDERS", "STYLE")
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val selected = selectedTab == index
            Column(
                modifier = Modifier.clickable { onSelect(index) }.padding(horizontal = 7.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, color = if (selected) accent else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                Spacer(Modifier.height(5.dp))
                Box(Modifier.width(24.dp).height(2.dp).background(if (selected) accent else Color.Transparent))
            }
        }
    }
}

@Composable
fun TrackListView(
    tracks: List<AudioTrack>,
    activeTrackId: Long?,
    favourites: Set<Long>,
    theme: ThemeEngine,
    onOpenFiles: () -> Unit,
    onTrack: (AudioTrack) -> Unit,
    onFavourite: (AudioTrack) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${tracks.size} TRACKS", color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
            Text("+ ADD FILES", color = theme.accentColor(), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onOpenFiles))
        }
        if (tracks.isEmpty()) {
            EmptyLibrary(theme = theme, onOpenFiles = onOpenFiles)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                    val active = track.id == activeTrackId
                    Surface(
                        color = if (active) Color(0xFF15161A) else theme.surfaceColor(),
                        shape = RoundedCornerShape(15.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (active) theme.borderColor() else Color.White.copy(alpha = 0.05f)),
                        modifier = Modifier.fillMaxWidth().clickable { onTrack(track) },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                        ) {
                            Box(
                                Modifier.size(39.dp).clip(RoundedCornerShape(10.dp))
                                    .background(Brush.linearGradient(listOf(theme.accentColor(), Color(0xFF35313B)))),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(if (active) "♫" else "%02d".format(index + 1), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = if (active) theme.accentColor() else Color(0xFFF4F2F6), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${track.artist}  ·  ${track.album}", color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(if (track.id in favourites) "♥" else "♡", color = if (track.id in favourites) theme.accentColor() else Muted, fontSize = 19.sp, modifier = Modifier.clickable { onFavourite(track) }.padding(horizontal = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FolderBrowser(
    tracks: List<AudioTrack>,
    theme: ThemeEngine,
    onTrack: (AudioTrack) -> Unit,
    onOpenFiles: () -> Unit,
) {
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    val grouped = remember(tracks) { tracks.groupBy { it.folder } }
    Column(Modifier.fillMaxSize()) {
        Text(
            text = selectedFolder?.let { "‹  $it" } ?: "ON-DEVICE FOLDERS",
            color = theme.accentColor(),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { selectedFolder = null }.padding(7.dp),
        )
        if (grouped.isEmpty()) {
            EmptyLibrary(theme = theme, onOpenFiles = onOpenFiles)
        } else if (selectedFolder == null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                grouped.forEach { (folder, items) ->
                    item(key = folder) {
                        Surface(
                            color = theme.surfaceColor(),
                            shape = RoundedCornerShape(14.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, theme.borderColor()),
                            modifier = Modifier.fillMaxWidth().clickable { selectedFolder = folder },
                        ) {
                            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(folder, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${items.size} TRACKS", color = theme.accentColor(), fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        } else {
            val folderTracks = grouped[selectedFolder].orEmpty()
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                itemsIndexed(folderTracks, key = { _, track -> track.id }) { _, track ->
                    Text(
                        "${track.title}   ·   ${track.artist}",
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(theme.surfaceColor()).clickable { onTrack(track) }.padding(14.dp),
                    )
                }
            }
        }
    }
}

private fun loadMediaLibrary(context: Context): List<AudioTrack> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = mutableListOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) projection += MediaStore.Audio.Media.RELATIVE_PATH
    val result = mutableListOf<AudioTrack>()
    val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
    context.contentResolver.query(collection, projection.toTypedArray(), null, null, sortOrder)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val folderColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) else -1
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                result += AudioTrack(
                    id = id,
                    uri = Uri.withAppendedPath(collection, id.toString()),
                    title = cursor.getString(titleColumn) ?: "Unknown track",
                    artist = cursor.getString(artistColumn)?.takeIf { it != "<unknown>" } ?: "Unknown artist",
                    album = cursor.getString(albumColumn)?.takeIf { it != "<unknown>" } ?: "On device",
                    folder = if (folderColumn >= 0) cursor.getString(folderColumn)?.trimEnd('/')?.substringAfterLast('/') ?: "Music" else "Music",
                    durationMs = cursor.getLong(durationColumn),
                )
            }
    }
    return result
}

private fun trackFromUri(context: Context, uri: Uri): AudioTrack {
    var fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Unknown audio"
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) fileName = cursor.getString(nameIndex) ?: fileName
            }
        }
    }
    val title = fileName.substringBeforeLast('.', fileName).ifBlank { "Unknown audio" }
    return AudioTrack(uri.hashCode().toLong(), uri, title, "Local audio", "Selected file", "Picked files", 0, fileName)
}

private fun playNext(context: Context, tracks: List<AudioTrack>, activeId: Long?, delta: Int) {
    if (tracks.isEmpty()) return
    val current = tracks.indexOfFirst { it.id == activeId }.let { if (it < 0) 0 else it }
    val index = (current + delta + tracks.size) % tracks.size
    PlaybackService.load(context, tracks[index].uri)
}

@Composable
private fun EmptyLibrary(theme: ThemeEngine, onOpenFiles: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(25.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("♫", color = theme.accentColor(), fontSize = 37.sp)
        Spacer(Modifier.height(10.dp))
        Text("Your local library", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(5.dp))
        Text("Choose audio files to start listening.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(16.dp))
        Text("BROWSE AUDIO", color = theme.accentColor(), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onOpenFiles))
    }
}

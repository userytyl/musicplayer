package com.example.musicplayer.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.media3.common.util.UnstableApi
import com.example.musicplayer.MusicPlayerApplication
import com.example.musicplayer.library.FavoritesId
import com.example.musicplayer.importing.ImportBatch
import com.example.musicplayer.importing.LibraryImporter
import com.example.musicplayer.library.MusicFolders
import com.example.musicplayer.library.Playlist
import com.example.musicplayer.library.Track
import com.example.musicplayer.metadata.TrackLyrics
import com.example.musicplayer.metadata.TrackMetadata
import com.example.musicplayer.metadata.rethrowCancellation
import com.example.musicplayer.playback.Playback
import com.example.musicplayer.playback.QueueAddResult
import com.example.musicplayer.playback.QueueSource
import com.example.musicplayer.settings.Appearance
import com.example.musicplayer.settings.PlayerSettings
import com.example.musicplayer.settings.SettingsStore
import com.example.musicplayer.ui.theme.MusicPlayerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
internal fun MusicPlayerScreen() {
    val context = LocalContext.current
    val settingsStore = remember(context) { SettingsStore(context) }
    var settings by remember(settingsStore) { mutableStateOf(settingsStore.load()) }
    val app = context.applicationContext as MusicPlayerApplication
    val metadata = app.metadata
    val dark = when (settings.appearance) {
        Appearance.System -> isSystemInDarkTheme()
        Appearance.Light -> false
        Appearance.Dark -> true
    }
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MusicPlayerTheme(dark) {
        CompositionLocalProvider(LocalTrackMetadata provides metadata) {
            MusicPlayerHome(metadata, settings) {
                settings = it
                settingsStore.save(it)
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun MusicPlayerHome(metadata: TrackMetadata, settings: PlayerSettings, onSettings: (PlayerSettings) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as MusicPlayerApplication
    val queueStore = app.queues
    val history by queueStore.history.collectAsState()
    val library = app.library
    val importer = remember(library, metadata) { LibraryImporter(library, MusicFolders(context.contentResolver), metadata) }
    var tracks by remember(library) { mutableStateOf(library.loadTracks()) }
    val importedTracks = remember(tracks) { tracks.filter { it.playable && !it.isBundledSample } }
    var playlists by remember(library) { mutableStateOf(library.loadPlaylists()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val playback = remember(context) {
        Playback(context, tracks, queueStore) { scope.launch { snackbar.showSnackbar("无法播放这首歌曲") } }
    }
    var tab by rememberSaveable { mutableStateOf("曲库") }
    var openedList by rememberSaveable { mutableStateOf<String?>(null) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var deleteTrack by remember { mutableStateOf<Track?>(null) }
    var deletePlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var chooseListFor by remember { mutableStateOf<Track?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var addSongsToPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var queueSelectionIds by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var lookup by remember { mutableStateOf<Pair<Track, MetadataType>?>(null) }
    var batchStatus by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var storageReady by remember { mutableStateOf(false) }
    var gapRetry by remember { mutableIntStateOf(0) }
    val copying = busy || !storageReady
    val currentList = playlists.firstOrNull { it.id == openedList }
    val tracksById = remember(tracks) { tracks.associateBy(Track::id) }
    val favorites = playlists.firstOrNull { it.id == FavoritesId }?.tracks.orEmpty()
    val active = playback.track
    val activeArtwork = rememberTrackArtwork(active)
    val showPlayer = playerOpen && active != null
    val playbackSource = when {
        currentList != null -> QueueSource(currentList.id, currentList.name)
        query.isNotBlank() -> QueueSource("search:${query.trim()}", "搜索 · ${query.trim()}")
        else -> QueueSource.Library
    }

    fun updatePlaylist(id: String, transform: (List<String>) -> List<String>) {
        playlists = playlists.map { if (it.id == id) it.copy(tracks = transform(it.tracks)) else it }
        library.savePlaylists(playlists)
    }

    fun toggleFavorite(track: Track) = updatePlaylist(FavoritesId) {
        if (track.id in it) it - track.id else it + track.id
    }

    fun importMusic(action: suspend () -> ImportBatch) {
        scope.launch {
            if (copying) return@launch
            busy = true
            val batch = runCatching { action() }.rethrowCancellation().getOrNull()
            tracks = withContext(Dispatchers.IO) { library.loadTracks() }
            busy = false
            snackbar.showSnackbar(
                when {
                    batch == null -> "未能完成导入，请检查文件访问权限或剩余空间"
                    batch.tracks.isNotEmpty() && batch.failed > 0 -> "已复制 ${batch.tracks.size} 首，${batch.failed} 首未能复制"
                    batch.tracks.isNotEmpty() -> "已复制 ${batch.tracks.size} 首歌曲到应用"
                    batch.failed > 0 -> "无法复制所选音频，请检查文件或剩余空间"
                    batch.existing > 0 -> "曲库已是最新，已检查同目录的歌词和封面"
                    else -> "没有找到可导入的音频"
                }
            )
        }
    }
    val importFiles = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) return@rememberLauncherForActivityResult
        val items = data.clipData
        val uris = if (items != null) List(items.itemCount) { items.getItemAt(it).uri } else listOfNotNull(data.data)
        importMusic { importer.files(uris, autoLyrics = settings.autoLyrics, autoArtwork = settings.autoArtwork) }
    }
    val importFolder = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val uri = data?.data
        if (result.resultCode == Activity.RESULT_OK && data != null && uri != null) {
            importMusic { importer.folder(uri, autoLyrics = settings.autoLyrics, autoArtwork = settings.autoArtwork) }
        }
    }

    fun fillMetadata() {
        if (batchStatus != null || importedTracks.isEmpty()) return
        batchStatus = "正在检查已有歌词和封面…"
        scope.launch {
            val result = try {
                runCatching {
                    metadata.fillMissing(importedTracks) { completed, total ->
                        if (total > 0) batchStatus = "已检查待补齐歌曲 $completed / $total 首"
                    }
                }.rethrowCancellation().getOrNull()
            } finally {
                batchStatus = null
            }
            val message = when {
                result == null -> "暂时无法补齐，请稍后重试"
                result.pendingSongs == 0 -> "已导入歌曲的歌词和封面都已齐全"
                else -> buildList {
                    add("新增歌词 ${result.lyricsAdded} 首、封面 ${result.artworkAdded} 张")
                    if (result.notFound > 0) add("${result.notFound} 项未找到匹配")
                    if (result.failures > 0) add("${result.failures} 项暂未完成，可重试")
                }.joinToString("，")
            }
            snackbar.showSnackbar(message)
        }
    }

    if (storageReady) DisposableEffect(playback) {
        playback.refreshTracks(tracks)
        playback.connect()
        onDispose { playback.release() }
    }
    LaunchedEffect(tracks, playback) { playback.refreshTracks(tracks) }
    LaunchedEffect(active) { if (active == null) playerOpen = false }
    LaunchedEffect(library) {
        val missing = runCatching { library.migrateAudio() }.rethrowCancellation().getOrNull()
        val bundledTracksAdded = runCatching { library.addBundledTracks() }.rethrowCancellation().isSuccess
        tracks = withContext(Dispatchers.IO) { library.loadTracks() }
        storageReady = true
        if (missing == null || missing > 0) {
            snackbar.showSnackbar("部分旧歌曲无法复制，请重新选择可用的音频文件")
        }
        if (!bundledTracksAdded) snackbar.showSnackbar("无法加载试听歌曲")
    }
    LaunchedEffect(metadata, storageReady, importedTracks, gapRetry) {
        if (storageReady) metadata.refreshLibraryGaps(importedTracks)
    }
    LaunchedEffect(active, settings.autoLyrics) {
        if (active != null && settings.autoLyrics) runCatching { metadata.autoLyrics(active) }.rethrowCancellation()
    }
    LaunchedEffect(active, settings.autoArtwork) {
        if (active != null && settings.autoArtwork) runCatching { metadata.autoArtwork(active) }.rethrowCancellation()
    }
    LaunchedEffect(playback) {
        while (true) {
            playback.refreshPosition()
            delay(250)
        }
    }
    val targetPlaylist = playlists.firstOrNull { it.id == addSongsToPlaylistId }
    if (targetPlaylist != null) {
        AddPlaylistSongsScreen(
            target = targetPlaylist,
            playlists = playlists,
            tracksById = tracksById,
            history = history,
            onClose = { addSongsToPlaylistId = null },
            onAdd = { track ->
                updatePlaylist(targetPlaylist.id) { ids ->
                    if (track.id in ids) ids else ids + track.id
                }
            }
        )
        return
    }
    queueSelectionIds?.let { ids ->
        QueuePlaylistSelection(
            tracks = ids.mapNotNull(tracksById::get),
            playlists = playlists,
            tracksById = tracksById,
            onDone = { queueSelectionIds = null },
            onAdd = { target, selected ->
                updatePlaylist(target.id) { (it + selected).distinct() }
                scope.launch { snackbar.showSnackbar("已加入「${target.name}」") }
            },
            onCreate = { name, selected ->
                val playlist = Playlist(UUID.randomUUID().toString(), name, selected)
                playlists = playlists + playlist
                library.savePlaylists(playlists)
                scope.launch { snackbar.showSnackbar("已加入「${playlist.name}」") }
            }
        )
        return
    }

    BackHandler(playerOpen || openedList != null || searchOpen) {
        when {
            playerOpen -> playerOpen = false
            openedList != null -> openedList = null
            else -> { searchOpen = false; query = "" }
        }
    }

    val trackLyrics = active?.let { track ->
        key(track.id) {
            val revision by metadata.lyricsRevision.collectAsState()
            val lyrics by produceState<TrackLyrics?>(null, track, revision) {
                value = runCatching { metadata.lyrics(track) }.rethrowCancellation().getOrDefault(TrackLyrics(null, 0))
            }
            lyrics
        }
    }
    val currentLyric by remember(trackLyrics, playback) {
        derivedStateOf {
            val lyrics = trackLyrics?.lyrics ?: return@derivedStateOf null
            lyrics.lines.getOrNull(lyrics.lineAt(playback.position, trackLyrics.delayMs))
                ?.takeIf { it.text.isNotBlank() }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!showPlayer) {
                PlayerBar(
                    tab = tab, track = active, artwork = activeArtwork, playing = playback.playing, ready = playback.ready,
                    currentLyric = if (playback.playing) currentLyric else null,
                    favorite = active?.id in favorites,
                    onOpen = { if (active != null) playerOpen = true },
                    onFavorite = { active?.let(::toggleFavorite) },
                    onToggle = playback::toggle, onQueue = { showQueue = true },
                    onTab = {
                        if (it == "我的" && metadata.libraryGaps.value?.isFailure == true) gapRetry++
                        tab = it
                        openedList = null
                        searchOpen = false
                        query = ""
                    }
                )
            }
        }
    ) { padding ->
        if (showPlayer) {
            NowPlaying(
                active, activeArtwork, playback, active.id in favorites, padding, trackLyrics, currentLyric, app.audioEffects,
                onBack = { playerOpen = false },
                onMore = { menuTrack = active },
                onLyrics = { lookup = active to MetadataType.Lyrics },
                onFavorite = { toggleFavorite(active) },
                onQueue = { showQueue = true }
            )
        } else if (tab == "我的") {
            val importFills by metadata.importFills.collectAsState()
            val missingMetadata by metadata.libraryGaps.collectAsState()
            MyScreen(
                settings, importedTracks.size, playlists.count { it.id != FavoritesId },
                favorites.size, batchStatus, importFills > 0, missingMetadata, Modifier.padding(padding), onSettings,
                onFavorites = { tab = "歌单"; openedList = FavoritesId },
                onImport = { if (!copying) showImport = true },
                onFill = ::fillMetadata
            )
        } else {
            val visibleTracks = when {
                currentList != null -> currentList.tracks.mapNotNull(tracksById::get)
                query.isNotBlank() -> tracks.filter {
                    it.title.contains(query.trim(), true) || it.artist.contains(query.trim(), true)
                }
                else -> tracks
            }
            val playableTracks = visibleTracks.filter(Track::playable)
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 14.dp)
            ) {
                item {
                    when {
                        currentList != null -> {
                            GlyphButton("back", "返回歌单") { openedList = null }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                PlaylistCover(currentList, visibleTracks.firstOrNull(), Modifier.size(92.dp))
                                Text(currentList.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                        tab == "歌单" -> ScreenHeader("我的歌单") {
                            FilledTonalButton(onClick = { showCreate = true }) { Text("＋ 新建歌单") }
                        }
                        else -> ScreenHeader("本地音乐") {
                            GlyphButton("search", if (searchOpen) "关闭搜索" else "搜索歌曲") {
                                searchOpen = !searchOpen
                                query = ""
                            }
                        }
                    }
                }
                if (tab == "歌单" && currentList == null) {
                    items(playlists, key = { it.id }) { list ->
                        val art = list.tracks.firstNotNullOfOrNull(tracksById::get)
                        val requestDelete: (() -> Unit)? = if (list.id == FavoritesId) null else {
                            { deletePlaylistId = list.id }
                        }
                        PlaylistRow(list, art, onDelete = requestDelete) { openedList = list.id }
                    }
                } else {
                    if (tab == "曲库" && searchOpen) {
                        item {
                            OutlinedTextField(
                                value = query, onValueChange = { query = it }, singleLine = true,
                                placeholder = { Text("搜索歌曲或歌手") },
                                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)
                            )
                        }
                    }
                    if (tab == "曲库" && !searchOpen) {
                        item { LibraryImportRow(tracks.size, copying) { showImport = true } }
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (currentList != null) "${visibleTracks.size} 首歌曲" else "全部歌曲 · ${visibleTracks.size}",
                                Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            if (currentList != null) {
                                TextButton(onClick = { addSongsToPlaylistId = currentList.id }) { Text("添加歌曲") }
                            }
                            if (playableTracks.isNotEmpty()) {
                                FilledTonalButton(enabled = playback.ready, onClick = {
                                    playback.play(playableTracks.first(), playableTracks, playbackSource)
                                }) {
                                    Glyph("play", MaterialTheme.colorScheme.primary, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("播放全部")
                                }
                            }
                        }
                    }
                    if (visibleTracks.isEmpty()) {
                        item {
                            Text(
                                if (currentList != null) "这份歌单还没有歌曲" else "未找到匹配的歌曲",
                                Modifier.padding(vertical = 22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(visibleTracks, key = { it.id }) { song ->
                        TrackRow(
                            song, song.id == active?.id && playback.playing,
                            onPlay = { playback.play(song, playableTracks, playbackSource) },
                            onMore = { menuTrack = song }
                        )
                    }
                }
            }
        }
    }

    if (showQueue) {
        PlaybackQueueSheet(
            current = playback.queue, active = active, ready = playback.ready,
            history = history, library = tracks.filter(Track::playable), favorites = favorites, shuffle = playback.shuffle,
            onDismiss = { showQueue = false },
            onPlayCurrent = { playback.play(it, playback.queue, playback.source) },
            onPlay = playback::play,
            onFavorite = ::toggleFavorite,
            onRemove = { playback.remove(it.id) },
            onShuffle = playback::toggleShuffle,
            onClear = playback::clear,
            onAddToPlaylist = {
                queueSelectionIds = ArrayList(playback.queue.map(Track::id).distinct())
            },
            onForget = queueStore::forgetQueue
        )
    }
    if (showImport) {
        ImportDialog(
            onDismiss = { showImport = false },
            onFiles = {
                showImport = false
                importFiles.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            },
            onFolder = {
                showImport = false
                importFolder.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
        )
    }
    lookup?.let { (song, type) ->
        MetadataDialog(song, type, metadata, { lookup = null }) { message ->
            lookup = null
            scope.launch { snackbar.showSnackbar(message) }
        }
    }
    menuTrack?.let { song ->
        AlertDialog(
            onDismissRequest = { menuTrack = null },
            title = { Text(song.title) },
            text = {
                Column {
                    MenuAction(if (song.id in favorites) "取消喜欢" else "加入我喜欢") {
                        updatePlaylist(FavoritesId) { if (song.id in it) it - song.id else it + song.id }
                        menuTrack = null
                    }
                    MenuAction("加入歌单") { menuTrack = null; chooseListFor = song }
                    MenuAction("添加到播放列表") {
                        val message = when (playback.addToQueue(song)) {
                            QueueAddResult.Added -> "已添加到播放列表"
                            QueueAddResult.AlreadyQueued -> "这首歌已在播放列表中"
                            QueueAddResult.Unavailable -> "暂时无法添加到播放列表"
                        }
                        menuTrack = null
                        scope.launch { snackbar.showSnackbar(message) }
                    }
                    MenuAction("查找歌词") { menuTrack = null; lookup = song to MetadataType.Lyrics }
                    MenuAction("更换封面") { menuTrack = null; lookup = song to MetadataType.Artwork }
                    if (currentList != null) {
                        MenuAction("从此歌单移除") {
                            updatePlaylist(currentList.id) { it - song.id }
                            menuTrack = null
                        }
                    }
                    MenuAction("删除歌曲", MaterialTheme.colorScheme.error) {
                        menuTrack = null
                        deleteTrack = song
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menuTrack = null }) { Text("关闭") } }
        )
    }
    deleteTrack?.let { song ->
        AlertDialog(
            onDismissRequest = { if (!busy) deleteTrack = null },
            title = { Text("删除歌曲") },
            text = { Text("即将删除「${song.title}」的本地文件。") },
            dismissButton = { TextButton(enabled = !busy, onClick = { deleteTrack = null }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = !copying, onClick = {
                    scope.launch {
                        busy = true
                        val success = runCatching { library.removeTrack(song.id) }.rethrowCancellation().getOrDefault(false)
                        if (success) {
                            tracks = tracks.filterNot { it.id == song.id }
                            playlists = playlists.map { it.copy(tracks = it.tracks - song.id) }
                            queueStore.forgetTrack(song.id)
                            playback.remove(song.id)
                            runCatching { metadata.remove(song) }.rethrowCancellation()
                            if (playback.track == null) playerOpen = false
                        }
                        busy = false
                        deleteTrack = null
                        snackbar.showSnackbar(if (success) "已删除歌曲" else "删除失败，请重试")
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        )
    }
    if (showCreate) {
        NewPlaylistDialog(onDismiss = { showCreate = false }) { name ->
            val list = Playlist(UUID.randomUUID().toString(), name)
            playlists = playlists + list
            library.savePlaylists(playlists)
            showCreate = false
            openedList = list.id
        }
    }
    playlists.firstOrNull { it.id == deletePlaylistId && it.id != FavoritesId }?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deletePlaylistId = null },
            title = { Text("删除歌单？") },
            text = { Text("确定从「我的歌单」中删除「${playlist.name}」吗？") },
            dismissButton = { TextButton(onClick = { deletePlaylistId = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    val remaining = playlists.filterNot { it.id == playlist.id }
                    library.savePlaylists(remaining)
                    playlists = remaining
                    deletePlaylistId = null
                    scope.launch { snackbar.showSnackbar("已删除「${playlist.name}」") }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        )
    }
    chooseListFor?.let { song ->
        AddToPlaylistSheet(
            songIds = listOf(song.id),
            playlists = playlists,
            tracksById = tracksById,
            onDismiss = { chooseListFor = null }
        ) { playlist ->
            updatePlaylist(playlist.id) { ids -> if (song.id in ids) ids else ids + song.id }
            chooseListFor = null
            scope.launch { snackbar.showSnackbar("已加入「${playlist.name}」") }
        }
    }
}


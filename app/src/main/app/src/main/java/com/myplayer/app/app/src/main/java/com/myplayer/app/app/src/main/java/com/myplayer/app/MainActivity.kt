package com.myplayer.app

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay

private val BgBlack = Color(0xFF0A0A0A)
private val SurfaceDark = Color(0xFF141414)
private val BorderSubtle = Color(0xFF242424)
private val TextPrimary = Color(0xFFF5F5F5)
private val TextMuted = Color(0xFF7A7A7A)
private val AccentOrange = Color(0xFFFF4D00)

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AndroidColor.parseColor("#0A0A0A")
        window.navigationBarColor = AndroidColor.parseColor("#0A0A0A")

        val repository = MusicRepository(applicationContext)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgBlack,
                    surface = SurfaceDark,
                    primary = TextPrimary,
                    onPrimary = BgBlack,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                MonoPlayerApp(
                    repository = repository,
                    controller = mediaController
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener(
            { mediaController = controllerFuture?.get() },
            ContextCompat.getMainExecutor(this)
        )
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
        super.onStop()
    }
}

@Composable
fun MonoPlayerApp(repository: MusicRepository, controller: MediaController?) {
    val context = LocalContext.current
    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    var allTracks by remember { mutableStateOf(emptyList<AudioTrack>()) }
    var favorites by remember { mutableStateOf(repository.getFavorites()) }
    var playlists by remember { mutableStateOf(repository.getPlaylists()) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var activePlaylistName by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchOpen by remember { mutableStateOf(false) }

    var showFullPlayer by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var trackForPlaylist by remember { mutableStateOf<AudioTrack?>(null) }

    var currentTrackId by remember { mutableStateOf<Long?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            allTracks = repository.loadLocalTracks()
        }
    }

    DisposableEffect(controller) {
        if (controller == null) return@DisposableEffect onDispose {}
        val syncState = {
            isPlaying = controller.isPlaying
            currentTrackId = controller.currentMediaItem?.mediaId?.toLongOrNull()
            duration = controller.duration.coerceAtLeast(0L)
            currentPosition = controller.currentPosition.coerceAtLeast(0L)
            shuffleEnabled = controller.shuffleModeEnabled
            repeatMode = controller.repeatMode
        }
        syncState()
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = syncState()
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }

    LaunchedEffect(controller, isPlaying) {
        while (isPlaying && controller != null) {
            currentPosition = controller.currentPosition.coerceAtLeast(0L)
            duration = controller.duration.coerceAtLeast(0L)
            delay(500)
        }
    }

    fun playQueue(queue: List<AudioTrack>, startIndex: Int) {
        val ctrl = controller ?: return
        val items = queue.map { track ->
            MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(track.contentUri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setAlbumTitle(track.album)
                        .setArtworkUri(track.albumArtUri)
                        .build()
                )
                .build()
        }
        ctrl.setMediaItems(items, startIndex, 0L)
        ctrl.prepare()
        ctrl.play()
    }

    val currentTrack = remember(allTracks, currentTrackId) {
        allTracks.find { it.id == currentTrackId }
    }

    val displayedTracks = remember(allTracks, favorites, playlists, selectedTab, activePlaylistName, searchQuery) {
        val base = when {
            selectedTab == 1 -> allTracks.filter { it.id in favorites }
            selectedTab == 2 && activePlaylistName != null -> {
                val ids = playlists[activePlaylistName].orEmpty().toSet()
                allTracks.filter { it.id in ids }
            }
            else -> allTracks
        }
        if (searchQuery.isBlank()) base
        else base.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(BgBlack)) {
        if (!hasPermission) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.Start
            ) {
                Text("MONO", fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = TextPrimary)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Нужен доступ к аудиофайлам в памяти устройства, чтобы собрать медиатеку.",
                    color = TextMuted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(24.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(TextPrimary)
                        .clickable { permissionLauncher.launch(audioPermission) }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Text("РАЗРЕШИТЬ ДОСТУП", color = BgBlack, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (isSearchOpen) {
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontSize = 16.sp),
                            cursorBrush = SolidColor(AccentOrange),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (searchQuery.isEmpty()) Text("Поиск трека или артиста...", color = TextMuted, fontSize = 16.sp)
                                inner()
                            }
                        )
                        IconButton(onClick = { searchQuery = ""; isSearchOpen = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = TextPrimary)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("MONO", fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, color = TextPrimary)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "${allTracks.size} TRK",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = TextMuted,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        Row {
                            if (selectedTab == 2 && activePlaylistName == null) {
                                IconButton(onClick = { showCreatePlaylistDialog = true }) {
                                    Icon(Icons.Default.Add, contentDescription = "Новый плейлист", tint = TextPrimary)
                                }
                            }
                            IconButton(onClick = { isSearchOpen = true }) {
                                Icon(Icons.Default.Search, contentDescription = "Поиск", tint = TextPrimary)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    val tabs = listOf("ВСЕ", "ИЗБРАННОЕ", "ПЛЕЙЛИСТЫ")
                    tabs.forEachIndexed { index, title ->
                        val active = selectedTab == index
                        Column(
                            modifier = Modifier
                                .clickable {
                                    selectedTab = index
                                    activePlaylistName = null
                                }
                                .padding(bottom = 10.dp)
                        ) {
                            Text(
                                text = title,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                letterSpacing = 1.5.sp,
                                color = if (active) TextPrimary else TextMuted
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(2.dp)
                                    .background(if (active) AccentOrange else Color.Transparent)
                            )
                        }
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)

                Box(modifier = Modifier.weight(1f)) {
                    if (selectedTab == 2 && activePlaylistName == null) {
                        if (playlists.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Нет плейлистов. Нажми + сверху.", color = TextMuted, fontSize = 13.sp)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                itemsIndexed(playlists.entries.toList()) { _, (name, ids) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { activePlaylistName = name }
                                            .padding(horizontal = 20.dp, vertical = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        Text(
                                            "${ids.size} TRK",
                                            color = TextMuted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    }
                                    HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                                }
                            }
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (activePlaylistName != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activePlaylistName = null }
                                        .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.ArrowBack, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(activePlaylistName!!.uppercase(), color = TextPrimary, fontSize = 12.sp, letterSpacing = 1.sp)
                                }
                                HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                            }

                            if (displayedTracks.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("Список пуст", color = TextMuted, fontSize = 13.sp)
                                }
                            } else {
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    itemsIndexed(displayedTracks, key = { _, t -> t.id }) { index, track ->
                                        val isActive = track.id == currentTrackId
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { playQueue(displayedTracks, index) }
                                                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isActive) AccentOrange else Color.Transparent)
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = track.title,
                                                    color = if (isActive) AccentOrange else TextPrimary,
                                                    fontSize = 14.sp,
                                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = track.artist,
                                                    color = TextMuted,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = formatTime(track.duration),
                                                color = TextMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            )
                                            IconButton(onClick = { trackForPlaylist = track }) {
                                                Icon(Icons.Default.MoreVert, contentDescription = "Меню", tint = TextMuted, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                                    }
                                }
                            }
                        }
                    }
                }

                currentTrack?.let { track ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceDark)
                            .clickable { showFullPlayer = true }
                    ) {
                        val progress = if (duration > 0) (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
                        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(BorderSubtle)) {
                            Box(modifier = Modifier.fillMaxWidth(progress).height(2.dp).background(AccentOrange))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, color = TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = {
                                if (isPlaying) controller?.pause() else controller?.play()
                            }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = TextPrimary
                                )
                            }
                            IconButton(onClick = { controller?.seekToNextMediaItem() }) {
                                Icon(Icons.Default.SkipNext, contentDescription = null, tint = TextPrimary)
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showFullPlayer && currentTrack != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it }
        ) {
            currentTrack?.let { track ->
                val isFav = track.id in favorites
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgBlack)
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showFullPlayer = false }) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Свернуть", tint = TextPrimary)
                        }
                        Text("NOW PLAYING", fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp, color = TextMuted)
                        IconButton(onClick = { favorites = repository.toggleFavorite(track.id) }) {
                            Icon(
                                imageVector = if (isFav) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Избранное",
                                tint = if (isFav) AccentOrange else TextPrimary
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(4.dp))
                            .background(SurfaceDark)
                            .padding(24.dp),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Column {
                            Text(
                                text = track.album.ifBlank { "LOCAL AUDIO" }.uppercase(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = AccentOrange,
                                letterSpacing = 1.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = track.title,
                                color = TextPrimary,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = track.artist,
                                color = TextMuted,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Column {
                        Slider(
                            value = if (duration > 0) currentPosition.toFloat() else 0f,
                            onValueChange = { controller?.seekTo(it.toLong()) },
                            valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = AccentOrange,
                                activeTrackColor = AccentOrange,
                                inactiveTrackColor = BorderSubtle
                            )
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatTime(currentPosition), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = TextMuted)
                            Text(formatTime(duration), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = TextMuted)
                        }

                        Spacer(Modifier.height(20.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                controller?.shuffleModeEnabled = !shuffleEnabled
                            }) {
                                Icon(
                                    Icons.Default.Shuffle,
                                    contentDescription = "Перемешать",
                                    tint = if (shuffleEnabled) AccentOrange else TextMuted
                                )
                            }
                            IconButton(onClick = { controller?.seekToPreviousMediaItem() }) {
                                Icon(Icons.Default.SkipPrevious, contentDescription = "Назад", tint = TextPrimary, modifier = Modifier.size(32.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(TextPrimary)
                                    .clickable { if (isPlaying) controller?.pause() else controller?.play() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = BgBlack,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            IconButton(onClick = { controller?.seekToNextMediaItem() }) {
                                Icon(Icons.Default.SkipNext, contentDescription = "Вперёд", tint = TextPrimary, modifier = Modifier.size(32.dp))
                            }
                            IconButton(onClick = {
                                val nextMode = when (repeatMode) {
                                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                    else -> Player.REPEAT_MODE_OFF
                                }
                                controller?.repeatMode = nextMode
                            }) {
                                Icon(
                                    imageVector = if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                    contentDescription = "Повтор",
                                    tint = if (repeatMode != Player.REPEAT_MODE_OFF) AccentOrange else TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Новый плейлист", fontSize = 16.sp, color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text("Название", color = TextMuted) }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = newName.trim()
                    if (trimmed.isNotEmpty() && !playlists.containsKey(trimmed)) {
                        val updated = playlists.toMutableMap().apply { put(trimmed, emptyList()) }
                        repository.savePlaylists(updated)
                        playlists = updated
                    }
                    showCreatePlaylistDialog = false
                }) {
                    Text("СОЗДАТЬ", color = AccentOrange)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text("ОТМЕНА", color = TextMuted)
                }
            }
        )
    }

    trackForPlaylist?.let { track ->
        val isFav = track.id in favorites
        AlertDialog(
            onDismissRequest = { trackForPlaylist = null },
            containerColor = SurfaceDark,
            title = { Text(track.title, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextPrimary) },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                favorites = repository.toggleFavorite(track.id)
                                trackForPlaylist = null
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (isFav) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = null,
                            tint = if (isFav) AccentOrange else TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(if (isFav) "Убрать из избранного" else "В избранное", color = TextPrimary, fontSize = 14.sp)
                    }
                    if (playlists.isNotEmpty()) {
                        HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                        Text("Добавить в плейлист:", color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                        playlists.keys.forEach { pName ->
                            Text(
                                text = pName,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val updated = playlists.toMutableMap()
                                        val currentIds = updated[pName].orEmpty().toMutableList()
                                        if (track.id !in currentIds) currentIds.add(track.id)
                                        updated[pName] = currentIds
                                        repository.savePlaylists(updated)
                                        playlists = updated
                                        trackForPlaylist = null
                                    }
                                    .padding(vertical = 10.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { trackForPlaylist = null }) {
                    Text("ЗАКРЫТЬ", color = TextMuted)
                }
            }
        )
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

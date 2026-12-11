package com.ferrous.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

enum class NavTab(val label: String) {
    HOME("Home"),
    SEARCH("Search"),
    DISCOVER("Discover"),
    LIBRARY("Library"),
    SETTINGS("Settings")
}

@Composable
fun FerrousMainShell(vm: FerrousViewModel) {
    var tab by remember { mutableStateOf(NavTab.HOME) }
    var showPlayer by remember { mutableStateOf(false) }

    val currentTrack by vm.currentTrack.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val isBuffering by vm.isBuffering.collectAsState()
    val browseState by vm.browseState.collectAsState()
    val streamInfo by vm.streamInfo.collectAsState()
    val posMs by vm.positionMs.collectAsState()
    val durMs by vm.durationMs.collectAsState()
    val progressFrac = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                if (currentTrack != null) {
                    MiniPlayerBar(
                        track = currentTrack!!,
                        streamInfo = streamInfo,
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        progress = progressFrac,
                        onTogglePlay = { vm.togglePlayPause() },
                        onNext = { vm.playNextTrack() },
                        onClick = { showPlayer = true }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                        .navigationBarsPadding().padding(horizontal = 8.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val items = listOf(
                        NavTab.HOME to Icons.Rounded.Home,
                        NavTab.SEARCH to Icons.Rounded.Search,
                        NavTab.DISCOVER to Icons.Rounded.Explore,
                        NavTab.LIBRARY to Icons.Rounded.LibraryMusic,
                        NavTab.SETTINGS to Icons.Rounded.Settings
                    )
                    items.forEach { (destination, icon) ->
                        val selected = tab == destination
                        Column(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    vm.browseState.value = null
                                    tab = destination
                                }.padding(vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier.width(58.dp).height(30.dp).clip(CircleShape)
                                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f) else Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(icon, contentDescription = destination.label,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else FerrousColors.TextMuted,
                                    modifier = Modifier.size(22.dp))
                            }
                            Text(destination.label, fontSize = 10.sp,
                                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                                color = if (selected) FerrousColors.TextPrimary else FerrousColors.TextMuted)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (browseState != null) {
                BrowseDetailScreen(
                    title = browseState!!.first,
                    coverUrl = browseState!!.second,
                    tracks = browseState!!.third,
                    vm = vm,
                    onBack = { vm.browseState.value = null }
                )
            } else {
                when (tab) {
                    NavTab.HOME -> HomeScreen(vm)
                    NavTab.SEARCH -> SearchScreen(vm)
                    NavTab.DISCOVER -> DiscoverScreen(vm)
                    NavTab.LIBRARY -> LibraryScreen(vm)
                    NavTab.SETTINGS -> SettingsScreen(vm)
                }
            }
        }
    }

    if (showPlayer && currentTrack != null) {
        FullPlayerSheet(vm = vm, onDismiss = { showPlayer = false })
    }
}

@Composable
fun MiniPlayerBar(
    track: Track,
    streamInfo: StreamInfo?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .border(1.dp, FerrousColors.Border, RoundedCornerShape(16.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = track.coverUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(0.8.dp, FerrousColors.Border, RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(track.artist, color = FerrousColors.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (streamInfo != null && streamInfo.codec.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (streamInfo.isOffline) "OFFLINE" else "${streamInfo.codec} ${streamInfo.bitrateKbps}k",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 10.sp
                        )
                    }
                }
            }
            if (isBuffering) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
            } else {
                IconButton(onClick = onTogglePlay) {
                    Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause")
                }
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(FerrousColors.BorderSubtle)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

@Composable
fun HomeScreen(vm: FerrousViewModel) {
    val feed by vm.homeFeed.collectAsState()
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Good night"
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(FerrousColors.AmoledBg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(model = "file:///android_asset/fe_logo.jpg", contentDescription = "Ferrous",
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(greeting, color = FerrousColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                    Text("Your sound, your space.", style = MaterialTheme.typography.headlineMedium)
                }
                IconButton(onClick = { vm.refreshHome() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh home", tint = FerrousColors.TextPrimary)
                }
            }
        }
        val f = feed
        if (f == null) {
            item { Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            } }
            return@LazyColumn
        }
        val quickPicks = (f.recentlyPlayed + f.madeForYou).distinctBy { it.videoId }.take(6)
        if (quickPicks.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeSectionHeading("Jump back in", "Your recent favourites")
                    quickPicks.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { t ->
                                Row(Modifier.weight(1f).height(68.dp).clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF202024)).clickable { vm.playTrack(t) },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = t.coverUrl, contentDescription = t.title,
                                        contentScale = ContentScale.Crop, modifier = Modifier.size(68.dp))
                                    Text(t.title, modifier = Modifier.weight(1f).padding(horizontal = 9.dp),
                                        color = FerrousColors.TextPrimary, style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (f.madeForYou.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    HomeSectionHeading("Made for your moments", "Personalised picks, ready to play")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                        items(f.madeForYou.take(16)) { t ->
                            Column(Modifier.width(156.dp).clickable { vm.playTrack(t) }, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                AsyncImage(model = t.coverUrl, contentDescription = t.title, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)))
                                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, color = FerrousColors.TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (f.charts.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    HomeSectionHeading("Popular right now", "Songs making their way around")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                        items(f.charts.take(20)) { t ->
                            Column(Modifier.width(156.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Box(Modifier.fillMaxWidth()) {
                                    AsyncImage(model = t.coverUrl, contentDescription = t.title, contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable { vm.playTrack(t) })
                                    IconButton(onClick = { vm.downloadOffline(t) },
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).size(34.dp)
                                            .clip(CircleShape).background(Color.Black.copy(alpha = 0.72f))) {
                                        Icon(Icons.Rounded.Download, contentDescription = "Download track",
                                            tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, color = FerrousColors.TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (f.recentlyPlayed.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    HomeSectionHeading("Recently played", "Back to what you love")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                        items(f.recentlyPlayed.take(20)) { t ->
                            Column(Modifier.width(142.dp).clickable { vm.playTrack(t) }, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                AsyncImage(model = t.coverUrl, contentDescription = t.title, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)))
                                Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, color = FerrousColors.TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (f.trendingArtists.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    HomeSectionHeading("Artists to explore", "Find your next favourite")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        items(f.trendingArtists) { artist ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(104.dp).clickable { vm.openBrowse(artist.browseId) },
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AsyncImage(model = artist.coverUrl, contentDescription = artist.title, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(96.dp).clip(CircleShape).border(1.dp, FerrousColors.Border, CircleShape))
                                Text(artist.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = FerrousColors.TextPrimary)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = FerrousColors.TextMuted)
    }
}

@Composable
fun SearchScreen(vm: FerrousViewModel) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    val result by vm.searchResult.collectAsState()

    // Debounced live search
    LaunchedEffect(query, filter) {
        if (query.trim().length >= 2) {
            delay(450)
            vm.search(query, filter)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Search", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Songs, artists, or paste Spotify link...") },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = { vm.search(query, filter) }) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search")
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("all", "songs", "albums", "artists", "playlists")) { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.replaceFirstChar { it.uppercase() }) }
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        val r = result
        if (r != null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r.tracks.isNotEmpty()) {
                    item { Text("Songs", style = MaterialTheme.typography.titleMedium, color = FerrousColors.TextMuted) }
                    items(r.tracks) { TrackRow(it, vm) }
                }
                if (r.albums.isNotEmpty()) {
                    item { Text("Albums", style = MaterialTheme.typography.titleMedium, color = FerrousColors.TextMuted) }
                    items(r.albums) { BrowseRow(it) { vm.openBrowse(it.browseId) } }
                }
                if (r.artists.isNotEmpty()) {
                    item { Text("Artists", style = MaterialTheme.typography.titleMedium, color = FerrousColors.TextMuted) }
                    items(r.artists) { BrowseRow(it) { vm.openBrowse(it.browseId) } }
                }
                if (r.playlists.isNotEmpty()) {
                    item { Text("Playlists", style = MaterialTheme.typography.titleMedium, color = FerrousColors.TextMuted) }
                    items(r.playlists) { BrowseRow(it) { vm.openBrowse(it.browseId) } }
                }
            }
        }
    }
}

@Composable
fun DiscoverScreen(vm: FerrousViewModel) {
    val moods by vm.moods.collectAsState()
    var moodPlaylists by remember { mutableStateOf<List<BrowseCard>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text("Discover Moods & Genres", style = MaterialTheme.typography.headlineMedium) }
        items(moods.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                pair.forEach { m ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(74.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), MaterialTheme.colorScheme.surface)
                                )
                            )
                            .clickable {
                                scope.launch { moodPlaylists = PythonEngine.getMoodPlaylists(m.params) }
                            }
                            .padding(12.dp),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Text(m.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (moodPlaylists.isNotEmpty()) {
            item { Text("Curated Playlists", style = MaterialTheme.typography.headlineMedium) }
            items(moodPlaylists) { p -> BrowseRow(p) { vm.openBrowse(p.browseId) } }
        }
    }
}

@Composable
fun LibraryScreen(vm: FerrousViewModel) {
    val lib by vm.library.collectAsState()
    var section by remember { mutableStateOf(0) }
    var showNewDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.refreshHome() }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Your Library", style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = { showNewDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "New Playlist")
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("Offline", "Liked", "Playlists", "History").withIndex().toList()) { (idx, label) ->
                FilterChip(selected = section == idx, onClick = { section = idx }, label = { Text(label) })
            }
        }
        Spacer(Modifier.height(12.dp))
        val l = lib
        if (l != null) {
            if (section == 2) {
                if (l.playlists.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Tap + to create a playlist", color = FerrousColors.TextMuted)
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(l.playlists) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable { vm.openUserPlaylist(pl) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(pl.name, style = MaterialTheme.typography.titleMedium)
                                    Text("${pl.trackCount} tracks", fontSize = 12.sp, color = FerrousColors.TextMuted)
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = FerrousColors.TextMuted)
                            }
                        }
                    }
                }
            } else {
                val list = when (section) {
                    0 -> l.offline
                    1 -> l.liked
                    else -> l.recent
                }
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No tracks here yet", color = FerrousColors.TextMuted)
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(list) { t ->
                            TrackRow(
                                track = t,
                                vm = vm,
                                trailingExtra = if (section == 0) {
                                    {
                                        IconButton(onClick = { vm.removeOffline(t.videoId) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = FerrousColors.TextMuted)
                                        }
                                    }
                                } else null
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, placeholder = { Text("Playlist name") })
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.createPlaylist(newPlaylistName)
                    newPlaylistName = ""
                    showNewDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun BrowseDetailScreen(title: String, coverUrl: String, tracks: List<Track>, vm: FerrousViewModel, onBack: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Back") }
                Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (coverUrl.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                AsyncImage(
                    model = coverUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(18.dp))
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { vm.playAll(tracks) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Play All")
                }
                OutlinedButton(onClick = { vm.downloadAllOffline(tracks) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Download All")
                }
            }
        }
        items(tracks) { TrackRow(it, vm) }
    }
}

@Composable
fun TrackRow(track: Track, vm: FerrousViewModel, trailingExtra: (@Composable () -> Unit)? = null) {
    val downloading by vm.downloadingIds.collectAsState()
    val current by vm.currentTrack.collectAsState()
    val isCurrent = current?.videoId == track.videoId
    val isDl = track.videoId in downloading
    val durText = if (track.durationSec > 0) " • ${track.durationSec / 60}:%02d".format(track.durationSec % 60) else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.68f)
            )
            .border(
                1.dp,
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else FerrousColors.BorderSubtle,
                RoundedCornerShape(14.dp)
            )
            .clickable { vm.playTrack(track) }
            .padding(vertical = 8.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = track.coverUrl,
            contentDescription = track.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(0.6.dp, FerrousColors.Border, RoundedCornerShape(10.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else FerrousColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${track.artist}$durText",
                color = FerrousColors.TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isDl) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
        } else {
            IconButton(onClick = { vm.downloadOffline(track) }) {
                Icon(
                    if (track.isOffline) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                    contentDescription = "Download Offline",
                    tint = if (track.isOffline) MaterialTheme.colorScheme.primary else FerrousColors.TextMuted
                )
            }
        }
        trailingExtra?.invoke()
    }
}

@Composable
fun BrowseRow(card: BrowseCard, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = card.coverUrl,
            contentDescription = card.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(10.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(card.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(card.subtitle, color = FerrousColors.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

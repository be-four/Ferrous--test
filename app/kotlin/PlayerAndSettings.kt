package com.ferrous.music

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private fun fmtTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}

@Composable
fun FullPlayerSheet(vm: FerrousViewModel, onDismiss: () -> Unit) {
    val track by vm.currentTrack.collectAsState()
    val info by vm.streamInfo.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val pos by vm.positionMs.collectAsState()
    val dur by vm.durationMs.collectAsState()
    val queue by vm.playNextQueue.collectAsState()
    val lyrics by vm.lyricsState.collectAsState()
    val dlIds by vm.downloadingIds.collectAsState()
    val speed by vm.playbackSpeed.collectAsState()
    val repeat by vm.repeatMode.collectAsState()
    val shuffle by vm.shuffleEnabled.collectAsState()
    val sleepMin by vm.sleepMinutesLeft.collectAsState()
    val lib by vm.library.collectAsState()

    var subView by remember { mutableStateOf(0) } // 0=Player, 1=Lyrics, 2=Queue
    var showAddPlaylist by remember { mutableStateOf(false) }
    val lyricsListState = rememberLazyListState()
    val ctx = LocalContext.current

    val t = track ?: return

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), MaterialTheme.colorScheme.background)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close")
                }

                // Live Audio Codec + kbps Meter Badge
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiveAudioMeterBars(isPlaying = isPlaying)
                    Spacer(Modifier.width(8.dp))
                    val meterText = when {
                        info == null -> "RESOLVING..."
                        info!!.isOffline -> "OFFLINE • LOSSLESS CACHE"
                        info!!.codec.isNotBlank() -> "${info!!.codec} • ${info!!.bitrateKbps} kbps"
                        else -> "STREAMING"
                    }
                    Text(meterText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FerrousColors.TextPrimary)
                }

                IconButton(onClick = { vm.downloadOffline(t) }) {
                    if (t.videoId in dlIds) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                    } else {
                        Icon(
                            if (t.isOffline) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                            contentDescription = "Download",
                            tint = if (t.isOffline) MaterialTheme.colorScheme.primary else FerrousColors.TextPrimary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                listOf("Player", "Lyrics", "Up Next (${queue.size})").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = subView == idx,
                        onClick = { subView = idx },
                        label = { Text(label, fontSize = 12.sp) },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            when (subView) {
                0 -> {
                    val artScale by animateFloatAsState(
                        targetValue = if (isPlaying) 1.0f else 0.94f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
                        label = "artScale"
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .graphicsLayer(scaleX = artScale, scaleY = artScale)
                            .clip(RoundedCornerShape(24.dp))
                            .border(1.dp, FerrousColors.Border, RoundedCornerShape(24.dp))
                    ) {
                        AsyncImage(
                            model = t.coverUrl,
                            contentDescription = t.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.weight(1f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.artist, color = FerrousColors.TextMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { showAddPlaylist = true }) {
                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Add to Playlist")
                        }
                        IconButton(onClick = { vm.toggleLike(t) }) {
                            Icon(
                                if (t.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Like",
                                tint = if (t.liked) MaterialTheme.colorScheme.primary else FerrousColors.TextPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    val sliderMax = dur.coerceAtLeast(1L).toFloat()
                    Slider(
                        value = pos.toFloat().coerceIn(0f, sliderMax),
                        onValueChange = { vm.seekTo(it.toLong()) },
                        valueRange = 0f..sliderMax,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = MaterialTheme.colorScheme.primary)
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmtTime(pos), fontSize = 11.sp, color = FerrousColors.TextMuted)
                        Text(fmtTime(dur), fontSize = 11.sp, color = FerrousColors.TextMuted)
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { vm.toggleShuffle() }) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (shuffle) MaterialTheme.colorScheme.primary else FerrousColors.TextMuted
                            )
                        }
                        IconButton(onClick = { vm.playPreviousTrack() }) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(32.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { vm.togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        IconButton(onClick = { vm.playNextTrack() }) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(32.dp))
                        }
                        IconButton(onClick = { vm.cycleRepeat() }) {
                            Icon(
                                if (repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = "Repeat",
                                tint = if (repeat != RepeatMode.OFF) MaterialTheme.colorScheme.primary else FerrousColors.TextMuted
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    // Utility strip: Speed, Sleep Timer, Replay, Share
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { vm.cycleSpeed() }) {
                            Text("${speed}x", fontSize = 12.sp, color = FerrousColors.TextMuted)
                        }
                        TextButton(onClick = { vm.cycleSleepTimer() }) {
                            Text(
                                if (sleepMin > 0) "Sleep ${sleepMin}m" else "Sleep Off",
                                fontSize = 12.sp,
                                color = if (sleepMin > 0) MaterialTheme.colorScheme.primary else FerrousColors.TextMuted
                            )
                        }
                        IconButton(onClick = { vm.replayCurrent() }) {
                            Icon(Icons.Rounded.Replay, contentDescription = "Replay", tint = FerrousColors.TextMuted)
                        }
                        IconButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "Listening to ${t.title} by ${t.artist} on Ferrous: https://music.youtube.com/watch?v=${t.videoId}")
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share Track"))
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share", tint = FerrousColors.TextMuted)
                        }
                    }
                }

                1 -> {
                    val (isSynced, source, lines) = lyrics
                    val activeIndex = remember(pos, lines, isSynced) {
                        if (!isSynced || lines.isEmpty()) -1
                        else lines.indexOfLast { it.startMs <= pos }.coerceAtLeast(0)
                    }
                    LaunchedEffect(activeIndex) {
                        if (isSynced && activeIndex >= 0) {
                            lyricsListState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                        }
                    }

                    if (lines.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No lyrics found for this track", color = FerrousColors.TextMuted)
                        }
                    } else {
                        LazyColumn(
                            state = lyricsListState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                Text(
                                    if (isSynced) "Synced Lyrics • $source (Tap line to seek)" else "Lyrics • $source",
                                    fontSize = 11.sp,
                                    color = FerrousColors.TextMuted
                                )
                            }
                            itemsIndexed(lines) { idx, line ->
                                val active = isSynced && idx == activeIndex
                                Text(
                                    text = line.text.ifBlank { "♪" },
                                    fontSize = if (active) 20.sp else 16.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    color = if (active) Color.White else FerrousColors.TextMuted.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = isSynced) { vm.seekTo(line.startMs) }
                                        .padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                2 -> {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Text("Taste-Ranked Play Next Queue", fontSize = 12.sp, color = FerrousColors.TextMuted)
                        }
                        items(queue) { qTrack ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable { vm.playTrack(qTrack) }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = qTrack.coverUrl,
                                    contentDescription = qTrack.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(qTrack.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                                    Text(qTrack.artist, fontSize = 12.sp, color = FerrousColors.TextMuted, maxLines = 1)
                                }
                                Text("Score ${qTrack.tasteScore}", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddPlaylist) {
        val pls = lib?.playlists ?: emptyList()
        AlertDialog(
            onDismissRequest = { showAddPlaylist = false },
            title = { Text("Add to Playlist") },
            text = {
                if (pls.isEmpty()) {
                    Text("No playlists yet. Create one in Library first.")
                } else {
                    Column {
                        pls.forEach { p ->
                            TextButton(onClick = {
                                vm.addToPlaylist(p.id, t)
                                showAddPlaylist = false
                            }) { Text("${p.name} (${p.trackCount})") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAddPlaylist = false }) { Text("Close") } }
        )
    }
}

@Composable
fun LiveAudioMeterBars(isPlaying: Boolean) {
    val inf = rememberInfiniteTransition(label = "meter")
    val h1 by inf.animateFloat(0.3f, 1f, infiniteRepeatable(tween(420), androidx.compose.animation.core.RepeatMode.Reverse), label = "b1")
    val h2 by inf.animateFloat(0.2f, 0.9f, infiniteRepeatable(tween(310), androidx.compose.animation.core.RepeatMode.Reverse), label = "b2")
    val h3 by inf.animateFloat(0.4f, 1f, infiniteRepeatable(tween(520), androidx.compose.animation.core.RepeatMode.Reverse), label = "b3")

    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.height(12.dp)) {
        listOf(if (isPlaying) h1 else 0.25f, if (isPlaying) h2 else 0.25f, if (isPlaying) h3 else 0.25f).forEach { frac ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(frac)
                    .clip(RoundedCornerShape(99.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

@Composable
fun SettingsScreen(vm: FerrousViewModel) {
    val cfg by vm.settings.collectAsState()
    val profile by vm.tasteProfile.collectAsState()
    val ctx = LocalContext.current
    var subMenu by remember { mutableStateOf<String?>(null) }

    if (subMenu == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }
            val menus = listOf(
                Triple("appearance", "Appearance", "AMOLED Pure-Black, Dynamic Accent & Typography"),
                Triple("personalisation", "Personalisation", "Taste Engine Stats, Country Charts & Cooldown"),
                Triple("playback", "Playback & Audio", "Max Super High Quality, 10-Band EQ & Crossfade"),
                Triple("display", "Display & Screen", "120Hz Refresh Rate & Keep Screen Awake"),
                Triple("about", "About Us", "Developer Sujal Wagholikar • GitHub & Instagram")
            )
            items(menus) { (key, title, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable { subMenu = key }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(desc, fontSize = 12.sp, color = FerrousColors.TextMuted)
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = FerrousColors.TextMuted)
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { subMenu = null }) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Back") }
                Text(subMenu!!.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.headlineMedium)
            }
        }

        when (subMenu) {
            "appearance" -> {
                item {
                    SettingSwitch("AMOLED Pure-Black Theme", "True #000000 background for OLED screens", cfg.amoledBlack) { v ->
                        vm.updateSettings(ctx) { it.copy(amoledBlack = v) }
                    }
                }
                item {
                    SettingSwitch("Dynamic Album Accent", "Adapt player glow & highlights from cover art", cfg.dynamicAlbumAccent) { v ->
                        vm.updateSettings(ctx) { it.copy(dynamicAlbumAccent = v) }
                    }
                }
            }

            "personalisation" -> {
                profile?.let { tp ->
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, FerrousColors.Border, RoundedCornerShape(16.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("NumPy + Pandas Taste Engine", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Plays: ${tp.totalPlays} • Completion: ${tp.completionRate}% • Diversity: ${tp.diversityScore}% • Replays: ${tp.totalReplays}",
                                fontSize = 12.sp,
                                color = FerrousColors.TextMuted
                            )
                            Text(
                                "Likes: ${tp.likedCount} • Offline Cached: ${tp.offlineCount}",
                                fontSize = 12.sp,
                                color = FerrousColors.TextMuted
                            )
                            if (tp.topArtists.isNotEmpty()) {
                                val maxS = tp.topArtists.maxOf { it.second }.coerceAtLeast(1.0)
                                Spacer(Modifier.height(2.dp))
                                tp.topArtists.take(4).forEach { (artistName, scoreVal) ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(artistName, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${scoreVal}", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                        }
                                        LinearProgressIndicator(
                                            progress = { (scoreVal / maxS).toFloat().coerceIn(0.05f, 1f) },
                                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)),
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = FerrousColors.BorderSubtle
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Text("Chart Region: ${cfg.country}", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("IN", "US", "GB", "ZZ").forEach { c ->
                            FilterChip(selected = cfg.country == c, onClick = {
                                vm.updateSettings(ctx) { it.copy(country = c) }
                                vm.refreshHome()
                            }, label = { Text(if (c == "ZZ") "Global" else c) })
                        }
                    }
                }
                item {
                    Text("Anti-Repeat Cooldown: ${cfg.cooldownCount} tracks", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = cfg.cooldownCount.toFloat(),
                        onValueChange = { v -> vm.updateSettings(ctx) { it.copy(cooldownCount = v.toInt()) } },
                        valueRange = 5f..60f
                    )
                }
                item {
                    Button(onClick = { vm.clearHistory() }) { Text("Reset Taste & Listen History") }
                }
            }

            "playback" -> {
                item {
                    SettingSwitch(
                        "Max Super High Quality",
                        "Stream highest available YT Music OPUS/AAC bitrate",
                        cfg.maxHighQuality
                    ) { v -> vm.updateSettings(ctx) { it.copy(maxHighQuality = v) } }
                }
                item {
                    Text("Crossfade: ${cfg.crossfadeSec}s", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = cfg.crossfadeSec.toFloat(),
                        onValueChange = { v -> vm.updateSettings(ctx) { it.copy(crossfadeSec = v.toInt()) } },
                        valueRange = 0f..12f
                    )
                }
                item {
                    Text("10-Band Equalizer (${cfg.eqPreset})", style = MaterialTheme.typography.titleMedium)
                    val presets = mapOf(
                        "Flat" to List(10) { 0 },
                        "Bass Boost" to listOf(7, 6, 4, 2, 0, 0, 0, 1, 1, 1),
                        "Warm Vinyl" to listOf(4, 3, 2, 1, 0, -1, 0, 1, -1, -2),
                        "Vocal" to listOf(-3, -2, 0, 1, 3, 4, 4, 3, 1, 0),
                        "Late Night" to listOf(3, 2, 1, 0, -1, -1, 0, 1, 2, 1)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(presets.keys.toList()) { name ->
                            FilterChip(selected = cfg.eqPreset == name, onClick = {
                                vm.updateSettings(ctx) { it.copy(eqPreset = name, eqBands = presets[name]!!) }
                            }, label = { Text(name) })
                        }
                    }
                    val labels = listOf("32", "64", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
                    cfg.eqBands.forEachIndexed { idx, valDb ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(labels[idx], modifier = Modifier.width(36.dp), fontSize = 11.sp, color = FerrousColors.TextMuted)
                            Slider(
                                value = valDb.toFloat(),
                                onValueChange = { nv ->
                                    val copy = cfg.eqBands.toMutableList()
                                    copy[idx] = nv.toInt()
                                    vm.updateSettings(ctx) { it.copy(eqPreset = "Custom", eqBands = copy) }
                                },
                                valueRange = -12f..12f,
                                modifier = Modifier.weight(1f)
                            )
                            Text("${valDb}dB", modifier = Modifier.width(42.dp), fontSize = 11.sp)
                        }
                    }
                }
                item {
                    Text("Bass Boost: ${cfg.bassBoostStrength / 10}%", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = cfg.bassBoostStrength.toFloat(),
                        onValueChange = { v -> vm.updateSettings(ctx) { it.copy(bassBoostStrength = v.toInt()) } },
                        valueRange = 0f..1000f
                    )
                }
            }

            "display" -> {
                item {
                    Text("Refresh Rate Cap: ${if (cfg.refreshRateTarget == 0) "Auto Max" else "${cfg.refreshRateTarget}Hz"}", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Auto", 60 to "60Hz", 90 to "90Hz", 120 to "120Hz").forEach { (hz, lbl) ->
                            FilterChip(selected = cfg.refreshRateTarget == hz, onClick = {
                                vm.updateSettings(ctx) { it.copy(refreshRateTarget = hz) }
                            }, label = { Text(lbl) })
                        }
                    }
                }
                item {
                    SettingSwitch("Keep Screen Awake", "Prevent screen sleep on Player & Lyrics", cfg.keepScreenAwake) { v ->
                        vm.updateSettings(ctx) { it.copy(keepScreenAwake = v) }
                    }
                }
            }

            "about" -> {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(
                                model = "file:///android_asset/fe_logo.jpg",
                                contentDescription = "Ferrous",
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Ferrous", style = MaterialTheme.typography.headlineMedium)
                                Text("Version 1.0.0 • Taste-First Music", fontSize = 12.sp, color = FerrousColors.TextMuted)
                            }
                        }
                        HorizontalDivider(color = FerrousColors.Border)
                        Text("Developer: Sujal Wagholikar", style = MaterialTheme.typography.titleMedium)
                        Text("Built with Kotlin, Jetpack Compose (120Hz), Media3, and Chaquopy Python (SpotifyScraper + YTMusicAPI + yt-dlp (audio only)).", fontSize = 13.sp, color = FerrousColors.TextMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://instagram.com/sujalwagholikar")))
                            }) { Text("Instagram") }
                            OutlinedButton(onClick = {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/sujalwagholikar")))
                            }) { Text("GitHub") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, fontSize = 12.sp, color = FerrousColors.TextMuted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

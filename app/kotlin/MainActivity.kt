package com.ferrous.music

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

data class AppSettings(
    val amoledBlack: Boolean = false,
    val dynamicAlbumAccent: Boolean = true,
    val maxHighQuality: Boolean = true,
    val country: String = "IN",
    val cooldownCount: Int = 25,
    val crossfadeSec: Int = 3,
    val refreshRateTarget: Int = 120,
    val keepScreenAwake: Boolean = true,
    val eqPreset: String = "Flat",
    val eqBands: List<Int> = List(10) { 0 },
    val bassBoostStrength: Int = 0
)

enum class RepeatMode { OFF, ALL, ONE }

class FerrousViewModel : ViewModel() {
    val homeFeed = MutableStateFlow<HomeFeed?>(null)
    val searchResult = MutableStateFlow<SearchResult?>(null)
    val moods = MutableStateFlow<List<MoodItem>>(emptyList())
    val library = MutableStateFlow<LibraryData?>(null)
    val tasteProfile = MutableStateFlow<TasteProfile?>(null)
    val browseState = MutableStateFlow<Triple<String, String, List<Track>>?>(null)

    val currentTrack = MutableStateFlow<Track?>(null)
    val dynamicAccent = MutableStateFlow(FerrousColors.Accent)
    val streamInfo = MutableStateFlow<StreamInfo?>(null)
    val playNextQueue = MutableStateFlow<List<Track>>(emptyList())
    val lyricsState = MutableStateFlow<Triple<Boolean, String, List<LyricLine>>>(Triple(false, "", emptyList()))

    val isPlaying = MutableStateFlow(false)
    val isBuffering = MutableStateFlow(false)
    val positionMs = MutableStateFlow(0L)
    val durationMs = MutableStateFlow(0L)
    val playbackSpeed = MutableStateFlow(1.0f)
    val repeatMode = MutableStateFlow(RepeatMode.OFF)
    val shuffleEnabled = MutableStateFlow(false)
    val sleepMinutesLeft = MutableStateFlow(0)
    val downloadingIds = MutableStateFlow<Set<String>>(emptySet())
    val settings = MutableStateFlow(AppSettings())
    val splashDone = MutableStateFlow(false)

    private var controller: MediaController? = null
    private var pendingTrack: Track? = null
    private var lastTrackedId: String? = null
    private var maxListenedSec: Int = 0
    private val historyStack = ArrayDeque<Track>()
    private var sleepJob: Job? = null

    fun attachController(mc: MediaController) {
        controller = mc
        mc.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying.value = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering.value = (state == Player.STATE_BUFFERING)
                if (state == Player.STATE_ENDED) {
                    if (repeatMode.value == RepeatMode.ONE) {
                        replayCurrent()
                    } else {
                        playNextTrack()
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                isPlaying.value = false
                isBuffering.value = false
                streamInfo.value = streamInfo.value?.copy(
                    ok = false,
                    error = error.message ?: "Audio playback failed"
                )
            }
        })
        pendingTrack?.let { queued ->
            pendingTrack = null
            playTrack(queued, pushHistory = false)
        }
        viewModelScope.launch {
            while (true) {
                val p = controller?.currentPosition ?: 0L
                val d = controller?.duration?.coerceAtLeast(0L) ?: 0L
                positionMs.value = p
                durationMs.value = d
                val sec = (p / 1000L).toInt()
                if (sec > maxListenedSec) maxListenedSec = sec
                delay(250)
            }
        }
    }

    fun bootstrap(context: Context) {
        loadSettings(context)
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            try {
                withContext(Dispatchers.IO) {
                    PythonEngine.ensureStarted(context.applicationContext)
                }
                homeFeed.value = PythonEngine.getHomeFeed(settings.value.country)
                moods.value = PythonEngine.getDiscoverMoods()
                library.value = PythonEngine.getLibraryData()
                tasteProfile.value = PythonEngine.getTasteProfile()
            } catch (_: Exception) {}
            val elapsed = System.currentTimeMillis() - start
            if (elapsed < 2800) delay(2800 - elapsed)
            splashDone.value = true
        }
    }

    fun playTrack(track: Track, isReplay: Boolean = false, pushHistory: Boolean = true) {
        viewModelScope.launch {
            // A song can be tapped before the asynchronous MediaController connection completes.
            // Keep the latest request and start it as soon as the service controller is attached.
            if (controller == null) {
                pendingTrack = track
                currentTrack.value = track
                isBuffering.value = true
                return@launch
            }

            currentTrack.value?.let { prev ->
                if (lastTrackedId == prev.videoId) {
                    PythonEngine.recordListen(prev, maxListenedSec, isReplay)
                }
                if (pushHistory && prev.videoId != track.videoId) {
                    historyStack.addLast(prev)
                    if (historyStack.size > 30) historyStack.removeFirst()
                }
            }
            lastTrackedId = track.videoId
            maxListenedSec = 0
            currentTrack.value = track
            isBuffering.value = true

            if (settings.value.dynamicAlbumAccent && track.coverUrl.isNotBlank()) {
                launch { extractAccent(track.coverUrl) }
            }

            val info = try {
                PythonEngine.resolveStream(track.videoId, settings.value.maxHighQuality)
            } catch (error: Exception) {
                StreamInfo(ok = false, error = error.message ?: "Unable to resolve audio stream")
            }
            streamInfo.value = info
            val activeController = controller
            if (info.ok && info.url.isNotBlank() && activeController != null) {
                val item = MediaItem.Builder()
                    .setUri(info.url)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .setArtworkUri(android.net.Uri.parse(track.coverUrl))
                            .build()
                    )
                    .build()
                activeController.apply {
                    setMediaItem(item)
                    playbackParameters = PlaybackParameters(playbackSpeed.value)
                    prepare()
                    play()
                }
            } else {
                isBuffering.value = false
                if (info.ok && activeController == null) pendingTrack = track
            }

            launch {
                val q = PythonEngine.getPlayNextQueue(track.videoId, settings.value.cooldownCount)
                playNextQueue.value = if (shuffleEnabled.value) q.shuffled() else q
            }
            launch {
                lyricsState.value = PythonEngine.getSyncedLyrics(track)
            }
            launch {
                tasteProfile.value = PythonEngine.getTasteProfile()
            }
        }
    }

    fun playPreviousTrack() {
        if (historyStack.isNotEmpty()) {
            val prev = historyStack.removeLast()
            playTrack(prev, pushHistory = false)
        } else {
            seekTo(0L)
        }
    }

    fun playAll(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val list = if (shuffleEnabled.value) tracks.shuffled() else tracks
        playTrack(list.first())
        playNextQueue.value = list.drop(1)
    }

    private suspend fun extractAccent(url: String) = withContext(Dispatchers.IO) {
        try {
            val bmp = URL(url).openStream().use { BitmapFactory.decodeStream(it) }
            if (bmp != null) {
                val pal = Palette.from(bmp).generate()
                val rgb = pal.getVibrantColor(pal.getLightVibrantColor(0xFFE06D22.toInt()))
                dynamicAccent.value = Color(rgb)
            }
        } catch (_: Exception) {
            dynamicAccent.value = FerrousColors.Accent
        }
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
    }

    fun cycleSpeed() {
        val next = when (playbackSpeed.value) {
            1.0f -> 1.25f
            1.25f -> 1.5f
            1.5f -> 0.8f
            else -> 1.0f
        }
        playbackSpeed.value = next
        controller?.playbackParameters = PlaybackParameters(next)
    }

    fun cycleRepeat() {
        repeatMode.value = when (repeatMode.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
    }

    fun toggleShuffle() {
        shuffleEnabled.value = !shuffleEnabled.value
        if (shuffleEnabled.value) {
            playNextQueue.value = playNextQueue.value.shuffled()
        }
    }

    fun cycleSleepTimer() {
        sleepJob?.cancel()
        val next = when (sleepMinutesLeft.value) {
            0 -> 15
            in 1..15 -> 30
            in 16..30 -> 60
            else -> 0
        }
        sleepMinutesLeft.value = next
        if (next > 0) {
            sleepJob = viewModelScope.launch {
                while (sleepMinutesLeft.value > 0) {
                    delay(60_000L)
                    sleepMinutesLeft.value = (sleepMinutesLeft.value - 1).coerceAtLeast(0)
                    if (sleepMinutesLeft.value == 0) {
                        controller?.pause()
                    }
                }
            }
        }
    }

    fun playNextTrack() {
        val q = playNextQueue.value
        if (q.isNotEmpty()) {
            val next = q.first()
            playNextQueue.value = q.drop(1)
            playTrack(next)
        } else if (repeatMode.value == RepeatMode.ALL) {
            homeFeed.value?.charts?.firstOrNull()?.let { playTrack(it) }
        }
    }

    fun replayCurrent() {
        currentTrack.value?.let { playTrack(it, isReplay = true, pushHistory = false) }
    }

    fun toggleLike(track: Track) {
        viewModelScope.launch {
            val liked = PythonEngine.toggleLike(track)
            if (currentTrack.value?.videoId == track.videoId) {
                currentTrack.value = currentTrack.value?.copy(liked = liked)
            }
            library.value = PythonEngine.getLibraryData()
            tasteProfile.value = PythonEngine.getTasteProfile()
        }
    }

    fun downloadOffline(track: Track) {
        if (track.videoId in downloadingIds.value) return
        viewModelScope.launch {
            downloadingIds.value = downloadingIds.value + track.videoId
            try {
                PythonEngine.downloadOffline(track)
                library.value = PythonEngine.getLibraryData()
            } finally {
                downloadingIds.value = downloadingIds.value - track.videoId
            }
        }
    }

    fun downloadAllOffline(tracks: List<Track>) {
        viewModelScope.launch {
            tracks.forEach { t ->
                if (!t.isOffline) {
                    downloadingIds.value = downloadingIds.value + t.videoId
                    try {
                        PythonEngine.downloadOffline(t)
                    } finally {
                        downloadingIds.value = downloadingIds.value - t.videoId
                    }
                }
            }
            library.value = PythonEngine.getLibraryData()
        }
    }

    fun removeOffline(videoId: String) {
        viewModelScope.launch {
            PythonEngine.removeOffline(videoId)
            library.value = PythonEngine.getLibraryData()
        }
    }

    fun createPlaylist(name: String, initialTrack: Track? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val pid = PythonEngine.createPlaylist(name)
            if (pid > 0 && initialTrack != null) {
                PythonEngine.addToPlaylist(pid, initialTrack)
            }
            library.value = PythonEngine.getLibraryData()
        }
    }

    fun addToPlaylist(playlistId: Int, track: Track) {
        viewModelScope.launch {
            PythonEngine.addToPlaylist(playlistId, track)
            library.value = PythonEngine.getLibraryData()
        }
    }

    fun openUserPlaylist(playlist: UserPlaylist) {
        viewModelScope.launch {
            val tracks = PythonEngine.getPlaylistTracks(playlist.id)
            browseState.value = Triple(playlist.name, tracks.firstOrNull()?.coverUrl ?: "", tracks)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            PythonEngine.clearTasteHistory()
            refreshHome()
        }
    }

    fun search(query: String, filter: String) {
        viewModelScope.launch {
            searchResult.value = PythonEngine.search(query, filter)
        }
    }

    fun openBrowse(browseId: String) {
        viewModelScope.launch {
            browseState.value = PythonEngine.getBrowseTracks(browseId)
        }
    }

    fun refreshHome() {
        viewModelScope.launch {
            homeFeed.value = PythonEngine.getHomeFeed(settings.value.country)
            library.value = PythonEngine.getLibraryData()
            tasteProfile.value = PythonEngine.getTasteProfile()
        }
    }

    fun updateSettings(context: Context, transform: (AppSettings) -> AppSettings) {
        val updated = transform(settings.value)
        settings.value = updated
        applyEQ(updated)
        context.getSharedPreferences("ferrous_prefs", Context.MODE_PRIVATE).edit().apply {
            putBoolean("amoled", updated.amoledBlack)
            putBoolean("dynAccent", updated.dynamicAlbumAccent)
            putBoolean("hq", updated.maxHighQuality)
            putString("country", updated.country)
            putInt("cooldown", updated.cooldownCount)
            putInt("crossfade", updated.crossfadeSec)
            putInt("hz", updated.refreshRateTarget)
            putBoolean("awake", updated.keepScreenAwake)
            putString("eqPreset", updated.eqPreset)
            putString("eqBands", updated.eqBands.joinToString(","))
            putInt("bass", updated.bassBoostStrength)
            apply()
        }
    }

    private fun loadSettings(context: Context) {
        val p = context.getSharedPreferences("ferrous_prefs", Context.MODE_PRIVATE)
        val bands = p.getString("eqBands", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 10 } ?: List(10) { 0 }
        settings.value = AppSettings(
            amoledBlack = p.getBoolean("amoled", false),
            dynamicAlbumAccent = p.getBoolean("dynAccent", true),
            maxHighQuality = p.getBoolean("hq", true),
            country = p.getString("country", "IN") ?: "IN",
            cooldownCount = p.getInt("cooldown", 25),
            crossfadeSec = p.getInt("crossfade", 3),
            refreshRateTarget = p.getInt("hz", 120),
            keepScreenAwake = p.getBoolean("awake", true),
            eqPreset = p.getString("eqPreset", "Flat") ?: "Flat",
            eqBands = bands,
            bassBoostStrength = p.getInt("bass", 0)
        )
    }

    private fun applyEQ(s: AppSettings) {
        try {
            val eq = MusicService.equalizer ?: return
            val range = eq.bandLevelRange
            val min = range[0].toInt()
            val max = range[1].toInt()
            val numBands = eq.numberOfBands.toInt()
            for (i in 0 until numBands) {
                val uiVal = s.eqBands.getOrElse(i * 10 / numBands.coerceAtLeast(1)) { 0 }
                val level = ((uiVal / 12f) * max).toInt().coerceIn(min, max).toShort()
                eq.setBandLevel(i.toShort(), level)
            }
            MusicService.bassBoost?.setStrength(s.bassBoostStrength.toShort())
        } catch (_: Exception) {}
    }
}

class MainActivity : ComponentActivity() {
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FerrousFonts.loadFromAssets(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val vm: FerrousViewModel = viewModel()
            val cfg by vm.settings.collectAsState()
            val splashDone by vm.splashDone.collectAsState()
            val accent by vm.dynamicAccent.collectAsState()
            val ctx = LocalContext.current

            LaunchedEffect(Unit) {
                vm.bootstrap(ctx)
                val token = SessionToken(ctx, ComponentName(ctx, MusicService::class.java))
                val future = MediaController.Builder(ctx, token).buildAsync()
                future.addListener({
                    try {
                        vm.attachController(future.get())
                    } catch (_: Exception) {}
                }, MoreExecutors.directExecutor())
            }

            LaunchedEffect(cfg.refreshRateTarget, cfg.keepScreenAwake) {
                applyRefreshRate(cfg.refreshRateTarget)
                if (cfg.keepScreenAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            FerrousTheme(
                amoledBlack = cfg.amoledBlack,
                accent = if (cfg.dynamicAlbumAccent) accent else FerrousColors.Accent
            ) {
                Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    FerrousMainShell(vm = vm)

                    // WebView splash renders feanimation.svg CSS @keyframes at 120Hz
                    AnimatedVisibility(visible = !splashDone, exit = fadeOut()) {
                        AndroidView(
                            factory = { context ->
                                WebView(context).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    setBackgroundColor(android.graphics.Color.parseColor("#111215"))
                                    settings.allowFileAccess = true
                                    loadUrl("file:///android_asset/splash.html")
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    private fun applyRefreshRate(targetHz: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
        val modes = display?.supportedModes ?: return
        val best = if (targetHz == 0) {
            modes.maxByOrNull { it.refreshRate }
        } else {
            modes.filter { it.refreshRate <= targetHz + 1f }.maxByOrNull { it.refreshRate } ?: modes.maxByOrNull { it.refreshRate }
        }
        best?.let {
            val params = window.attributes
            params.preferredDisplayModeId = it.modeId
            window.attributes = params
        }
    }
}

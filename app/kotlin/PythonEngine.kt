package com.ferrous.music

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Track(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String = "",
    val durationSec: Int = 0,
    val liked: Boolean = false,
    val tasteScore: Double = 0.0,
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val isOffline: Boolean = false
)

data class BrowseCard(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String
)

data class UserPlaylist(
    val id: Int,
    val name: String,
    val trackCount: Int
)

data class MoodItem(
    val section: String,
    val title: String,
    val params: String
)

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class StreamInfo(
    val ok: Boolean,
    val url: String = "",
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val isOffline: Boolean = false,
    val error: String = ""
)

data class TasteProfile(
    val totalPlays: Int = 0,
    val totalSkips: Int = 0,
    val totalReplays: Int = 0,
    val likedCount: Int = 0,
    val offlineCount: Int = 0,
    val completionRate: Double = 100.0,
    val diversityScore: Double = 0.0,
    val topArtists: List<Pair<String, Double>> = emptyList()
)

data class HomeFeed(
    val recentlyPlayed: List<Track>,
    val madeForYou: List<Track>,
    val charts: List<Track>,
    val trendingArtists: List<BrowseCard>,
    val tasteProfile: TasteProfile? = null
)

data class SearchResult(
    val tracks: List<Track>,
    val albums: List<BrowseCard>,
    val artists: List<BrowseCard>,
    val playlists: List<BrowseCard>
)

data class LibraryData(
    val liked: List<Track>,
    val offline: List<Track>,
    val recent: List<Track>,
    val topArtists: List<Pair<String, Double>>,
    val playlists: List<UserPlaylist>
)

object PythonEngine {
    @Volatile
    private var module: PyObject? = null
    private lateinit var offlineDir: String

    fun ensureStarted(context: Context) {
        if (module != null) return
        synchronized(this) {
            if (module != null) return
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context))
            }
            val py = Python.getInstance()
            val m = py.getModule("music_engine")
            val dbPath = File(context.filesDir, "ferrous_taste.db").absolutePath
            offlineDir = File(context.filesDir, "offline_tracks").absolutePath
            m.callAttr("init_engine", dbPath)
            module = m
        }
    }

    private fun parseTrack(o: JSONObject): Track = Track(
        videoId = o.optString("video_id"),
        title = o.optString("title", "Unknown"),
        artist = o.optString("artist", "Unknown Artist"),
        album = o.optString("album", ""),
        coverUrl = o.optString("cover_url", ""),
        durationSec = o.optInt("duration_sec", 0),
        liked = o.optBoolean("liked", false) || o.optInt("liked", 0) == 1,
        tasteScore = o.optDouble("taste_score", 0.0),
        codec = o.optString("codec", ""),
        bitrateKbps = o.optInt("bitrate_kbps", 0),
        isOffline = o.optBoolean("is_offline", false) || o.has("file_path")
    )

    private fun parseTracks(arr: JSONArray?): List<Track> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { parseTrack(arr.getJSONObject(it)) }
    }

    suspend fun getHomeFeed(country: String): HomeFeed = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_home_feed", country).toString()
        val json = JSONObject(raw)
        val trendArr = json.optJSONArray("trending_artists") ?: JSONArray()
        val trending = (0 until trendArr.length()).map {
            val o = trendArr.getJSONObject(it)
            BrowseCard(o.optString("browse_id"), o.optString("title"), o.optString("subtitle"), o.optString("cover_url"))
        }
        val tpJson = json.optJSONObject("taste_profile")
        val tp = tpJson?.let { parseTasteProfileObj(it) }
        HomeFeed(
            recentlyPlayed = parseTracks(json.optJSONArray("recently_played")),
            madeForYou = parseTracks(json.optJSONArray("made_for_you")),
            charts = parseTracks(json.optJSONArray("charts")),
            trendingArtists = trending,
            tasteProfile = tp
        )
    }

    suspend fun search(query: String, filter: String): SearchResult = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("search_music", query, filter).toString()
        val json = JSONObject(raw)
        val albums = (json.optJSONArray("albums") ?: JSONArray()).let { a ->
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                BrowseCard(o.optString("browse_id"), o.optString("title"), "${o.optString("artist")} • ${o.optString("year")}", o.optString("cover_url"))
            }
        }
        val artists = (json.optJSONArray("artists") ?: JSONArray()).let { a ->
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                BrowseCard(o.optString("browse_id"), o.optString("name"), "Artist", o.optString("cover_url"))
            }
        }
        val playlists = (json.optJSONArray("playlists") ?: JSONArray()).let { a ->
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                BrowseCard(o.optString("browse_id"), o.optString("title"), o.optString("author"), o.optString("cover_url"))
            }
        }
        SearchResult(parseTracks(json.optJSONArray("tracks")), albums, artists, playlists)
    }

    suspend fun getBrowseTracks(browseId: String): Triple<String, String, List<Track>> = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_browse_tracks", browseId).toString()
        val json = JSONObject(raw)
        Triple(json.optString("title"), json.optString("cover_url"), parseTracks(json.optJSONArray("tracks")))
    }

    suspend fun getDiscoverMoods(): List<MoodItem> = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_discover_hub").toString()
        val arr = JSONObject(raw).optJSONArray("moods") ?: JSONArray()
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            MoodItem(o.optString("section"), o.optString("title"), o.optString("params"))
        }
    }

    suspend fun getMoodPlaylists(params: String): List<BrowseCard> = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_mood_playlists", params).toString()
        val arr = JSONObject(raw).optJSONArray("playlists") ?: JSONArray()
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            BrowseCard(o.optString("browse_id"), o.optString("title"), o.optString("author"), o.optString("cover_url"))
        }
    }

    suspend fun resolveStream(videoId: String, maxHighQuality: Boolean): StreamInfo = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("resolve_stream", videoId, maxHighQuality).toString()
        val o = JSONObject(raw)
        StreamInfo(
            ok = o.optBoolean("ok", false),
            url = o.optString("url"),
            codec = o.optString("codec"),
            bitrateKbps = o.optInt("bitrate_kbps", 0),
            isOffline = o.optBoolean("is_offline", false),
            error = o.optString("error")
        )
    }

    suspend fun downloadOffline(track: Track): StreamInfo = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr(
            "download_track_offline",
            track.videoId, track.title, track.artist, track.coverUrl, track.durationSec, offlineDir
        ).toString()
        val o = JSONObject(raw)
        StreamInfo(
            ok = o.optBoolean("ok", false),
            codec = o.optString("codec"),
            bitrateKbps = o.optInt("bitrate_kbps", 0),
            isOffline = o.optBoolean("ok", false),
            error = o.optString("error")
        )
    }

    suspend fun getPlayNextQueue(videoId: String, cooldownCount: Int): List<Track> = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_play_next_queue", videoId, cooldownCount).toString()
        parseTracks(JSONObject(raw).optJSONArray("queue"))
    }

    suspend fun getSyncedLyrics(track: Track): Triple<Boolean, String, List<LyricLine>> = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_synced_lyrics", track.videoId, track.title, track.artist).toString()
        val o = JSONObject(raw)
        val arr = o.optJSONArray("lines") ?: JSONArray()
        val lines = (0 until arr.length()).map {
            val l = arr.getJSONObject(it)
            LyricLine(l.optLong("start_ms"), l.optLong("end_ms"), l.optString("text"))
        }
        Triple(o.optBoolean("synced", false), o.optString("source", ""), lines)
    }

    suspend fun recordListen(track: Track, listenedSec: Int, isReplay: Boolean) = withContext(Dispatchers.IO) {
        module?.callAttr("record_listen", track.videoId, track.title, track.artist, track.coverUrl, track.durationSec, listenedSec, isReplay)
    }

    suspend fun toggleLike(track: Track): Boolean = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("toggle_like", track.videoId, track.title, track.artist, track.coverUrl, track.durationSec).toString()
        JSONObject(raw).optBoolean("liked", false)
    }

    suspend fun getLibraryData(): LibraryData = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_library_data").toString()
        val o = JSONObject(raw)
        val topArr = o.optJSONArray("top_artists") ?: JSONArray()
        val topArtists = (0 until topArr.length()).map {
            val a = topArr.getJSONObject(it)
            a.optString("artist") to a.optDouble("score", 0.0)
        }
        val plArr = o.optJSONArray("playlists") ?: JSONArray()
        val pls = (0 until plArr.length()).map {
            val p = plArr.getJSONObject(it)
            UserPlaylist(p.optInt("id"), p.optString("name"), p.optInt("track_count"))
        }
        LibraryData(
            liked = parseTracks(o.optJSONArray("liked")),
            offline = parseTracks(o.optJSONArray("offline")),
            recent = parseTracks(o.optJSONArray("recent")),
            topArtists = topArtists,
            playlists = pls
        )
    }

    private fun parseTasteProfileObj(o: JSONObject): TasteProfile {
        val topArr = o.optJSONArray("top_artists") ?: JSONArray()
        val top = (0 until topArr.length()).map {
            val a = topArr.getJSONObject(it)
            a.optString("artist") to a.optDouble("score", 0.0)
        }
        return TasteProfile(
            totalPlays = o.optInt("total_plays", 0),
            totalSkips = o.optInt("total_skips", 0),
            totalReplays = o.optInt("total_replays", 0),
            likedCount = o.optInt("liked_count", 0),
            offlineCount = o.optInt("offline_count", 0),
            completionRate = o.optDouble("completion_rate", 100.0),
            diversityScore = o.optDouble("diversity_score", 0.0),
            topArtists = top
        )
    }

    suspend fun getTasteProfile(): TasteProfile = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_taste_profile").toString()
        parseTasteProfileObj(JSONObject(raw))
    }

    suspend fun createPlaylist(name: String): Int = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("create_user_playlist", name).toString()
        JSONObject(raw).optInt("id", 0)
    }

    suspend fun addToPlaylist(playlistId: Int, track: Track) = withContext(Dispatchers.IO) {
        module?.callAttr("add_track_to_playlist", playlistId, track.videoId, track.title, track.artist, track.coverUrl, track.durationSec)
    }

    suspend fun getPlaylistTracks(playlistId: Int): List<Track> = withContext(Dispatchers.IO) {
        val raw = module!!.callAttr("get_user_playlist_tracks", playlistId).toString()
        parseTracks(JSONObject(raw).optJSONArray("tracks"))
    }

    suspend fun removeOffline(videoId: String) = withContext(Dispatchers.IO) {
        module?.callAttr("remove_offline", videoId)
    }

    suspend fun clearTasteHistory() = withContext(Dispatchers.IO) {
        module?.callAttr("clear_taste_history")
    }
}

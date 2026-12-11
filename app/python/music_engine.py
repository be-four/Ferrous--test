import json
import os
import re
import httpx
from ytmusicapi import YTMusic
from yt_dlp import YoutubeDL
from recommender import TasteRecommender

try:
    from spotify_scraper import SpotifyClient
except Exception:
    SpotifyClient = None

_ytm = None
_recommender = None
_spotify = None


def init_engine(db_path: str):
    global _ytm, _recommender, _spotify
    if _recommender is None:
        _recommender = TasteRecommender(db_path)
    if _ytm is None:
        _ytm = YTMusic()
    if _spotify is None and SpotifyClient is not None:
        try:
            _spotify = SpotifyClient()
        except Exception:
            _spotify = None
    return json.dumps({"ok": True})


def _best_thumb(thumbnails) -> str:
    if not thumbnails:
        return ""
    url = thumbnails[-1].get("url", "")
    if "lh3.googleusercontent.com" in url and "=w" in url:
        url = re.sub(r"=w\d+-h\d+.*", "=w720-h720-l90-rj", url)
    return url


def _norm_track(item: dict) -> dict:
    vid = item.get("videoId") or ""
    artists = ", ".join([a.get("name", "") for a in (item.get("artists") or []) if a.get("name")]) or item.get("artist", "")
    album = item.get("album")
    album_name = album.get("name", "") if isinstance(album, dict) else (album or "")
    dur_sec = item.get("duration_seconds") or 0
    if not dur_sec and item.get("duration"):
        parts = str(item["duration"]).split(":")
        try:
            if len(parts) == 2:
                dur_sec = int(parts[0]) * 60 + int(parts[1])
            elif len(parts) == 3:
                dur_sec = int(parts[0]) * 3600 + int(parts[1]) * 60 + int(parts[2])
        except Exception:
            dur_sec = 0
    return {
        "video_id": vid,
        "title": item.get("title", "Unknown"),
        "artist": artists or "Unknown Artist",
        "album": album_name,
        "cover_url": _best_thumb(item.get("thumbnails")),
        "duration_sec": dur_sec,
        "liked": _recommender.is_liked(vid) if _recommender and vid else False,
    }


def get_home_feed(country: str = "IN") -> str:
    recently_played = _recommender.get_recently_played(15) if _recommender else []
    top_artists = _recommender.get_top_artists(6) if _recommender else []
    top_seeds = _recommender.get_top_seeds(3) if _recommender else []

    charts_tracks = []
    trending_artists = []

    try:
        charts = _ytm.get_charts(country=country)
        songs = (charts.get("songs") or {}).get("items") or (charts.get("videos") or {}).get("items") or []
        charts_tracks = [_norm_track(s) for s in songs[:18] if s.get("videoId")]
        artists_chart = (charts.get("artists") or {}).get("items") or []
        for a in artists_chart[:10]:
            trending_artists.append({
                "browse_id": a.get("browseId", ""),
                "title": a.get("title", ""),
                "subtitle": a.get("subscribers", "Trending Artist"),
                "cover_url": _best_thumb(a.get("thumbnails")),
            })
    except Exception:
        pass

    if not charts_tracks:
        try:
            res = _ytm.search("top hits 2026", filter="songs", limit=15)
            charts_tracks = [_norm_track(x) for x in res if x.get("videoId")]
        except Exception:
            pass

    candidate_pool = []
    for seed in top_seeds[:2]:
        try:
            wp = _ytm.get_watch_playlist(videoId=seed["video_id"], limit=15)
            for t in (wp.get("tracks") or []):
                if t.get("videoId"):
                    candidate_pool.append(_norm_track(t))
        except Exception:
            pass
    candidate_pool.extend(charts_tracks)

    made_for_you = _recommender.rank_candidates(candidate_pool, "", cooldown_count=12)[:16] if _recommender else charts_tracks[:16]

    taste_profile = _recommender.get_taste_profile() if _recommender else None
    return json.dumps({
        "recently_played": recently_played,
        "made_for_you": made_for_you,
        "charts": charts_tracks,
        "top_artists": top_artists,
        "trending_artists": trending_artists,
        "taste_profile": taste_profile,
    })


def search_music(query: str, filter_type: str = "all") -> str:
    q = (query or "").strip()
    if not q:
        return json.dumps({"tracks": [], "albums": [], "artists": [], "playlists": []})

    if "open.spotify.com/" in q or q.startswith("spotify:"):
        return json.dumps(_handle_spotify_url(q))

    tracks, albums, artists, playlists = [], [], [], []
    try:
        if filter_type in ("all", "songs"):
            res = _ytm.search(q, filter="songs", limit=20)
            tracks = [_norm_track(x) for x in res if x.get("videoId")]
        if filter_type in ("all", "albums"):
            res = _ytm.search(q, filter="albums", limit=12)
            albums = [{
                "browse_id": x.get("browseId", ""),
                "title": x.get("title", ""),
                "artist": ", ".join([a.get("name", "") for a in (x.get("artists") or [])]),
                "year": x.get("year", ""),
                "cover_url": _best_thumb(x.get("thumbnails")),
            } for x in res]
        if filter_type in ("all", "artists"):
            res = _ytm.search(q, filter="artists", limit=10)
            artists = [{
                "browse_id": x.get("browseId", ""),
                "name": x.get("artist", x.get("title", "")),
                "cover_url": _best_thumb(x.get("thumbnails")),
            } for x in res]
        if filter_type in ("all", "playlists"):
            res = _ytm.search(q, filter="playlists", limit=10)
            playlists = [{
                "browse_id": x.get("browseId", ""),
                "title": x.get("title", ""),
                "author": x.get("author", ""),
                "cover_url": _best_thumb(x.get("thumbnails")),
            } for x in res]
    except Exception:
        pass

    return json.dumps({"tracks": tracks, "albums": albums, "artists": artists, "playlists": playlists})


def _handle_spotify_url(url: str) -> dict:
    tracks = []
    if _spotify is None:
        return {"tracks": tracks, "albums": [], "artists": [], "playlists": []}
    try:
        if "/track/" in url or ":track:" in url:
            t = _spotify.get_track(url)
            d = t.to_dict() if hasattr(t, "to_dict") else dict(t)
            name = d.get("name", "")
            artists = ", ".join([a.get("name", "") for a in (d.get("artists") or [])])
            yt_res = _ytm.search(f"{name} - {artists}", filter="songs", limit=1)
            if yt_res and yt_res[0].get("videoId"):
                nt = _norm_track(yt_res[0])
                images = ((d.get("album") or {}).get("images") or d.get("images") or [])
                if images:
                    nt["cover_url"] = images[0].get("url", nt["cover_url"])
                tracks.append(nt)
        elif "/playlist/" in url or ":playlist:" in url:
            pl = _spotify.get_playlist(url)
            d = pl.to_dict() if hasattr(pl, "to_dict") else dict(pl)
            for item in (d.get("tracks") or [])[:25]:
                tr = item.get("track", item) if isinstance(item, dict) else item
                name = tr.get("name", "")
                artists = ", ".join([a.get("name", "") for a in (tr.get("artists") or [])])
                if not name:
                    continue
                yt_res = _ytm.search(f"{name} - {artists}", filter="songs", limit=1)
                if yt_res and yt_res[0].get("videoId"):
                    tracks.append(_norm_track(yt_res[0]))
        elif "/album/" in url or ":album:" in url:
            alb = _spotify.get_album(url)
            d = alb.to_dict() if hasattr(alb, "to_dict") else dict(alb)
            images = d.get("images") or []
            cover = images[0].get("url", "") if images else ""
            for tr in (d.get("tracks") or [])[:25]:
                name = tr.get("name", "")
                artists = ", ".join([a.get("name", "") for a in (tr.get("artists") or [])])
                yt_res = _ytm.search(f"{name} - {artists}", filter="songs", limit=1)
                if yt_res and yt_res[0].get("videoId"):
                    nt = _norm_track(yt_res[0])
                    if cover:
                        nt["cover_url"] = cover
                    tracks.append(nt)
    except Exception:
        pass
    return {"tracks": tracks, "albums": [], "artists": [], "playlists": []}


def get_browse_tracks(browse_id: str) -> str:
    tracks, title, cover_url = [], "", ""
    try:
        if browse_id.startswith("MPRE") or browse_id.startswith("OLAK"):
            alb = _ytm.get_album(browse_id)
            title = alb.get("title", "")
            cover_url = _best_thumb(alb.get("thumbnails"))
            for t in (alb.get("tracks") or []):
                if t.get("videoId"):
                    nt = _norm_track(t)
                    if cover_url:
                        nt["cover_url"] = cover_url
                    tracks.append(nt)
        elif browse_id.startswith("UC"):
            art = _ytm.get_artist(browse_id)
            title = art.get("name", "")
            cover_url = _best_thumb(art.get("thumbnails"))
            for t in ((art.get("songs") or {}).get("results") or []):
                if t.get("videoId"):
                    tracks.append(_norm_track(t))
        else:
            pl = _ytm.get_playlist(browse_id, limit=50)
            title = pl.get("title", "")
            cover_url = _best_thumb(pl.get("thumbnails"))
            for t in (pl.get("tracks") or []):
                if t.get("videoId"):
                    tracks.append(_norm_track(t))
    except Exception:
        pass
    return json.dumps({"title": title, "cover_url": cover_url, "tracks": tracks})


def get_discover_hub() -> str:
    moods = []
    try:
        cats = _ytm.get_mood_categories()
        for section, items in cats.items():
            for it in items[:6]:
                moods.append({"section": section, "title": it.get("title", ""), "params": it.get("params", "")})
    except Exception:
        pass
    return json.dumps({"moods": moods[:24]})


def get_mood_playlists(params: str) -> str:
    items = []
    try:
        pls = _ytm.get_mood_playlists(params)
        for p in pls[:20]:
            items.append({
                "browse_id": p.get("playlistId", ""),
                "title": p.get("title", ""),
                "author": p.get("description", "Ferrous Mix"),
                "cover_url": _best_thumb(p.get("thumbnails")),
            })
    except Exception:
        pass
    return json.dumps({"playlists": items})


def _yt_dlp_options(max_high_quality: bool, download: bool = False, dest_dir: str = "") -> dict:
    options = {
        "format": "bestaudio/best" if max_high_quality else "worstaudio/worst",
        "quiet": True,
        "no_warnings": True,
        "noplaylist": True,
        "cachedir": False,
        "socket_timeout": 20,
        "retries": 3,
        "fragment_retries": 3,
        "extractor_retries": 2,
        "skip_download": not download,
    }
    if download:
        options["outtmpl"] = os.path.join(dest_dir, "%(id)s.%(ext)s")
        options["continuedl"] = True
        options["overwrites"] = False
    return options


def _audio_format_details(info: dict) -> dict:
    # yt-dlp returns the selected audio format when format=bestaudio/best.
    selected = info
    requested = info.get("requested_formats") or info.get("requested_downloads") or []
    if requested:
        audio_only = [item for item in requested if item.get("acodec") not in (None, "none")]
        if audio_only:
            selected = audio_only[0]
    codec = str(selected.get("acodec") or info.get("acodec") or "").lower()
    codec_label = "OPUS" if "opus" in codec else ("AAC" if "mp4a" in codec or "aac" in codec else (codec.upper() or "UNKNOWN"))
    bitrate = selected.get("abr") or info.get("abr") or selected.get("tbr") or info.get("tbr") or 0
    try:
        bitrate = int(float(bitrate))
    except (TypeError, ValueError):
        bitrate = 0
    return {
        "url": selected.get("url") or info.get("url") or "",
        "codec": codec_label,
        "bitrate_kbps": bitrate,
        "ext": selected.get("ext") or info.get("ext") or "m4a",
    }


def _resolve_stream_obj(video_id: str, max_high_quality: bool):
    url = f"https://www.youtube.com/watch?v={video_id}"
    try:
        with YoutubeDL(_yt_dlp_options(max_high_quality)) as ydl:
            info = ydl.extract_info(url, download=False)
        if not info or info.get("_type") == "playlist":
            return None, "yt-dlp did not return a single audio stream"
        details = _audio_format_details(info)
        if not details["url"]:
            return None, "yt-dlp found no playable audio format"
        return details, None
    except Exception as e:
        return None, str(e)


def resolve_stream(video_id: str, max_high_quality: bool = True) -> str:
    if _recommender:
        offline_path = _recommender.get_offline_path(video_id)
        if offline_path and os.path.exists(offline_path):
            return json.dumps({"ok": True, "url": "file://" + offline_path, "codec": "OFFLINE", "bitrate_kbps": 0, "is_offline": True})

    chosen, err = _resolve_stream_obj(video_id, max_high_quality)
    if chosen:
        return json.dumps({
            "ok": True,
            "url": chosen["url"],
            "codec": chosen["codec"],
            "bitrate_kbps": chosen["bitrate_kbps"],
            "is_offline": False,
        })
    return json.dumps({"ok": False, "error": err or "No audio stream found"})


def download_track_offline(video_id: str, title: str, artist: str, cover_url: str, duration_sec: int, dest_dir: str) -> str:
    try:
        os.makedirs(dest_dir, exist_ok=True)
        url = f"https://www.youtube.com/watch?v={video_id}"
        with YoutubeDL(_yt_dlp_options(True, download=True, dest_dir=dest_dir)) as ydl:
            info = ydl.extract_info(url, download=True)
            details = _audio_format_details(info or {})
            candidates = []
            for item in (info or {}).get("requested_downloads") or []:
                candidates.extend([item.get("filepath"), item.get("_filename")])
            candidates.extend([(info or {}).get("_filename"), ydl.prepare_filename(info or {})])
        out_path = next((p for p in candidates if p and os.path.isfile(p) and os.path.getsize(p) > 0), None)
        if not out_path:
            return json.dumps({"ok": False, "error": "yt-dlp finished without producing an audio file"})
        if _recommender:
            _recommender.save_offline_track(
                video_id, title, artist, cover_url, out_path,
                details["codec"], details["bitrate_kbps"], duration_sec
            )
        return json.dumps({
            "ok": True,
            "file_path": out_path,
            "codec": details["codec"],
            "bitrate_kbps": details["bitrate_kbps"],
        })
    except Exception as e:
        return json.dumps({"ok": False, "error": str(e)})

def get_play_next_queue(current_video_id: str, cooldown_count: int = 25) -> str:
    candidates = []
    try:
        wp = _ytm.get_watch_playlist(videoId=current_video_id, limit=25)
        for t in (wp.get("tracks") or []):
            if t.get("videoId"):
                candidates.append(_norm_track(t))
    except Exception:
        pass
    current_artist = ""
    for t in candidates:
        if t.get("video_id") == current_video_id:
            current_artist = t.get("artist", "")
            break
    if _recommender:
        return json.dumps({"queue": _recommender.rank_candidates(candidates, current_video_id, cooldown_count=cooldown_count, current_artist=current_artist)[:20]})
    return json.dumps({"queue": candidates[:20]})


def get_synced_lyrics(video_id: str, title: str, artist: str) -> str:
    try:
        wp = _ytm.get_watch_playlist(videoId=video_id, limit=1)
        lyrics_id = wp.get("lyrics")
        if lyrics_id:
            try:
                res = _ytm.get_lyrics(lyrics_id, timestamps=True)
                if res and res.get("hasTimestamps") and isinstance(res.get("lyrics"), list):
                    lines = [{"start_ms": int(line.get("start_time", 0)), "end_ms": int(line.get("end_time", 0)), "text": line.get("text", "")} for line in res["lyrics"]]
                    return json.dumps({"synced": True, "lines": lines, "source": res.get("source", "YouTube Music")})
            except Exception:
                pass
    except Exception:
        pass

    try:
        r = httpx.get("https://lrclib.net/api/get", params={"track_name": title, "artist_name": artist.split(",")[0].strip()}, timeout=6.0)
        if r.status_code == 200:
            data = r.json()
            lrc = data.get("syncedLyrics")
            if lrc:
                lines = []
                for raw in lrc.splitlines():
                    m = re.match(r"\[(\d+):(\d+(?:\.\d+)?)\]\s*(.*)", raw)
                    if m:
                        ms = int((int(m.group(1)) * 60 + float(m.group(2))) * 1000)
                        lines.append({"start_ms": ms, "end_ms": ms + 4000, "text": m.group(3)})
                if lines:
                    return json.dumps({"synced": True, "lines": lines, "source": "LRCLib"})
            if data.get("plainLyrics"):
                lines = [{"start_ms": 0, "end_ms": 0, "text": ln} for ln in data["plainLyrics"].splitlines()]
                return json.dumps({"synced": False, "lines": lines, "source": "LRCLib"})
    except Exception:
        pass

    try:
        wp = _ytm.get_watch_playlist(videoId=video_id, limit=1)
        lyrics_id = wp.get("lyrics")
        if lyrics_id:
            res = _ytm.get_lyrics(lyrics_id, timestamps=False)
            if res and isinstance(res.get("lyrics"), str):
                lines = [{"start_ms": 0, "end_ms": 0, "text": ln} for ln in res["lyrics"].splitlines()]
                return json.dumps({"synced": False, "lines": lines, "source": res.get("source", "YouTube Music")})
    except Exception:
        pass

    return json.dumps({"synced": False, "lines": [], "source": ""})


def record_listen(video_id: str, title: str, artist: str, cover_url: str, duration_sec: int, listened_sec: int, is_replay: bool):
    if _recommender:
        _recommender.record_listen(video_id, title, artist, cover_url, duration_sec, listened_sec, is_replay)
    return json.dumps({"ok": True})


def toggle_like(video_id: str, title: str, artist: str, cover_url: str, duration_sec: int) -> str:
    liked = _recommender.toggle_like(video_id, title, artist, cover_url, duration_sec) if _recommender else False
    return json.dumps({"liked": liked})


def get_library_data() -> str:
    return json.dumps({
        "liked": _recommender.get_liked_tracks() if _recommender else [],
        "offline": _recommender.get_offline_tracks() if _recommender else [],
        "recent": _recommender.get_recently_played(30) if _recommender else [],
        "top_artists": _recommender.get_top_artists(10) if _recommender else [],
        "playlists": _recommender.get_playlists() if _recommender else [],
    })


def get_taste_profile() -> str:
    return json.dumps(_recommender.get_taste_profile() if _recommender else {})


def create_user_playlist(name: str) -> str:
    pid = _recommender.create_playlist(name) if _recommender else 0
    return json.dumps({"id": pid})


def add_track_to_playlist(playlist_id: int, video_id: str, title: str, artist: str, cover_url: str, duration_sec: int) -> str:
    if _recommender:
        _recommender.add_to_playlist(playlist_id, video_id, title, artist, cover_url, duration_sec)
    return json.dumps({"ok": True})


def get_user_playlist_tracks(playlist_id: int) -> str:
    tracks = _recommender.get_playlist_tracks(playlist_id) if _recommender else []
    return json.dumps({"tracks": tracks})


def remove_offline(video_id: str) -> str:
    if _recommender:
        path = _recommender.get_offline_path(video_id)
        if path and os.path.exists(path):
            try:
                os.remove(path)
            except Exception:
                pass
        _recommender.remove_offline_track(video_id)
    return json.dumps({"ok": True})


def clear_taste_history() -> str:
    if _recommender:
        _recommender.clear_history()
    return json.dumps({"ok": True})

import sqlite3
import time
from typing import List, Dict, Any
from taste_analytics import build_taste_frames, score_candidates_df, compute_taste_insights


class TasteRecommender:
    def __init__(self, db_path: str):
        self.db_path = db_path
        self._init_db()

    def _conn(self):
        conn = sqlite3.connect(self.db_path, check_same_thread=False)
        conn.row_factory = sqlite3.Row
        return conn

    def _init_db(self):
        with self._conn() as c:
            c.executescript("""
                CREATE TABLE IF NOT EXISTS track_scores (
                    video_id TEXT PRIMARY KEY,
                    title TEXT,
                    artist TEXT,
                    cover_url TEXT,
                    duration_sec INTEGER DEFAULT 0,
                    score REAL DEFAULT 0.0,
                    play_count INTEGER DEFAULT 0,
                    replay_count INTEGER DEFAULT 0,
                    skip_count INTEGER DEFAULT 0,
                    liked INTEGER DEFAULT 0,
                    last_played_at INTEGER DEFAULT 0
                );
                CREATE TABLE IF NOT EXISTS artist_scores (
                    artist TEXT PRIMARY KEY,
                    score REAL DEFAULT 0.0,
                    last_played_at INTEGER DEFAULT 0
                );
                CREATE TABLE IF NOT EXISTS play_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    video_id TEXT,
                    title TEXT,
                    artist TEXT,
                    cover_url TEXT,
                    duration_sec INTEGER,
                    listened_sec INTEGER,
                    played_at INTEGER
                );
                CREATE TABLE IF NOT EXISTS offline_tracks (
                    video_id TEXT PRIMARY KEY,
                    title TEXT,
                    artist TEXT,
                    cover_url TEXT,
                    file_path TEXT,
                    codec TEXT,
                    bitrate_kbps INTEGER,
                    duration_sec INTEGER,
                    saved_at INTEGER
                );
                CREATE TABLE IF NOT EXISTS user_playlists (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT UNIQUE,
                    created_at INTEGER
                );
                CREATE TABLE IF NOT EXISTS playlist_items (
                    playlist_id INTEGER,
                    video_id TEXT,
                    title TEXT,
                    artist TEXT,
                    cover_url TEXT,
                    duration_sec INTEGER,
                    added_at INTEGER,
                    PRIMARY KEY (playlist_id, video_id)
                );
            """)

    def record_listen(self, video_id: str, title: str, artist: str, cover_url: str,
                      duration_sec: int, listened_sec: int, is_replay: bool = False):
        if not video_id:
            return
        now = int(time.time())
        ratio = (listened_sec / max(1, duration_sec)) if duration_sec > 0 else 0.5

        delta = 0.0
        artist_delta = 0.0
        skip_inc = 0
        replay_inc = 1 if is_replay else 0

        if is_replay:
            delta += 3.5
            artist_delta += 1.5
        elif ratio >= 0.85:
            delta += 4.0
            artist_delta += 2.0
        elif ratio >= 0.45:
            delta += 1.2
            artist_delta += 0.5
        elif ratio < 0.25 and listened_sec > 2:
            delta -= 5.0
            artist_delta -= 1.5
            skip_inc = 1

        with self._conn() as c:
            c.execute("""
                INSERT INTO track_scores (video_id, title, artist, cover_url, duration_sec, score, play_count, replay_count, skip_count, last_played_at)
                VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
                ON CONFLICT(video_id) DO UPDATE SET
                    title = excluded.title,
                    artist = excluded.artist,
                    cover_url = COALESCE(NULLIF(excluded.cover_url, ''), track_scores.cover_url),
                    score = track_scores.score + ?,
                    play_count = track_scores.play_count + 1,
                    replay_count = track_scores.replay_count + ?,
                    skip_count = track_scores.skip_count + ?,
                    last_played_at = ?
            """, (video_id, title, artist, cover_url, duration_sec, delta, replay_inc, skip_inc, now,
                   delta, replay_inc, skip_inc, now))

            if artist:
                for a in [x.strip() for x in artist.split(",") if x.strip()]:
                    c.execute("""
                        INSERT INTO artist_scores (artist, score, last_played_at)
                        VALUES (?, ?, ?)
                        ON CONFLICT(artist) DO UPDATE SET
                            score = artist_scores.score + ?,
                            last_played_at = ?
                    """, (a, artist_delta, now, artist_delta, now))

            c.execute("""
                INSERT INTO play_history (video_id, title, artist, cover_url, duration_sec, listened_sec, played_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
            """, (video_id, title, artist, cover_url, duration_sec, listened_sec, now))

    def toggle_like(self, video_id: str, title: str, artist: str, cover_url: str, duration_sec: int) -> bool:
        now = int(time.time())
        with self._conn() as c:
            row = c.execute("SELECT liked FROM track_scores WHERE video_id = ?", (video_id,)).fetchone()
            new_liked = 0 if (row and row["liked"] == 1) else 1
            delta = 6.0 if new_liked == 1 else -6.0
            artist_delta = 3.0 if new_liked == 1 else -3.0

            c.execute("""
                INSERT INTO track_scores (video_id, title, artist, cover_url, duration_sec, score, liked, last_played_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(video_id) DO UPDATE SET
                    liked = ?,
                    score = track_scores.score + ?
            """, (video_id, title, artist, cover_url, duration_sec, delta, new_liked, now, new_liked, delta))

            if artist:
                for a in [x.strip() for x in artist.split(",") if x.strip()]:
                    c.execute("""
                        INSERT INTO artist_scores (artist, score, last_played_at)
                        VALUES (?, ?, ?)
                        ON CONFLICT(artist) DO UPDATE SET
                            score = artist_scores.score + ?
                    """, (a, artist_delta, now, artist_delta))
            return new_liked == 1

    def is_liked(self, video_id: str) -> bool:
        with self._conn() as c:
            row = c.execute("SELECT liked FROM track_scores WHERE video_id = ?", (video_id,)).fetchone()
            return bool(row and row["liked"] == 1)

    def get_liked_tracks(self) -> List[Dict[str, Any]]:
        with self._conn() as c:
            rows = c.execute("SELECT * FROM track_scores WHERE liked = 1 ORDER BY last_played_at DESC").fetchall()
            return [dict(r) for r in rows]

    def get_recently_played(self, limit: int = 20) -> List[Dict[str, Any]]:
        with self._conn() as c:
            rows = c.execute("""
                SELECT video_id, title, artist, cover_url, duration_sec, MAX(played_at) as played_at
                FROM play_history
                GROUP BY video_id
                ORDER BY played_at DESC
                LIMIT ?
            """, (limit,)).fetchall()
            return [dict(r) for r in rows]

    def get_top_artists(self, limit: int = 10) -> List[Dict[str, Any]]:
        with self._conn() as c:
            rows = c.execute("SELECT * FROM artist_scores WHERE score > 0 ORDER BY score DESC LIMIT ?", (limit,)).fetchall()
            return [dict(r) for r in rows]

    def get_top_seeds(self, limit: int = 5) -> List[Dict[str, Any]]:
        with self._conn() as c:
            rows = c.execute("SELECT * FROM track_scores WHERE score > 0 ORDER BY score DESC, replay_count DESC LIMIT ?", (limit,)).fetchall()
            return [dict(r) for r in rows]

    def get_recent_cooldown_ids(self, cooldown_count: int = 25) -> set:
        with self._conn() as c:
            rows = c.execute("SELECT video_id FROM play_history ORDER BY id DESC LIMIT ?", (cooldown_count,)).fetchall()
            return {r["video_id"] for r in rows}

    def rank_candidates(self, candidates: List[Dict[str, Any]], current_video_id: str,
                        cooldown_count: int = 25, current_artist: str = "") -> List[Dict[str, Any]]:
        cooldown = self.get_recent_cooldown_ids(cooldown_count)
        if current_video_id:
            cooldown.add(current_video_id)
        now = int(time.time())
        with self._conn() as c:
            track_df, artist_df, _ = build_taste_frames(c, now)
        return score_candidates_df(
            candidates=candidates,
            track_df=track_df,
            artist_df=artist_df,
            cooldown_ids=cooldown,
            current_artist=current_artist,
            now=now,
        )

    def get_taste_profile(self) -> Dict[str, Any]:
        with self._conn() as c:
            return compute_taste_insights(c)

    def save_offline_track(self, video_id: str, title: str, artist: str, cover_url: str,
                           file_path: str, codec: str, bitrate_kbps: int, duration_sec: int):
        now = int(time.time())
        with self._conn() as c:
            c.execute("""
                INSERT OR REPLACE INTO offline_tracks
                (video_id, title, artist, cover_url, file_path, codec, bitrate_kbps, duration_sec, saved_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, (video_id, title, artist, cover_url, file_path, codec, bitrate_kbps, duration_sec, now))
            c.execute("""
                UPDATE track_scores SET score = score + 3.0 WHERE video_id = ?
            """, (video_id,))

    def get_offline_tracks(self) -> List[Dict[str, Any]]:
        with self._conn() as c:
            rows = c.execute("SELECT * FROM offline_tracks ORDER BY saved_at DESC").fetchall()
            return [dict(r) for r in rows]

    def get_offline_path(self, video_id: str) -> str:
        with self._conn() as c:
            row = c.execute("SELECT file_path FROM offline_tracks WHERE video_id = ?", (video_id,)).fetchone()
            return row["file_path"] if row else ""

    def remove_offline_track(self, video_id: str):
        with self._conn() as c:
            c.execute("DELETE FROM offline_tracks WHERE video_id = ?", (video_id,))

    def create_playlist(self, name: str) -> int:
        now = int(time.time())
        with self._conn() as c:
            c.execute("INSERT OR IGNORE INTO user_playlists (name, created_at) VALUES (?, ?)", (name.strip(), now))
            row = c.execute("SELECT id FROM user_playlists WHERE name = ?", (name.strip(),)).fetchone()
            return row["id"] if row else 0

    def add_to_playlist(self, playlist_id: int, video_id: str, title: str, artist: str, cover_url: str, duration_sec: int):
        now = int(time.time())
        with self._conn() as c:
            c.execute("""
                INSERT OR REPLACE INTO playlist_items (playlist_id, video_id, title, artist, cover_url, duration_sec, added_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
            """, (playlist_id, video_id, title, artist, cover_url, duration_sec, now))

    def get_playlists(self) -> List[Dict[str, Any]]:
        with self._conn() as c:
            rows = c.execute("""
                SELECT p.id, p.name, COUNT(i.video_id) as track_count
                FROM user_playlists p
                LEFT JOIN playlist_items i ON p.id = i.playlist_id
                GROUP BY p.id
                ORDER BY p.created_at DESC
            """).fetchall()
            return [dict(r) for r in rows]

    def get_playlist_tracks(self, playlist_id: int) -> List[Dict[str, Any]]:
        with self._conn() as c:
            rows = c.execute("SELECT * FROM playlist_items WHERE playlist_id = ? ORDER BY added_at DESC", (playlist_id,)).fetchall()
            return [dict(r) for r in rows]

    def clear_history(self):
        with self._conn() as c:
            c.execute("DELETE FROM play_history")
            c.execute("DELETE FROM track_scores WHERE liked = 0")
            c.execute("DELETE FROM artist_scores")

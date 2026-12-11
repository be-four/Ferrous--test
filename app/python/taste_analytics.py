import math
import time
from typing import Dict, List, Any, Set, Tuple
import numpy as np
import pandas as pd


def build_taste_frames(conn, now: int) -> Tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    t_rows = [dict(r) for r in conn.execute("SELECT * FROM track_scores").fetchall()]
    a_rows = [dict(r) for r in conn.execute("SELECT * FROM artist_scores").fetchall()]
    h_rows = [dict(r) for r in conn.execute("SELECT * FROM play_history ORDER BY id DESC LIMIT 400").fetchall()]

    track_df = pd.DataFrame(t_rows) if t_rows else pd.DataFrame(
        columns=["video_id", "title", "artist", "cover_url", "duration_sec", "score",
                 "play_count", "replay_count", "skip_count", "liked", "last_played_at"]
    )
    artist_df = pd.DataFrame(a_rows) if a_rows else pd.DataFrame(
        columns=["artist", "score", "last_played_at"]
    )
    hist_df = pd.DataFrame(h_rows) if h_rows else pd.DataFrame(
        columns=["id", "video_id", "title", "artist", "cover_url", "duration_sec", "listened_sec", "played_at"]
    )

    if not track_df.empty:
        last_ts = track_df["last_played_at"].fillna(now).astype(float)
        days_old = np.maximum(0.0, (float(now) - last_ts) / 86400.0)
        track_df["decayed_score"] = track_df["score"].astype(float) * np.exp(-0.03 * days_old)
        hours_since = np.maximum(0.1, (float(now) - last_ts) / 3600.0)
        track_df["recency_penalty"] = np.where(hours_since < 6.0, (6.0 - hours_since) * 1.4, 0.0)
        plays = np.maximum(1.0, track_df["play_count"].astype(float))
        track_df["skip_ratio"] = track_df["skip_count"].astype(float) / plays

    if not artist_df.empty:
        a_ts = artist_df["last_played_at"].fillna(now).astype(float)
        a_days = np.maximum(0.0, (float(now) - a_ts) / 86400.0)
        artist_df["artist_key"] = artist_df["artist"].astype(str).str.strip().str.lower()
        artist_df["decayed_score"] = artist_df["score"].astype(float) * np.exp(-0.02 * a_days)

    return track_df, artist_df, hist_df


def _extract_tokens(text: str) -> Set[str]:
    return {w for w in str(text).lower().replace("-", " ").split() if len(w) >= 3}


def _compute_taste_centroid(track_df: pd.DataFrame) -> Tuple[float, Dict[str, float]]:
    if track_df.empty:
        return 210.0, {}

    pos = track_df[track_df["decayed_score"] > 0].copy()
    if pos.empty:
        return 210.0, {}

    weights = np.maximum(0.1, pos["decayed_score"].to_numpy(dtype=float))
    durs = pos["duration_sec"].fillna(210).to_numpy(dtype=float)
    valid_mask = durs > 30
    pref_dur = float(np.average(durs[valid_mask], weights=weights[valid_mask])) if np.any(valid_mask) else 210.0

    token_weights: Dict[str, float] = {}
    for title, w in zip(pos["title"].fillna(""), weights):
        for tok in _extract_tokens(title):
            token_weights[tok] = token_weights.get(tok, 0.0) + float(w)
    max_tw = max(token_weights.values(), default=1.0)
    if max_tw > 0:
        token_weights = {k: v / max_tw for k, v in token_weights.items()}
    return pref_dur, token_weights


def score_candidates_df(
    candidates: List[Dict[str, Any]],
    track_df: pd.DataFrame,
    artist_df: pd.DataFrame,
    cooldown_ids: Set[str],
    current_artist: str = "",
    now: int = 0,
    exploration_sigma: float = 0.25,
) -> List[Dict[str, Any]]:
    if not candidates:
        return []
    now = now or int(time.time())

    # Deduplicate and exclude cooldown
    clean: List[Dict[str, Any]] = []
    seen: Set[str] = set()
    for item in candidates:
        vid = item.get("video_id") or item.get("videoId")
        if not vid or vid in seen or vid in cooldown_ids:
            continue
        seen.add(vid)
        c = dict(item)
        c["video_id"] = vid
        clean.append(c)

    if not clean:
        return []

    cand_df = pd.DataFrame(clean)
    cand_df["artist_str"] = cand_df.get("artist", pd.Series("", index=cand_df.index)).fillna("").astype(str)
    cand_df["primary_artist"] = cand_df["artist_str"].apply(lambda s: s.split(",")[0].strip().lower())
    cand_df["duration_num"] = pd.to_numeric(cand_df.get("duration_sec", 210), errors="coerce").fillna(210.0)

    # Track-level decayed score & recency penalty
    t_score_map = {}
    t_recency_map = {}
    t_skip_map = {}
    if not track_df.empty:
        t_score_map = dict(zip(track_df["video_id"], track_df["decayed_score"]))
        t_recency_map = dict(zip(track_df["video_id"], track_df["recency_penalty"]))
        t_skip_map = dict(zip(track_df["video_id"], track_df["skip_ratio"]))

    track_component = cand_df["video_id"].map(t_score_map).fillna(0.0).to_numpy(dtype=float)
    recency_pen = cand_df["video_id"].map(t_recency_map).fillna(0.0).to_numpy(dtype=float)
    skip_ratio = cand_df["video_id"].map(t_skip_map).fillna(0.0).to_numpy(dtype=float)

    # Artist-level decayed affinity (supports multi-artist strings)
    a_map: Dict[str, float] = {}
    if not artist_df.empty:
        a_map = dict(zip(artist_df["artist_key"], artist_df["decayed_score"]))

    def _artist_aff(s: str) -> float:
        parts = [x.strip().lower() for x in s.split(",") if x.strip()]
        if not parts:
            return 0.0
        vals = [a_map.get(p, 0.0) for p in parts]
        return float(np.mean(vals)) * 0.65

    artist_component = cand_df["artist_str"].apply(_artist_aff).to_numpy(dtype=float)

    # NumPy Cosine / Feature Similarity against User Taste Centroid
    pref_dur, token_weights = _compute_taste_centroid(track_df)
    dur_diff = np.abs(cand_df["duration_num"].to_numpy(dtype=float) - pref_dur) / max(60.0, pref_dur)
    dur_sim = np.exp(-1.5 * dur_diff)

    def _token_sim(title: str) -> float:
        toks = _extract_tokens(title)
        if not toks or not token_weights:
            return 0.0
        return float(min(1.0, sum(token_weights.get(t, 0.0) for t in toks)))

    title_sim = cand_df.get("title", pd.Series("", index=cand_df.index)).fillna("").apply(_token_sim).to_numpy(dtype=float)

    # Vector feature matrix: [duration_similarity, normalized_artist_affinity, title_similarity]
    norm_artist = np.tanh(np.maximum(0.0, artist_component) / 6.0)
    feat_matrix = np.column_stack([dur_sim, norm_artist, title_sim])
    taste_vec = np.array([0.35, 0.85, 0.45], dtype=float)
    norms = np.linalg.norm(feat_matrix, axis=1) * np.linalg.norm(taste_vec)
    cosine_sim = np.where(norms > 1e-8, (feat_matrix @ taste_vec) / np.maximum(norms, 1e-8), 0.0)

    # Controlled NumPy Gaussian jitter for session freshness
    rng = np.random.default_rng(now % 100000)
    jitter = rng.normal(0.0, exploration_sigma, size=len(cand_df))

    base_scores = (
        1.0
        + track_component
        + artist_component
        + (cosine_sim * 2.2)
        - recency_pen
        - (skip_ratio * 2.5)
        + jitter
    )
    cand_df["base_score"] = base_scores

    # Greedy MMR-style artist diversity re-ranking
    cur_art = (current_artist or "").split(",")[0].strip().lower()
    remaining = cand_df.sort_values("base_score", ascending=False).to_dict("records")
    artist_freq: Dict[str, int] = {}
    ordered: List[Dict[str, Any]] = []

    while remaining:
        best_idx = 0
        best_val = -1e9
        for idx, row in enumerate(remaining[:40]):
            pa = row["primary_artist"]
            freq = artist_freq.get(pa, 0)
            pen = freq * 3.0
            if not ordered and cur_art and pa == cur_art:
                pen += 1.5
            adj = float(row["base_score"]) - pen
            if adj > best_val:
                best_val = adj
                best_idx = idx
        picked = remaining.pop(best_idx)
        pa = picked["primary_artist"]
        artist_freq[pa] = artist_freq.get(pa, 0) + 1
        picked["taste_score"] = round(best_val, 2)
        picked.pop("artist_str", None)
        picked.pop("primary_artist", None)
        picked.pop("duration_num", None)
        picked.pop("base_score", None)
        ordered.append(picked)

    return ordered


def compute_taste_insights(conn) -> Dict[str, Any]:
    t_rows = [dict(r) for r in conn.execute("SELECT * FROM track_scores").fetchall()]
    a_rows = [dict(r) for r in conn.execute("SELECT artist, ROUND(score, 1) as score FROM artist_scores WHERE score > 0 ORDER BY score DESC LIMIT 6").fetchall()]
    h_rows = [dict(r) for r in conn.execute("SELECT artist FROM play_history ORDER BY id DESC LIMIT 200").fetchall()]
    offline_cnt = conn.execute("SELECT COUNT(*) as c FROM offline_tracks").fetchone()["c"]

    if not t_rows:
        return {
            "total_plays": 0,
            "total_skips": 0,
            "total_replays": 0,
            "liked_count": 0,
            "offline_count": int(offline_cnt),
            "completion_rate": 100.0,
            "diversity_score": 0.0,
            "top_artists": a_rows,
        }

    tdf = pd.DataFrame(t_rows)
    sum_plays = int(tdf["play_count"].fillna(0).sum())
    sum_skips = int(tdf["skip_count"].fillna(0).sum())
    sum_replays = int(tdf["replay_count"].fillna(0).sum())
    liked_cnt = int(tdf["liked"].fillna(0).sum())
    completion_rate = round(max(0.0, 1.0 - (sum_skips / max(1, sum_plays))) * 100.0, 1)

    diversity_score = 0.0
    if h_rows:
        hdf = pd.DataFrame(h_rows)
        primary = hdf["artist"].fillna("").astype(str).apply(lambda s: s.split(",")[0].strip().lower())
        primary = primary[primary != ""]
        if len(primary) > 1:
            counts = primary.value_counts().to_numpy(dtype=float)
            probs = counts / counts.sum()
            if len(probs) > 1:
                entropy = float(-np.sum(probs * np.log2(probs)))
                max_ent = float(np.log2(len(probs)))
                diversity_score = round((entropy / max_ent) * 100.0, 1)
            else:
                diversity_score = 0.0
        elif len(primary) == 1:
            diversity_score = 100.0

    return {
        "total_plays": sum_plays,
        "total_skips": sum_skips,
        "total_replays": sum_replays,
        "liked_count": liked_cnt,
        "offline_count": int(offline_cnt),
        "completion_rate": completion_rate,
        "diversity_score": diversity_score,
        "top_artists": a_rows,
    }

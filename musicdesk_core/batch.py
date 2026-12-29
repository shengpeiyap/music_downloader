"""Playlist parsing and a batch download queue that handles up to a few songs at once.

The queue knows nothing about yt-dlp or FFmpeg: the caller passes in ``process_track``, which
turns one playlist entry into a finished audio file. That keeps this module easy to test.
"""
from __future__ import annotations

import re
import shutil
import tempfile
import threading
import time
import urllib.parse
import uuid
import zipfile
from collections import deque
from pathlib import Path
from typing import Callable

from .matching import duration_is_off

MAX_BATCH_TRACKS = 200
JOB_TTL_SECONDS = 60 * 60
MAX_PARALLEL = 3             # more mostly just gets YouTube to throttle us sooner
MAX_PARALLEL_SPOTDL = 2      # each spotdl process is much heavier than yt-dlp
THROTTLE_STREAK_LIMIT = 2    # throttled results in a row before dropping to one at a time
RETRY_PAUSE_SECONDS = 20
_VIDEO_ID = re.compile(r"[A-Za-z0-9_-]{11}")
_LIST_ID = re.compile(r"[A-Za-z0-9_-]{10,64}")
_YOUTUBE_HOSTS = {"music.youtube.com", "youtube.com", "www.youtube.com"}
_SPOTIFY_HOSTS = {"open.spotify.com", "spotify.com", "www.spotify.com"}
_SPOTIFY_ID = re.compile(r"[A-Za-z0-9]{22}")
_SAFE_NAME = re.compile(r'[\\/:*?"<>|\x00-\x1f]')


class ThrottledError(RuntimeError):
    """The source refused the download for now (HTTP 403/429); a later retry may work."""


def parse_playlist_url(raw: str) -> dict:
    """Accept an https YouTube/YouTube Music playlist link, or a Spotify playlist/album link."""
    try:
        parts = urllib.parse.urlsplit(str(raw).strip())
    except ValueError as exc:
        raise ValueError("请输入有效的播放列表链接。") from exc
    host = (parts.hostname or "").lower()
    if parts.scheme != "https":
        raise ValueError("批量下载目前支持 YouTube / YouTube Music 的播放列表链接，以及 Spotify 播放列表/专辑链接（https）。")
    if host in _SPOTIFY_HOSTS:
        match = re.fullmatch(r"/(playlist|album)/([A-Za-z0-9]{22})/*", parts.path)
        if match:
            kind, spotify_id = match.group(1), match.group(2)
            return {"id": spotify_id, "url": f"https://open.spotify.com/{kind}/{spotify_id}", "kind": f"spotify-{kind}"}
        raise ValueError("请粘贴 Spotify 播放列表或专辑链接（地址里包含 /playlist/ 或 /album/）。")
    if host not in _YOUTUBE_HOSTS:
        raise ValueError("批量下载目前支持 YouTube / YouTube Music 的播放列表链接，以及 Spotify 播放列表/专辑链接（https）。")
    list_id = urllib.parse.parse_qs(parts.query).get("list", [""])[0]
    if parts.path != "/playlist" or not _LIST_ID.fullmatch(list_id):
        raise ValueError("请粘贴播放列表链接（地址里包含 /playlist?list=…）。")
    return {"id": list_id, "url": f"https://www.youtube.com/playlist?list={list_id}", "kind": "youtube"}


def is_playlist_url(raw: str) -> bool:
    try:
        parse_playlist_url(raw)
        return True
    except ValueError:
        return False


def clean_playlist_entry(entry: dict) -> dict | None:
    """Turn a yt-dlp flat-playlist entry into the few fields the UI and queue need."""
    if not isinstance(entry, dict):
        return None
    video_id = str(entry.get("id") or "")
    if not _VIDEO_ID.fullmatch(video_id):
        return None
    title = str(entry.get("track") or entry.get("title") or "").strip()
    if not title or title in {"[Private video]", "[Deleted video]"}:
        return None
    artist = str(entry.get("artist") or "").strip()
    if not artist and isinstance(entry.get("artists"), list) and entry["artists"]:
        artist = str(entry["artists"][0]).strip()
    if not artist:
        artist = str(entry.get("uploader") or entry.get("channel") or "").strip()
    artist = re.sub(r"\s*-\s*Topic$", "", artist)
    if not entry.get("track") and " - " in title:
        head, _, tail = title.partition(" - ")
        # Split when the channel is not part of the title, or is exactly the leading artist name;
        # otherwise the file would be called "Artist - Artist - Title".
        split = not artist or artist.casefold() not in title.casefold() or head.strip().casefold() == artist.casefold()
        if split and head.strip() and tail.strip():
            artist, title = head.strip(), tail.strip()
    try:
        duration = int(float(entry.get("duration") or 0))
    except (TypeError, ValueError):
        duration = 0
    return {
        "id": video_id,
        "title": title[:256],
        "artist": (artist or "未知艺人")[:256],
        "duration": duration,
        "thumbnail": f"https://i.ytimg.com/vi/{video_id}/hqdefault.jpg",
        "source": "youtube",
    }


def clean_spotify_track_entry(entry: dict) -> dict | None:
    """Turn one of spotdl's ``.spotdl``-shaped track records into the queue's flat shape.

    Also accepts this function's own previously-cleaned output (title/artist/duration/thumbnail
    already flat under those same keys), since ``/api/batch`` re-cleans track dicts the browser
    echoes back from an earlier ``/api/playlist`` response, not just spotdl's raw records.
    """
    if not isinstance(entry, dict):
        return None
    track_id = str(entry.get("song_id") or entry.get("id") or "")
    if not _SPOTIFY_ID.fullmatch(track_id):
        return None
    title = str(entry.get("name") or entry.get("title") or "").strip()
    if not title:
        return None
    artist = str(entry.get("artist") or "").strip()
    if not artist and isinstance(entry.get("artists"), list) and entry["artists"]:
        artist = ", ".join(str(item).strip() for item in entry["artists"] if str(item).strip())
    try:
        duration = int(float(entry.get("duration") or 0))
    except (TypeError, ValueError):
        duration = 0
    return {
        "id": track_id,
        "title": title[:256],
        "artist": (artist or "未知艺人")[:256],
        "duration": duration,
        "thumbnail": str(entry.get("cover_url") or entry.get("thumbnail") or ""),
        "source": "spotify",
    }


def unique_name(folder: Path, name: str) -> Path:
    """Return folder/name, or 'name (1)', 'name (2)'… when that file already exists."""
    name = _SAFE_NAME.sub("_", name).strip(" .") or "track"
    candidate = folder / name
    stem, suffix, number = candidate.stem, candidate.suffix, 1
    while candidate.exists():
        candidate = folder / f"{stem} ({number}){suffix}"
        number += 1
    return candidate


_PLACE_LOCK = threading.Lock()


def move_into(folder: Path, source: Path) -> Path:
    """Move source into folder under a free name; safe when songs with the same name finish together."""
    with _PLACE_LOCK:
        target = unique_name(folder, source.name)
        shutil.move(str(source), str(target))
    return target


class BatchJob:
    def __init__(self, tracks: list[dict], options: dict, dest_dir: Path | None = None,
                 on_saved: Callable[[Path], None] | None = None):
        self.id = uuid.uuid4().hex
        self.tracks = tracks
        self.options = options
        self.workdir = Path(tempfile.mkdtemp(prefix="musicdesk-batch-"))
        self.files_dir = self.workdir / "files"
        self.files_dir.mkdir()
        # With dest_dir each song goes straight to its final place and stays there; no ZIP is made.
        self.dest_dir = dest_dir
        self.on_saved = on_saved
        self.state = "queued"          # queued | running | done | cancelled | error
        self.index = 0                 # tracks finished, successfully or not
        self.active: dict[object, str] = {}
        self.limit = max(1, min(int(options.get("parallel", 1)), MAX_PARALLEL))
        self.throttle_streak = 0
        self.slowed = False
        self.retrying = False
        self.failed: list[dict] = []
        self.doubtful: list[dict] = []  # downloaded, but the length suggests another version
        self.succeeded = 0
        self.zip_path: Path | None = None
        self.finished: float | None = None
        self.cancel_event = threading.Event()
        self.lock = threading.Lock()

    def snapshot(self) -> dict:
        with self.lock:
            return {
                "id": self.id, "state": self.state, "total": len(self.tracks), "done": self.index,
                "succeeded": self.succeeded, "active": list(self.active.values()), "failed": list(self.failed),
                "doubtful": list(self.doubtful),
                "slowed": self.slowed, "retrying": self.retrying, "ready": self.zip_path is not None,
                "saved": self.dest_dir is not None,
            }

    def _process(self, track: dict, process_track) -> bool:
        """Run one track. Returns False when it was throttled and should be retried at the end."""
        key = object()
        with self.lock:
            self.active[key] = f"{track['artist']} - {track['title']}"
        error, throttled = "", False
        try:
            saved = process_track(track, self.options, self.dest_dir or self.files_dir)
            if self.on_saved:
                try:
                    self.on_saved(saved)
                except Exception as exc:  # the song is safe on disk either way
                    print(f"[MusicDesk] 歌曲已保存，但没有加入曲库：{exc}")
        except Exception as exc:  # one bad track must not stop the rest
            error = " ".join(str(exc).split())[:300] or "下载失败"
            throttled = isinstance(exc, ThrottledError)
        with self.lock:
            del self.active[key]
            self.throttle_streak = self.throttle_streak + 1 if throttled else 0
            if self.throttle_streak >= THROTTLE_STREAK_LIMIT and self.limit > 1:
                self.limit = 1
                self.slowed = True
            if throttled and not self.retrying:
                return False
            if error:
                self.failed.append({"title": track["title"], "artist": track["artist"], "error": error})
            else:
                self.succeeded += 1
                if duration_is_off(track.get("duration"), track.get("actual_duration")):
                    self.doubtful.append({"title": track["title"], "artist": track["artist"],
                                          "expected": track["duration"], "actual": track["actual_duration"]})
            self.index += 1
        return True

    def _worker(self, number: int, queue: deque, retry: list[dict], process_track) -> None:
        while not self.cancel_event.is_set():
            with self.lock:
                if number >= self.limit or not queue:
                    return
                track = queue.popleft()
            if not self._process(track, process_track):
                with self.lock:
                    retry.append(track)

    def _download_all(self, process_track) -> None:
        queue, retry = deque(self.tracks), []
        workers = [
            threading.Thread(target=self._worker, args=(number, queue, retry, process_track), daemon=True)
            for number in range(min(self.limit, len(queue)))
        ]
        for worker in workers:
            worker.start()
        for worker in workers:
            worker.join()
        if not retry:
            return
        # Give the throttle a moment to lift, then try each affected song once more, one at a time.
        with self.lock:
            self.retrying = True
        self.cancel_event.wait(RETRY_PAUSE_SECONDS)
        for track in retry:
            if self.cancel_event.is_set():
                break
            self._process(track, process_track)

    def run(self, process_track: Callable[[dict, dict, Path], Path]) -> None:
        with self.lock:
            self.state = "running"
        try:
            self._download_all(process_track)
            files = sorted(p for p in self.files_dir.iterdir() if p.is_file())
            if files:
                archive = self.workdir / "musicdesk-batch.zip"
                with zipfile.ZipFile(archive, "w", compression=zipfile.ZIP_STORED) as bundle:
                    for file in files:
                        bundle.write(file, file.name)
                        file.unlink()  # a big batch must not need twice its size on disk
                with self.lock:
                    self.zip_path = archive
            with self.lock:
                self.state = "cancelled" if self.cancel_event.is_set() else "done"
        except Exception as exc:
            with self.lock:
                self.state = "error"
                self.failed.append({"title": "", "artist": "", "error": str(exc)[:300]})
        finally:
            with self.lock:
                self.finished = time.time()

    def cleanup(self) -> None:
        shutil.rmtree(self.workdir, ignore_errors=True)


class BatchManager:
    """Runs at most one batch at a time and forgets finished jobs after an hour."""

    def __init__(self):
        self._jobs: dict[str, BatchJob] = {}
        self._lock = threading.Lock()

    def prune(self) -> None:
        # Count from the finish, not the start: a batch can itself run for over an hour, and its
        # songs must still be there when the page asks for the ZIP.
        with self._lock:
            for job_id, job in list(self._jobs.items()):
                if job.finished is not None and time.time() - job.finished > JOB_TTL_SECONDS:
                    job.cleanup()
                    del self._jobs[job_id]

    def active(self) -> BatchJob | None:
        with self._lock:
            return next((j for j in self._jobs.values() if j.state in {"queued", "running"}), None)

    def start(self, tracks: list[dict], options: dict, process_track, dest_dir: Path | None = None,
              on_saved: Callable[[Path], None] | None = None) -> BatchJob:
        self.prune()
        if not tracks:
            raise ValueError("请至少选择一首歌曲。")
        if len(tracks) > MAX_BATCH_TRACKS:
            raise ValueError(f"一次最多下载 {MAX_BATCH_TRACKS} 首。")
        if self.active():
            raise RuntimeError("已有批量任务正在进行，请等它完成或先取消。")
        job = BatchJob(tracks, options, dest_dir, on_saved)
        with self._lock:
            self._jobs[job.id] = job
        threading.Thread(target=job.run, args=(process_track,), daemon=True).start()
        return job

    def get(self, job_id: str) -> BatchJob | None:
        with self._lock:
            return self._jobs.get(job_id)

    def cancel(self, job_id: str) -> bool:
        job = self.get(job_id)
        if not job:
            return False
        job.cancel_event.set()
        return True

    def close(self) -> None:
        """Stop and delete every job; called when the server shuts down."""
        with self._lock:
            for job in self._jobs.values():
                job.cancel_event.set()
                job.cleanup()
            self._jobs.clear()


class ListingJob:
    """One playlist/album listing lookup, run in the background.

    Resolving a Spotify playlist's tracks (spotdl) can take several seconds per track, far past any
    single request's reasonable timeout for a 100+ track list, so this runs off the request thread and
    the caller polls ``snapshot()`` instead of blocking on one HTTP response.
    """

    def __init__(self, url: str):
        self.id = uuid.uuid4().hex
        self.url = url
        self.state = "queued"  # queued | running | done | error
        self.result: dict | None = None
        self.error = ""
        self.created = time.time()
        self.lock = threading.Lock()

    def snapshot(self) -> dict:
        with self.lock:
            out = {"id": self.id, "state": self.state}
            if self.state == "done" and self.result:
                out.update(self.result)
            elif self.state == "error":
                out["error"] = self.error
            return out

    def run(self, list_fn: Callable[[str], dict]) -> None:
        with self.lock:
            self.state = "running"
        try:
            result = list_fn(self.url)
            with self.lock:
                self.result = result
                self.state = "done"
        except Exception as exc:
            with self.lock:
                self.error = str(exc)[:300] or "读取播放列表失败。"
                self.state = "error"


class ListingManager:
    """Forgets finished listing jobs after an hour; unlike BatchManager, several can run at once."""

    def __init__(self):
        self._jobs: dict[str, ListingJob] = {}
        self._lock = threading.Lock()

    def prune(self) -> None:
        with self._lock:
            for job_id, job in list(self._jobs.items()):
                if job.state in {"done", "error"} and time.time() - job.created > JOB_TTL_SECONDS:
                    del self._jobs[job_id]

    def start(self, url: str, list_fn: Callable[[str], dict]) -> ListingJob:
        self.prune()
        job = ListingJob(url)
        with self._lock:
            self._jobs[job.id] = job
        threading.Thread(target=job.run, args=(list_fn,), daemon=True).start()
        return job

    def get(self, job_id: str) -> ListingJob | None:
        with self._lock:
            return self._jobs.get(job_id)

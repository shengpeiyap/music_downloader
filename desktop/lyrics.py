"""Public lyrics lookup for desktop workflows: LRCLIB first, then YouTube Music."""
from __future__ import annotations

import functools
import locale
import threading

from musicdesk_core.lyrics_lookup import LyricsNotFound, LyricsUnavailable, Recording, find_on_lrclib

EMPTY = {"lyrics": "", "synced_lyrics": "", "provider": ""}


class LyricsService:
    """Perform public lyrics lookups through the app's shared HTTP dependencies."""

    def __init__(self, services):
        self.services = services
        # LRCLIB asks clients not to send parallel requests, and YTMusic objects are not thread-safe.
        self._lrclib_lock = threading.Lock()
        self._ytmusic_lock = threading.Lock()
        self._ytmusic = None

    def _lrclib_json(self, url: str):
        s = self.services
        request = s.urllib.request.Request(url, headers={"User-Agent": "MusicDesk/1.0"})
        with self._lrclib_lock, s.urllib.request.urlopen(request, timeout=8) as response:
            return s.json.loads(response.read().decode("utf-8"))

    def find_lyrics(self, title: str, artist: str = "", duration=0, source_title: str = "",
                    source_artist: str = "", source_url: str = "") -> dict:
        """Return lyrics, synced_lyrics and provider; empty when no source has this song.

        Raises LyricsUnavailable only when LRCLIB could not be reached and nothing else was found.
        """
        title = "" if title == "未知标题" else (title or "").strip()
        if not title and not (source_title or "").strip():
            return dict(EMPTY)
        found, unavailable = None, None
        try:
            found = find_on_lrclib(self._lrclib_json, title, artist, duration, source_title, source_artist)
        except LyricsUnavailable as error:
            unavailable = error
        except LyricsNotFound:
            pass
        if not found or not found["certain"] or not found["synced_lyrics"]:
            try:
                other = self._from_youtube_music(
                    Recording(title, artist, duration, source_title, source_artist), source_url)
            except Exception as error:  # an unofficial interface: it may change or be blocked any day
                print(f"[MusicDesk 歌词] YouTube Music 歌词查询失败：{type(error).__name__}")
                other = None
            if other and (other["synced_lyrics"] or not found or not found["certain"]):
                found = other
        # With nothing better, a title-only match is kept only if its length fits the audio.
        if found and not found.get("artist_ok", True) and not found["certain"] and not duration:
            found = None
        if found:
            print(f"[MusicDesk 歌词成功] 来源：{found['provider']}")
            return {key: found[key] for key in EMPTY}
        if unavailable:
            raise unavailable
        return dict(EMPTY)

    def fetch_lrc_lyrics(self, title: str, artist: str) -> str:
        """Lyrics text only, for callers that treat lyrics as optional."""
        try:
            return self.find_lyrics(title, artist)["lyrics"]
        except LyricsUnavailable:
            return ""

    def find_lyrics_for_audio(self, path, title: str, artist: str, source_url: str = "") -> dict:
        """Match lyrics against the audio file that was really downloaded, not only its names."""
        source = self.services.read_source_info(path)
        return self.find_lyrics(
            title, artist, duration=self.services.audio_seconds(path),
            source_title=str(source.get("title") or ""),
            source_artist=str(source.get("channel") or source.get("uploader") or ""),
            source_url=source_url,
        )

    def search_lrc_track(self, title: str, artist: str) -> dict | None:
        """The best LRCLIB entry with its album and artist names, to complete track details."""
        if not title:
            return None
        song = Recording(title, artist)
        query = " ".join((*song.artists[:1], title.strip()))
        try:
            results = self._lrclib_json(
                "https://lrclib.net/api/search?" + self.services.urllib.parse.urlencode({"q": query}))
        except Exception:
            return None
        if not isinstance(results, list):
            return None
        results = [item for item in results if isinstance(item, dict)
                   and (not song.artists or song.has_artist(item.get("artistName")))]
        results = ([item for item in results if song.has_title(item.get("trackName"), exact=True)]
                   or [item for item in results if song.has_title(item.get("trackName"))])
        return max(results, default=None, key=lambda item: (
            bool(item.get("syncedLyrics")), bool(item.get("plainLyrics")), bool(item.get("albumName"))))

    def _youtube_music_client(self):
        if self._ytmusic is None:
            # Imported on first use: most songs never need it, and it must not delay the start.
            import requests
            from ytmusicapi import YTMusic
            session = requests.Session()
            session.request = functools.partial(session.request, timeout=8)
            previous = locale.setlocale(locale.LC_ALL)
            try:
                self._ytmusic = YTMusic(requests_session=session)
            finally:
                # The library switches the whole process to English number and date formats.
                locale.setlocale(locale.LC_ALL, previous)
        return self._ytmusic

    def _from_youtube_music(self, song: Recording, source_url: str = "") -> dict | None:
        with self._ytmusic_lock:
            client = self._youtube_music_client()
            plain = None
            for video_id in self._youtube_music_videos(client, song, source_url):
                browse_id = client.get_watch_playlist(videoId=video_id, limit=1).get("lyrics")
                data = client.get_lyrics(browse_id, timestamps=True) if browse_id else None
                if not data or not data.get("lyrics"):
                    continue
                synced = _to_lrc(data["lyrics"]) if data.get("hasTimestamps") else ""
                text = synced or str(data["lyrics"]).strip()
                if not text or not song.right_script(text):
                    continue
                result = {"lyrics": text, "synced_lyrics": synced, "provider": "YouTube Music"}
                if synced:
                    return result
                plain = plain or result
            return plain

    def _youtube_music_videos(self, client, song: Recording, source_url: str):
        """The downloaded video itself, then the catalog song that fits it best."""
        source_id = ""
        match = self.services.re.search(r"(?:[?&]v=|youtu\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])", source_url or "")
        if match:
            source_id = match.group(1)
            yield source_id
        for title in song.titles[:2]:
            results = client.search(" ".join((*song.artists[:1], title)), filter="songs", limit=10)
            fitting = []
            for item in results:
                if not item.get("videoId") or not (
                        song.has_title(item.get("title"))
                        or song.fits_as_variant(item.get("title"), item.get("duration_seconds"))):
                    continue
                same_artist = song.has_artist(" ".join(str(part.get("name") or "") for part in item.get("artists") or []))
                # Another artist's song can share the title, so without a length the artist must fit.
                if song.is_close(item.get("duration_seconds")) or (
                        not song.duration and (same_artist or not song.artists)):
                    fitting.append((not same_artist, item["videoId"]))
            if fitting:
                best = min(fitting, key=lambda entry: entry[0])[1]
                if best != source_id:
                    yield best
                return


def _to_lrc(lines) -> str:
    result = []
    for line in lines:
        minutes, rest = divmod(max(0, int(line.start_time)) // 10, 6000)
        text = " ".join(str(line.text or "").split())
        result.append(f"[{minutes:02d}:{rest // 100:02d}.{rest % 100:02d}]{'' if text == '♪' else text}")
    return "\n".join(result)

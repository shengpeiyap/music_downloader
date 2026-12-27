"""Find the lyrics that belong to one recording on LRCLIB; shared by desktop and Android.

The caller passes in the function that performs the HTTP request, so this module stays free of
platform code.
"""
from __future__ import annotations

import re
import time
import unicodedata
import urllib.parse

LRCLIB = "https://lrclib.net/api/"
LENGTH_TOLERANCE_SECONDS = 3
UNKNOWN_ARTISTS = {"未知艺人", "unknown artist"}
RETRY_PAUSE_SECONDS = 1.0
MAX_RETRIES = 2  # per song, so an unreachable service cannot hold up a download for long
_CJK_TEXT = re.compile(r"[぀-ヿ㐀-鿿가-힯]")


class LyricsUnavailable(ValueError):
    """The service could not be asked, which is not the same as having no lyrics."""


class LyricsNotFound(ValueError):
    """The service answered, but has no lyrics for this song."""


def normalize_name(value) -> str:
    folded = unicodedata.normalize("NFKC", str(value or "")).casefold()
    return "".join(character for character in folded if character.isalnum())


def has_cjk(value) -> bool:
    return bool(_CJK_TEXT.search(str(value or "")))


def _add_new(values: list[str], value: str) -> None:
    if value and normalize_name(value) not in {normalize_name(item) for item in values}:
        values.append(value)


def title_variants(title: str) -> list[str]:
    """Produce likely recording titles from video-style yt-dlp titles."""
    title = " ".join((title or "").split())
    variants: list[str] = []

    def add(value):
        _add_new(variants, " ".join((value or "").split()).strip(" -–—:：|"))

    add(title)
    for left, right in (("「", "」"), ("『", "』"), ("《", "》"), ("“", "”"), ('"', '"'), ("'", "'")):
        start = title.find(left)
        end = title.find(right, start + len(left)) if start >= 0 else -1
        if start >= 0 and end > start + len(left):
            add(title[start + len(left):end])
    add(re.sub(
        r"\s*(?:[-|｜:：]\s*)?(?:(?:official|オフィシャル)\s*)?(?:music\s*video|video|mv|audio|lyric(?:s)?(?:\s*video)?|ミュージックビデオ|公式(?:\s*動画)?)\s*$",
        "", title, flags=re.IGNORECASE,
    ))
    return variants


def artist_variants(artist: str) -> list[str]:
    artist = " ".join((artist or "").split())
    if not artist or artist.casefold() in UNKNOWN_ARTISTS:
        return []
    variants = [artist]
    for part in re.split(r"\s*[,;|]\s*", artist):
        _add_new(variants, re.sub(r"\s*[-–—]\s*(?:topic|official channel)$", "", part, flags=re.IGNORECASE).strip())
    return variants


class Recording:
    """What is known about the song: the catalog names plus the audio that was really downloaded.

    A translated catalog title must not pull the lyrics of a different-language version, so the
    names on the source (e.g. the YouTube video) count as much as the catalog's.
    """

    def __init__(self, title="", artist="", duration=0, source_title="", source_artist=""):
        try:
            self.duration = float(duration or 0)
        except (TypeError, ValueError):
            self.duration = 0.0
        self.titles = title_variants(title)
        for variant in title_variants(source_title):
            _add_new(self.titles, variant)
        self.title_keys = {normalize_name(item) for item in self.titles} - {""}
        self.artists: list[str] = []
        for variant in artist_variants(artist) + artist_variants(source_artist):
            if normalize_name(variant) not in self.title_keys:
                _add_new(self.artists, variant)
        self.want_cjk = has_cjk(title) or has_cjk(source_title)

    def is_close(self, length) -> bool:
        try:
            return bool(self.duration and length and abs(float(length) - self.duration) <= LENGTH_TOLERANCE_SECONDS)
        except (TypeError, ValueError):
            return False

    def has_title(self, name, exact: bool = False) -> bool:
        key = normalize_name(name)
        return key in self.title_keys or (not exact and any(wanted in key for wanted in self.title_keys))

    def fits_as_variant(self, name, length) -> bool:
        """The same title in simplified/traditional characters (大风吹 / 大風吹), if the length fits too."""
        key = normalize_name(name)
        return self.is_close(length) and has_cjk(key) and any(
            len(wanted) == len(key) and sum(a == b for a, b in zip(wanted, key)) * 2 > len(key)
            for wanted in self.title_keys)

    def has_artist(self, name) -> bool:
        key = normalize_name(name)
        return bool(key) and any(
            wanted and (wanted in key or (len(key) > 1 and key in wanted)) for wanted in map(normalize_name, self.artists))

    def right_script(self, lyrics) -> bool:
        return not self.want_cjk or has_cjk(lyrics)


def _text(item) -> str:
    if not isinstance(item, dict):
        return ""
    return (item.get("syncedLyrics") or "").strip() or (item.get("plainLyrics") or "").strip()


def _rank(item, song: Recording):
    """Prefer lyrics in the recording's own script, then the audio's length, then synced lyrics.

    A Japanese song often has an English version under the translated title (e.g. アイドル /
    Idol). Both share artist and sometimes length, so the script of the original title is the
    strongest hint that the lyrics belong to the audio that was actually downloaded.
    """
    lyrics = _text(item)
    return (
        bool(lyrics),
        song.right_script(lyrics),
        song.is_close(item.get("duration")),
        bool(item.get("syncedLyrics")),
        bool(item.get("plainLyrics")),
        bool(item.get("albumName")),
    )


def _is_temporary(error: Exception) -> bool:
    code = getattr(error, "code", None)
    if isinstance(code, int):
        return code == 429 or code >= 500
    return isinstance(error, OSError)  # URLError, timeouts and dropped connections


def find_on_lrclib(fetch_json, title: str, artist: str = "", duration=0,
                   source_title: str = "", source_artist: str = "") -> dict:
    """Return the best LRCLIB entry as lyrics, synced_lyrics and provider, or raise.

    ``certain`` is False when only the title fits, or when the length is known to be off: such
    lyrics may be another song's, so a caller with a second source should ask that first.
    ``artist_ok`` tells those two cases apart.
    """
    song = Recording(title, artist, duration, source_title, source_artist)
    if not song.titles:
        raise LyricsNotFound("请先读取歌曲信息。")
    retries = MAX_RETRIES

    def ask(endpoint: str, params: dict):
        nonlocal retries
        url = LRCLIB + endpoint + "?" + urllib.parse.urlencode(params)
        while True:
            try:
                return fetch_json(url)
            except Exception as error:
                if not retries or not _is_temporary(error):
                    raise
                retries -= 1
                time.sleep(RETRY_PAUSE_SECONDS)

    best, best_artist_ok = None, True

    def keep_best(item, artist_ok=True):
        nonlocal best, best_artist_ok
        if _text(item) and (best is None or (artist_ok, _rank(item, song)) > (best_artist_ok, _rank(best, song))):
            best, best_artist_ok = item, artist_ok

    def good_enough(item):
        rank = _rank(item, song)
        return rank[0] and rank[1] and (not song.duration or rank[2] or not item.get("duration"))

    def result():
        return {"lyrics": _text(best), "synced_lyrics": (best.get("syncedLyrics") or "").strip(),
                "provider": "LRCLIB", "artist_ok": best_artist_ok,
                "certain": bool(best_artist_ok and good_enough(best))}

    # First the exact lookup, then a quoted/cleaned song title with the primary performer
    # (e.g. a YouTube MV title and channel).
    main_artist = song.artists[0] if song.artists else ""
    primary_artist = song.artists[1] if len(song.artists) > 1 else main_artist
    exact = [(song.titles[0], main_artist)] + [(variant, primary_artist) for variant in song.titles[1:]]
    for name, performer in dict.fromkeys(exact):
        params = {"track_name": name}
        if performer:
            params["artist_name"] = performer
        if song.duration:
            params["duration"] = str(round(song.duration))
        try:
            item = ask("get", params)
        except Exception:
            continue
        if isinstance(item, dict) and _text(item):
            keep_best(item)
            if good_enough(item):
                return result()

    pairs = [(main_artist, song.titles[0])] if main_artist else []
    if len(song.artists) > 1:
        pairs.extend((primary_artist, variant) for variant in song.titles[1:])
    pairs.extend(("", variant) for variant in song.titles)
    answered, failure = False, None
    for query in dict.fromkeys(" ".join(part for part in pair if part) for pair in pairs):
        try:
            found = ask("search", {"q": query})
        except Exception as error:
            failure = error
            continue
        answered = True
        items = [item for item in found if isinstance(item, dict)] if isinstance(found, list) else []
        items = ([item for item in items if song.has_title(item.get("trackName"), exact=True)]
                 or [item for item in items if song.has_title(item.get("trackName"))]
                 or [item for item in items if song.fits_as_variant(item.get("trackName"), item.get("duration"))])
        same_artist = [item for item in items if song.has_artist(item.get("artistName"))] if song.artists else items
        for item in same_artist:
            keep_best(item)
        if not same_artist:
            # The name may only be written differently (Aimyon / あいみょん), but another artist's
            # song often has the same title. A known length tells them apart.
            for item in items:
                if not song.duration or song.is_close(item.get("duration")):
                    keep_best(item, artist_ok=False)
        if best is not None and good_enough(best) and (best_artist_ok or song.duration):
            break
    if best is not None:
        return result()
    if failure and not answered:
        raise LyricsUnavailable("LRCLIB 暂时无法访问；请稍后重试或连接电脑服务。") from failure
    raise LyricsNotFound("公开歌词库中没有找到这首歌的歌词。")

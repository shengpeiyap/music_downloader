"""Pick the YouTube result that is really the wanted song, using its length."""
from __future__ import annotations

import re
import unicodedata

# Uploads of the same recording differ by a few seconds; another song or version by far more.
DURATION_TOLERANCE_SECONDS = 10
_TITLE_EXTRAS = re.compile(r"\s+-\s+|[(\[（【]|\s+(?:feat|ft)\b", re.I)
_VARIANT = re.compile(r"remix|nightcore|daycore|slowed|sped up|\blive\b|\bcover|instrumental|karaoke|歌ってみた|カラオケ", re.I)


def duration_is_off(wanted, actual) -> bool:
    """True when both lengths are known and too far apart to be the same recording."""
    return bool(wanted and actual) and abs(float(actual) - float(wanted)) > DURATION_TOLERANCE_SECONDS


def _key(text: str) -> str:
    return re.sub(r"[\W_]+", "", unicodedata.normalize("NFKC", text).casefold())


def choose_search_result(results: list[dict], title: str, duration) -> dict | None:
    """Keep YouTube's first result unless its length is wrong and a later one clearly fits.

    YouTube's own ranking is right nearly always, so length alone must not overrule it: a
    replacement also has to carry the song's title and must not be a remix, cover or live take.
    """
    if not results:
        return None
    first = results[0]
    if not duration or (first.get("duration") and not duration_is_off(duration, first["duration"])):
        return first
    wanted = _key(_TITLE_EXTRAS.split(title)[0]) or _key(title)
    for result in results[1:]:
        name = str(result.get("title") or "")
        if (result.get("duration") and not duration_is_off(duration, result["duration"])
                and wanted and wanted in _key(name)
                and (_VARIANT.search(title) or not _VARIANT.search(name))):
            return result
    return first

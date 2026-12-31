"""Console entry point for the bundled SpotDL executable.

Besides running SpotDL itself, it can list a Spotify playlist or album quickly:

    spotdl_launcher.py --musicdesk-list playlist|album <id> <limit> <output.json>

This lives here because in the portable build spotdl.exe is the only program that contains
SpotDL's libraries; MusicDesk.exe cannot import them.
"""
import json
import locale
import os
import sys

LIST_FLAG = "--musicdesk-list"


def _track_record(track: dict, title: str, cover: dict) -> dict | None:
    """One Spotify track in the shape ``spotdl save`` writes, or None for episodes and local files."""
    prefix = "spotify:track:"
    uri = str(track.get("uri") or "")
    if not uri.startswith(prefix):
        return None
    artists = [item["profile"]["name"] for item in track["artists"]["items"]]
    sources = (cover or {}).get("sources") or []
    best = max(sources, key=lambda image: image.get("width") or 0, default={})
    length = track.get("trackDuration") or track.get("duration") or {}
    return {
        "song_id": uri[len(prefix):],
        "name": track["name"],
        "artist": artists[0] if artists else "",
        "artists": artists,
        "duration": int((length.get("totalMilliseconds") or 0) / 1000),
        "cover_url": best.get("url") or "",
        "list_name": title,
    }


def list_tracks(kind: str, spotify_id: str, limit: int) -> list[dict]:
    """Read a whole list in one request.

    ``spotdl save`` gets this same list, then looks every song up again for album, genre and lyrics
    details we do not use, at about five seconds per song.
    """
    import spotapi  # a SpotDL dependency; slow to import, so only when needed

    if kind == "playlist":
        info = spotapi.PublicPlaylist(spotify_id).get_playlist_info(limit=limit)["data"]["playlistV2"]
        tracks = [(item.get("itemV2") or {}).get("data") or {} for item in info["content"]["items"]]
        pairs = [(track, (track.get("albumOfTrack") or {}).get("coverArt")) for track in tracks]
    elif kind == "album":
        info = spotapi.PublicAlbum(spotify_id).get_album_info(limit=limit)["data"]["albumUnion"]
        pairs = [(item.get("track") or {}, info.get("coverArt")) for item in info["tracksV2"]["items"]]
    else:
        raise ValueError(f"unsupported list kind: {kind}")
    records = (_track_record(track, info["name"], cover) for track, cover in pairs)
    return [record for record in records if record]


def use_utf8_output() -> None:
    """Without this, a song name that the system's code page lacks ends SpotDL after the download.

    PyInstaller programs ignore PYTHONUTF8 and PYTHONIOENCODING, which MusicDesk sets for its tools.
    """
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")


def use_readable_certificates() -> None:
    """Curl can open its certificate file only when the code page has every character of the path.

    A Chinese folder name on an English Windows is enough to break it; the short 8.3 name is plain.
    """
    if sys.platform != "win32":
        return
    import certifi

    path = certifi.where()
    encoding = locale.getpreferredencoding(False)
    try:
        path.encode(encoding)
        return
    except UnicodeEncodeError:
        pass
    import ctypes

    short = ctypes.create_unicode_buffer(1024)
    if 0 < ctypes.windll.kernel32.GetShortPathNameW(path, short, len(short)) < len(short):
        os.environ["CURL_CA_BUNDLE"] = short.value


def main() -> None:
    use_utf8_output()
    use_readable_certificates()
    if len(sys.argv) == 6 and sys.argv[1] == LIST_FLAG:
        kind, spotify_id, limit, output = sys.argv[2:]
        records = list_tracks(kind, spotify_id, int(limit))
        with open(output, "w", encoding="utf-8") as handle:
            json.dump(records, handle, ensure_ascii=False)
        return
    from spotdl.console.entry_point import console_entry_point

    console_entry_point()


if __name__ == "__main__":
    main()

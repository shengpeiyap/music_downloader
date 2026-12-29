"""Native file selection and private local-audio serving for the desktop app."""
from __future__ import annotations

import json
import mimetypes
import os
import re
import secrets
import sys
import threading
from pathlib import Path

from desktop.floating_lyrics import FloatingLyrics
from desktop.page_settings import PageSettings
from desktop.save_folder import SaveFolder


AUDIO_SUFFIXES = {".mp3", ".m4a", ".flac", ".wav", ".ogg"}
_AUDIO_FILE_TYPES = ("Audio files (*.mp3;*.m4a;*.flac;*.wav;*.ogg)",)


class DesktopMediaBridge:
    """Methods exposed to pywebview's JavaScript API."""

    def __init__(self, server, state_path: str | Path | None = None):
        self.server = server
        self._window = None
        app_data = Path(os.environ.get("LOCALAPPDATA") or Path.home() / "AppData" / "Local")
        self.state_path = Path(state_path) if state_path else app_data / "MusicDesk" / "playback-state.json"
        self.state_lock = threading.Lock()
        # Underscore: pywebview exposes every public attribute to the page.
        self._floating_lyrics = FloatingLyrics(
            self.state_path.with_name("floating-lyrics.json"), self._send_floating_lyrics_command)
        self._page_settings = PageSettings(self.state_path.with_name("page-settings.json"))
        server._page_settings = self._page_settings  # Underscore again: the page can walk server too.
        self._save_folder = SaveFolder(self.state_path.with_name("save-folder.json"))
        server._desktop_library = self  # Lets the download routes save songs into the library.
        if not hasattr(server, "desktop_media_files"):
            server.desktop_media_files = {}
            server.desktop_media_lock = threading.Lock()

    def select_audio_files(self):
        from webview import FileDialog

        paths = self._window.create_file_dialog(
            FileDialog.OPEN, allow_multiple=True, file_types=_AUDIO_FILE_TYPES
        ) or ()
        return self._register_files(paths)

    def select_music_folder(self):
        from webview import FileDialog

        folders = self._window.create_file_dialog(FileDialog.FOLDER) or ()
        if not folders:
            return []
        root = Path(folders[0])
        paths = (
            path for path in root.rglob("*")
            if path.is_file() and path.suffix.lower() in AUDIO_SUFFIXES
        )
        return self._register_files(paths, root)

    def restore_audio_files(self):
        state = self.load_playback_state()
        paths = state.get("desktopFiles", []) if isinstance(state, dict) else []
        return self._register_files(paths)

    def load_playback_state(self):
        try:
            value = json.loads(self.state_path.read_text(encoding="utf-8"))
            return value if isinstance(value, dict) else {}
        except (OSError, json.JSONDecodeError):
            return {}

    def save_playback_state(self, raw_state: str):
        if not isinstance(raw_state, str) or len(raw_state) > 2_000_000:
            return False
        try:
            state = json.loads(raw_state)
        except json.JSONDecodeError:
            return False
        if not isinstance(state, dict):
            return False
        state["desktopFiles"] = [
            path for path in state.get("desktopFiles", [])
            if isinstance(path, str) and len(path) < 32768
        ][:5000]
        try:
            with self.state_lock:
                self.state_path.parent.mkdir(parents=True, exist_ok=True)
                temp_path = self.state_path.with_suffix(".tmp")
                temp_path.write_text(json.dumps(state, ensure_ascii=False), encoding="utf-8")
                os.replace(temp_path, self.state_path)
            return True
        except OSError:
            return False

    def load_save_folder(self):
        return str(self._save_folder.path)

    def choose_save_folder(self):
        """Return {"folder": path}, plus "error" when the picked folder cannot be used."""
        from webview import FileDialog

        folders = self._window.create_file_dialog(FileDialog.FOLDER) or ()
        error = ""
        if folders:
            try:
                self._save_folder.choose(folders[0])
            except (OSError, ValueError) as exc:
                error = str(exc)
        return {"folder": self.load_save_folder(), "error": error}

    def find_saved_songs(self, entries):
        return self._save_folder.find_saved(entries)

    def _library_record(self, path: Path) -> dict:
        return self._register_files([path], path.parent.parent)[0]

    def _announce_saved_song(self, path: Path) -> None:
        """Tell the page about one song of a list. The page need not ask, or still show that list."""
        self._window.evaluate_js(f"window.onLibrarySongSaved({json.dumps(self._library_record(path))})")

    def save_page_settings(self, changes):
        return self._page_settings.update(changes)

    def load_floating_lyrics(self):
        """Settings for the page, or None where the window cannot exist."""
        return dict(self._floating_lyrics.settings) if sys.platform == "win32" else None

    def update_floating_lyrics(self, changes):
        return self._floating_lyrics.update(changes)

    def show_floating_lyrics(self, first, second, labels=None):
        """Return an error message for the page, or an empty string."""
        try:
            self._floating_lyrics.show(first, second, labels)
            return ""
        except Exception as error:
            return str(error)

    def hide_floating_lyrics(self):
        self._floating_lyrics.hide()

    def _send_floating_lyrics_command(self, command: str) -> None:
        self._window.evaluate_js(f"window.onFloatingLyricsCommand({json.dumps(command)})")

    def _register_files(self, paths, root: Path | None = None):
        records = []
        for raw_path in paths:
            try:
                path = Path(raw_path).resolve(strict=True)
                if not path.is_file() or path.suffix.lower() not in AUDIO_SUFFIXES:
                    continue
                stat = path.stat()
            except (OSError, TypeError, ValueError):
                continue
            token = secrets.token_urlsafe(24)
            with self.server.desktop_media_lock:
                self.server.desktop_media_files[token] = path
            try:
                folder = path.parent.relative_to(root).as_posix() if root else "已选歌曲"
            except ValueError:
                folder = path.parent.name
            records.append({
                "path": str(path),
                "name": path.name,
                "size": stat.st_size,
                "lastModified": int(stat.st_mtime * 1000),
                "folderPath": folder or "已选文件夹",
                "url": f"/api/local-audio/{token}",
            })
        return records


def serve_local_audio(handler, token: str) -> None:
    """Stream only files explicitly selected by this desktop session, including seek ranges."""
    server = handler.server
    path = resolve_selected_audio(server, token)
    if path is None:
        handler.send_error(404)
        return
    try:
        size = path.stat().st_size
        start, end, status = 0, size - 1, 200
        range_header = handler.headers.get("Range", "")
        if range_header:
            if not range_header.startswith("bytes=") or "," in range_header:
                handler.send_error(416)
                return
            bounds = range_header[6:].split("-", 1)
            if len(bounds) != 2 or not re.fullmatch(r"\d*", bounds[0]) or not re.fullmatch(r"\d*", bounds[1]) or not any(bounds):
                handler.send_error(416)
                return
            if not bounds[0]:
                suffix_length = int(bounds[1])
                if suffix_length < 1:
                    handler.send_response(416)
                    handler.send_header("Content-Range", f"bytes */{size}")
                    handler.end_headers()
                    return
                start = max(0, size - suffix_length)
                end = size - 1
            else:
                start = int(bounds[0])
                end = int(bounds[1]) if bounds[1] else size - 1
            if start < 0 or start >= size or end < start:
                handler.send_response(416)
                handler.send_header("Content-Range", f"bytes */{size}")
                handler.end_headers()
                return
            end = min(end, size - 1)
            status = 206
        length = max(0, end - start + 1)
        content_type = mimetypes.guess_type(path.name)[0] or "application/octet-stream"
        handler.send_response(status)
        handler.send_header("Content-Type", content_type)
        handler.send_header("Accept-Ranges", "bytes")
        handler.send_header("Content-Length", str(length))
        if status == 206:
            handler.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        handler.send_header("Cache-Control", "no-store")
        handler.end_headers()
        if getattr(handler, "command", "GET") == "HEAD":
            return
        with path.open("rb") as audio:
            audio.seek(start)
            remaining = length
            while remaining:
                chunk = audio.read(min(1024 * 1024, remaining))
                if not chunk:
                    break
                handler.wfile.write(chunk)
                remaining -= len(chunk)
    except (OSError, ValueError):
        handler.send_error(404)


def resolve_selected_audio(server, token: str) -> Path | None:
    lock = getattr(server, "desktop_media_lock", None)
    files = getattr(server, "desktop_media_files", None)
    if lock is None or files is None:
        return None
    with lock:
        path = files.get(token)
    try:
        return path if path is not None and path.is_file() and path.suffix.lower() in AUDIO_SUFFIXES else None
    except OSError:
        return None

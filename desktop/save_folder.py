"""Where the native window saves downloads: Music/MusicDesk, or a folder the user picked.

Only the window has this. A browser saves files by itself and never tells the page where they went,
so songs downloaded there cannot join the library.
"""
from __future__ import annotations

import json
import os
import sys
import tempfile
import uuid
from pathlib import Path

from musicdesk_core.batch import move_into
from musicdesk_core.media import SAFE_NAME, limit_filename_length


def music_folder() -> Path:
    """The user's Music folder. Windows is asked, because it can be moved to OneDrive or another drive."""
    if sys.platform == "win32":
        import ctypes

        folder_id = (ctypes.c_ubyte * 16).from_buffer_copy(
            uuid.UUID("{4BD8D571-6D19-48D3-BE97-422220080E43}").bytes_le)
        found = ctypes.c_wchar_p()
        try:
            result = ctypes.windll.shell32.SHGetKnownFolderPath(
                ctypes.byref(folder_id), 0, None, ctypes.byref(found))
            if result == 0 and found.value:
                return Path(found.value)
        except OSError:
            pass
        finally:
            ctypes.windll.ole32.CoTaskMemFree(found)
    return Path.home() / "Music"


class SaveFolder:
    def __init__(self, settings_path: str | Path):
        self.settings_path = Path(settings_path)

    @property
    def path(self) -> Path:
        try:
            chosen = json.loads(self.settings_path.read_text(encoding="utf-8")).get("folder")
            if isinstance(chosen, str) and Path(chosen).is_absolute():
                return Path(chosen)
        except (OSError, ValueError, AttributeError):
            pass
        return music_folder() / "MusicDesk"

    def choose(self, folder: str | Path) -> None:
        self._check(Path(folder))
        self.settings_path.parent.mkdir(parents=True, exist_ok=True)
        temp_path = self.settings_path.with_suffix(".tmp")
        temp_path.write_text(json.dumps({"folder": str(folder)}, ensure_ascii=False), encoding="utf-8")
        os.replace(temp_path, self.settings_path)

    def ready(self) -> Path:
        """The folder, created and writable. Checked before a download, not after minutes of work."""
        folder = self.path
        self._check(folder)
        return folder

    @staticmethod
    def _check(folder: Path) -> None:
        try:
            folder.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryFile(dir=folder):
                pass
        except OSError as exc:
            raise ValueError("无法写入保存文件夹，请在下载页更改保存位置。") from exc

    @staticmethod
    def save(folder: Path, source: Path, lyrics: str = "") -> Path:
        """Move a finished song into the folder under a free name, with its .lrc beside it."""
        target = move_into(folder, source)
        if lyrics:
            target.with_suffix(".lrc").write_bytes(lyrics.encode("utf-8-sig"))
        return target

    def find_saved(self, entries) -> list[int]:
        """Positions of the entries that are in the folder already, in any audio format."""
        try:
            names = {item.stem.casefold() for item in self.path.iterdir()
                     if item.suffix.lower() in {".mp3", ".m4a", ".flac", ".wav", ".ogg"}}
        except OSError:
            return []
        found = []
        for index, entry in enumerate(entries if isinstance(entries, list) else []):
            if not isinstance(entry, dict):
                continue
            # The same name process_and_export_media gives the file.
            name = SAFE_NAME.sub("_", f"{entry.get('artist', '')} - {entry.get('title', '')}").strip(" .")
            if Path(limit_filename_length(f"{name}.mp3")).stem.casefold() in names:
                found.append(index)
        return found

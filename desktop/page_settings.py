"""Keeps the page's own settings for the native window, which starts with empty web storage.

Web storage belongs to one address, and the window gets a new port on every start; pywebview also
runs it in private mode. So Python keeps a copy, and the page gets it back before its scripts run.
"""
from __future__ import annotations

import json
import os
import secrets
import threading
from pathlib import Path


# Only these leave web storage. The pairing token (musicdesk-api-config) must never be added.
KEYS = (
    "musicdesk-language", "musicdesk-eq", "musicdesk-bilingual-lyrics",
    "musicdesk-download-settings", "musicdesk-batch-parallel", "musicdesk-ai-lyrics",
    "musicdesk-discord-presence", "musicdesk-discord-share-details",
    "musicdesk-favorites", "musicdesk-guide-done", "musicdesk-volume",
)
_MAX_VALUE = 1_000_000  # Favorites hold one file path per song.


def clean_values(value) -> dict:
    if not isinstance(value, dict):
        return {}
    return {key: value[key] for key in KEYS
            if isinstance(value.get(key), str) and len(value[key]) <= _MAX_VALUE}


class PageSettings:
    def __init__(self, path: str | Path):
        self.path = Path(path)
        self.lock = threading.Lock()
        # Only the window is told this address, so a browser on the same server keeps its own settings.
        self.token = secrets.token_urlsafe(24)

    def load(self) -> dict:
        try:
            return clean_values(json.loads(self.path.read_text(encoding="utf-8")))
        except (OSError, ValueError):
            return {}

    def update(self, changes) -> bool:
        with self.lock:
            values = {**self.load(), **clean_values(changes)}
            try:
                self.path.parent.mkdir(parents=True, exist_ok=True)
                temp_path = self.path.with_suffix(".tmp")
                temp_path.write_text(json.dumps(values), encoding="utf-8")
                os.replace(temp_path, self.path)
                return True
            except OSError:
                return False  # The setting still works until the window closes.

    def script(self) -> str:
        """The tag web/desktop_settings.js reads. "<" is escaped so no value can end the tag."""
        data = json.dumps({"keys": KEYS, "values": self.load()}).replace("<", "\\u003c")
        return f"<script>window.musicDeskSavedSettings = {data};</script>"

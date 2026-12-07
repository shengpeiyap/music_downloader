"""Optional local speech-to-text lyric fallback, for when LRCLIB has nothing.

``faster_whisper`` (and its ctranslate2 runtime) is a heavy dependency, so it is imported only
inside ``transcribe_to_lrc`` — importing this module, and therefore ``app.py``, must stay cheap
even on installs where the package isn't present or the model hasn't been downloaded yet.
"""
from __future__ import annotations

import threading


class TranscribeService:
    """Transcribe a local audio file into LRC lyrics with a small local Whisper model."""

    def __init__(self, services):
        self.services = services
        self._model = None
        self._lock = threading.Lock()

    def _load_model(self):
        if self._model is not None:
            return self._model
        try:
            from faster_whisper import WhisperModel
        except ImportError as exc:
            raise ValueError("AI 歌词转写功能不可用（缺少依赖）。") from exc
        try:
            self._model = WhisperModel("small", device="cpu", compute_type="int8")
        except Exception as exc:
            self._model = None
            raise ValueError(f"AI 歌词转写失败：{' '.join(str(exc).split())[:200]}") from exc
        return self._model

    def transcribe_to_lrc(self, path) -> str:
        """Run local speech recognition on ``path`` and return LRC-formatted lyrics.

        The model (``small``, ~500MB) downloads on first use, so the very first call needs
        internet access and can take a while; later calls reuse the cached model files and the
        loaded instance. ``small`` is picked over ``tiny`` because ``tiny`` hallucinated badly on
        sung (not spoken) Japanese lyrics in real-world testing.
        """
        with self._lock:
            model = self._load_model()
            try:
                segments, _info = model.transcribe(str(path))
                lines = []
                for segment in segments:
                    text = str(segment.text or "").strip()
                    if not text:
                        continue
                    centiseconds = round(segment.start * 100)
                    minutes, remainder = divmod(centiseconds, 6000)
                    lines.append(f"[{minutes:02d}:{remainder // 100:02d}.{remainder % 100:02d}]{text}")
            except Exception as exc:
                raise ValueError(f"AI 歌词转写失败：{' '.join(str(exc).split())[:200]}") from exc
        if not lines:
            raise ValueError("未能从音频中识别出歌词，请确认音频包含人声。")
        return "\n".join(lines)

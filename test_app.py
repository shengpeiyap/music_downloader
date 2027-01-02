import os
import re
import unittest
import unittest.mock
import json
import os
import sys
import io
import subprocess
import wave
import http.client
import socket
import threading
import struct
from types import SimpleNamespace
from unittest.mock import MagicMock, patch
from PIL import Image

from app import Handler, MUSICDESK_API_CAPABILITIES, MUSICDESK_API_VERSION, acquire_custom_audio_source, build_audio_trim_args, build_conversion_args, build_download_query, create_musicdesk_server, crop_yt_padding_smart, fetch_lrc_lyrics, fetch_media_stream, fetch_spotify_embed_html, fetch_spotify_oembed, fetch_with_ytdlp, fetch_youtube_rich_metadata, find_executable, find_ffmpeg, get_ytdlp_js_runtime_args, is_api_authorized, is_loopback_address, load_music_tag, lookup_metadata, lookup_metadata_by_keyword, lookup_musicbrainz_metadata, make_tag_export_filename, multipart_fields, multipart_text, normalize_lyrics, parse_lrc_timestamps, parse_metadata_search_query, parse_share_url, process_and_export_media, read_music_metadata, search_ytdlp_metadata, shift_lrc_timestamps, validate_download_source, validate_thumbnail_url
import app
import time
from desktop import floating_lyrics, page_settings
from desktop_media import DesktopMediaBridge
from desktop import discord_presence
import tempfile
import urllib.request
from pathlib import Path
from contextlib import redirect_stdout
from io import StringIO
from launcher import create_native_window, enable_file_downloads, main as launcher_main
import launcher
from package_portable import create_portable_archive

# The page is being split from index.html into web/*.js and web/*.css. Tests read the page
# together with every local script and stylesheet it loads, so moved code stays visible.
sys.path.insert(0, str(Path(__file__).parent / "tools"))
from page_assets import local_assets, page_source  # noqa: E402


class FfmpegResolutionTests(unittest.TestCase):
    def test_real_conversion_ignores_embedded_mp3_cover_stream(self):
        ffmpeg = find_ffmpeg()
        if not ffmpeg:
            self.skipTest("FFmpeg is not installed")
        from mutagen.id3 import APIC, ID3

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            wav_path = root / "source.wav"
            with wave.open(str(wav_path), "wb") as audio:
                audio.setnchannels(1)
                audio.setsampwidth(2)
                audio.setframerate(8000)
                audio.writeframes(b"\x00\x00" * 1600)
            mp3_path = root / "with-cover.mp3"
            proc = subprocess.run([ffmpeg, "-nostdin", "-v", "error", "-i", str(wav_path), "-y", str(mp3_path)], capture_output=True, timeout=30)
            if proc.returncode:
                self.skipTest("Bundled FFmpeg lacks an MP3 encoder")
            cover_buffer = io.BytesIO()
            Image.new("RGB", (4, 4), (20, 80, 160)).save(cover_buffer, format="JPEG")
            tags = ID3()
            tags.add(APIC(encoding=3, mime="image/jpeg", type=3, desc="Cover", data=cover_buffer.getvalue()))
            tags.save(mp3_path, v2_version=3)
            m4a_path = root / "converted.m4a"
            converted = subprocess.run(build_conversion_args(ffmpeg, mp3_path, m4a_path), capture_output=True, timeout=30)
            self.assertEqual(converted.returncode, 0, converted.stderr.decode("utf-8", errors="replace"))
            self.assertTrue(m4a_path.is_file())
            self.assertGreater(m4a_path.stat().st_size, 0)

    def test_custom_packaging_trim_arguments_and_lrc_offset(self):
        args = build_audio_trim_args("in.mp3", "out.mp3", 2.25, 10.0)
        self.assertEqual(args, ["-nostdin", "-v", "error", "-y", "-ss", "2.250", "-i", "in.mp3", "-t", "7.750", "-map", "0:a:0", "-vn", "out.mp3"])
        self.assertEqual(build_audio_trim_args("in.mp3", "out.mp3", 0, 0)[4:], ["-i", "in.mp3", "-map", "0:a:0", "-vn", "out.mp3"])
        self.assertEqual(build_conversion_args("ffmpeg", "in.mp3", "out.m4a"), ["ffmpeg", "-nostdin", "-v", "error", "-i", "in.mp3", "-map", "0:a:0", "-vn", "-y", "out.m4a"])
        with self.assertRaises(ValueError):
            build_audio_trim_args("in.mp3", "out.mp3", 4, 3)
        self.assertEqual(shift_lrc_timestamps("[00:01.00]removed\n[00:05.20]line\nplain", 2.25), "[00:02.95]line\nplain")
        self.assertEqual(shift_lrc_timestamps("[00:00.50]<00:01.00>pre<00:03.25>word", 1), "<00:00.00>pre<00:02.25>word")
        self.assertEqual(parse_lrc_timestamps("[00:00.50]line\n[00:02.5]plain\n[00:03.00]<00:03.10>hel<00:03.40>lo\n[00:04.00]"), [("line", 500), ("plain", 2500), ("hel", 3100), ("lo", 3400)])
        self.assertEqual(normalize_lyrics("WEBVTT\n\n00:00:01.250 --> 00:00:02.500\nHello <b>world</b>"), "[00:01.25]Hello world")
        self.assertEqual(normalize_lyrics("1\n00:00:02,120 --> 00:00:03,000\nSubtitle line", "srt"), "[00:02.12]Subtitle line")
        self.assertEqual(normalize_lyrics("[00:01.20]<00:01.20>word", "enhanced-lrc"), "[00:01.20]<00:01.20>word")

    def test_lyrics_normalization_does_not_destroy_non_subtitle_text(self):
        plain = "Walk this way\nA --> B\nC --> D"
        self.assertEqual(normalize_lyrics(plain), plain)
        self.assertEqual(normalize_lyrics("WEBVTT\n\nplain words"), "WEBVTT\nplain words")
        self.assertEqual(normalize_lyrics("", "srt"), "")
        for text, fmt in (("[00:01.00]Hello", "srt"), ("plain words", "vtt"), ("A --> B", "srt")):
            with self.subTest(text=text, fmt=fmt):
                with self.assertRaises(ValueError):
                    normalize_lyrics(text, fmt)

    def test_subtitle_cues_keep_numeric_text(self):
        self.assertEqual(
            normalize_lyrics("1\n00:00:01,000 --> 00:00:02,000\n1999\n\n2\n00:00:03,000 --> 00:00:04,000\n7"),
            "[00:01.00]1999\n[00:03.00]7",
        )
        self.assertEqual(
            normalize_lyrics("1\n00:00:01,000 --> 00:00:02,000\nfirst\n2\n00:00:03,000 --> 00:00:04,000\nsecond", "srt"),
            "[00:01.00]first\n[00:03.00]second",
        )

    def test_prefers_app_managed_ffmpeg(self):
        with patch.dict(sys.modules, {"imageio_ffmpeg": SimpleNamespace(get_ffmpeg_exe=lambda: sys.executable)}):
            with patch("app.shutil.which", return_value="system-ffmpeg"):
                self.assertEqual(find_ffmpeg(), sys.executable)

    def test_falls_back_to_system_ffmpeg(self):
        with patch.dict(sys.modules, {"imageio_ffmpeg": None}):
            with patch("app.shutil.which", return_value="system-ffmpeg"):
                self.assertEqual(find_ffmpeg(), "system-ffmpeg")


class DiscordPresenceTests(unittest.TestCase):
    def test_presence_payload_is_bounded_and_contains_no_file_path(self):
        payload = discord_presence.clean_payload({
            "application_id": "123456789012345678", "title": "  Song  ", "artist": "Artist",
            "duration": 200.9, "position": 50.8, "playing": True, "path": "C:/private/song.mp3",
        })
        self.assertEqual(payload, {
            "application_id": "123456789012345678", "title": "Song", "artist": "Artist",
            "duration": 200, "position": 50, "playing": True, "has_track": True, "share_details": True,
        })

    def test_presence_rejects_invalid_application_id_and_unbounded_metadata(self):
        for app_id in ("123", "not-an-id", "123456789012345678901"):
            with self.subTest(app_id=app_id), self.assertRaises(ValueError):
                discord_presence.clean_payload({"application_id": app_id, "title": "Song", "artist": "Artist"})
        payload = discord_presence.clean_payload({
            "application_id": "123456789012345678", "title": "x" * 200, "artist": "y" * 200,
            "duration": 999999, "position": 999999, "playing": True,
        })
        self.assertEqual(len(payload["title"]), 128)
        self.assertEqual(len(payload["artist"]), 128)
        self.assertEqual(payload["duration"], 86400)
        self.assertEqual(payload["position"], 86400)

    def test_presence_timestamps_follow_playback_and_pause(self):
        payload = discord_presence.clean_payload({
            "application_id": "123456789012345678", "title": "Song", "artist": "Artist",
            "duration": 180, "position": 35, "playing": True,
        })
        self.assertEqual(discord_presence.build_presence_fields(payload, now=1000), {
            "details": "Song", "state": "Artist", "start": 965, "end": 1145,
        })
        payload["playing"] = False
        self.assertEqual(discord_presence.build_presence_fields(payload, now=1000), {
            "details": "Song", "state": "已暂停 · Artist",
        })

    def test_presence_can_hide_song_details_and_clear_when_nothing_is_playing(self):
        payload = discord_presence.clean_payload({
            "application_id": "123456789012345678", "title": "Song", "artist": "Artist",
            "duration": 180, "position": 35, "playing": True, "share_details": False,
        })
        self.assertEqual(discord_presence.build_presence_fields(payload, now=1000), {
            "start": 965, "end": 1145,
        })
        payload["has_track"] = False
        self.assertIsNone(discord_presence.build_presence_fields(payload, now=1000))

    def test_presence_rejects_invalid_song_detail_sharing_option(self):
        with self.assertRaises(ValueError):
            discord_presence.clean_payload({
                "application_id": "123456789012345678", "title": "Song", "artist": "Artist",
                "share_details": "false",
            })

    def test_presence_manager_updates_and_clears_on_its_worker(self):
        updated = threading.Event()
        cleared = threading.Event()
        calls = {}

        class FakePresence:
            def __init__(self, application_id): calls["application_id"] = application_id
            def connect(self): calls["connected"] = True
            def update(self, **activity): calls["activity"] = activity; updated.set()
            def clear(self): cleared.set()
            def close(self): calls["closed"] = True

        manager = discord_presence.DiscordPresenceManager()
        payload = discord_presence.clean_payload({
            "application_id": "123456789012345678", "title": "Song", "artist": "Artist",
            "duration": 100, "position": 10, "playing": True,
        })
        try:
            with patch.object(discord_presence, "DiscordIPCClient", FakePresence):
                manager.update(payload)
                self.assertTrue(updated.wait(2))
                self.assertEqual(calls["application_id"], payload["application_id"])
                self.assertEqual(calls["activity"]["details"], "Song")
                self.assertEqual(calls["activity"]["state"], "Artist")
                manager.update(None)
                self.assertTrue(cleared.wait(2))
        finally:
            manager.close()
        self.assertTrue(calls.get("closed"))

    def test_native_discord_rpc_frames_set_activity_and_uses_no_external_package(self):
        client = discord_presence.DiscordIPCClient("123456789012345678")
        client._handle = 1
        writes = []
        client._write = writes.append

        def respond(_timeout=3):
            frame = json.loads(writes[-1][8:].decode("utf-8"))
            return discord_presence.DiscordIPCClient.OP_FRAME, {"nonce": frame["nonce"], "data": {}}

        client._read_frame = respond
        client.update(details="Song", state="Artist", start=100, end=200)
        opcode, size = struct.unpack("<II", writes[0][:8])
        frame = json.loads(writes[0][8:8 + size].decode("utf-8"))
        activity = frame["args"]["activity"]
        self.assertEqual(opcode, discord_presence.DiscordIPCClient.OP_FRAME)
        self.assertEqual(activity["type"], 2)
        self.assertEqual(activity["details"], "Song")
        self.assertEqual(activity["timestamps"], {"start": 100, "end": 200})
        self.assertNotIn("name", activity)
        self.assertNotIn("from pypresence", Path(discord_presence.__file__).read_text(encoding="utf-8"))

    def test_native_discord_rpc_uses_waitnamedpipe_compatible_path(self):
        checked_paths = []
        def api_function(result):
            return lambda *args: result
        wait_pipe = api_function(True)
        wait_pipe.side_effect = None
        def record_pipe(path, _timeout):
            checked_paths.append(path)
            return True
        api = SimpleNamespace(
            WaitNamedPipeW=record_pipe,
            CreateFileW=api_function(123),
            WriteFile=api_function(True),
            ReadFile=api_function(True),
            SetNamedPipeHandleState=api_function(True),
            CloseHandle=api_function(True),
        )
        client = discord_presence.DiscordIPCClient("123456789012345678")
        with patch.object(discord_presence.sys, "platform", "win32"), \
             patch.object(client, "_kernel32", return_value=api), \
             patch.object(client, "_write"), \
             patch.object(client, "_read_frame", return_value=(client.OP_FRAME, {"evt": "READY"})):
            client.connect()
            client.close()
        self.assertEqual(checked_paths, [r"\\.\pipe\discord-ipc-0"])
    def test_desktop_presence_http_route_validates_and_clears(self):
        class FakeManager:
            def __init__(self): self.updates = []
            def update(self, payload):
                self.updates.append(payload)
                return {"connected": False, "message": "queued"}

        manager = FakeManager()
        token = "pairing-token-for-discord-route-test-123456"
        server = create_musicdesk_server("127.0.0.1", 0, api_token=token)
        server.lan_mode = True
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            with patch.object(discord_presence, "get_manager", return_value=manager), \
                 patch.object(discord_presence, "get_status", return_value={"connected": False, "message": "queued"}):
                connection = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
                body = json.dumps({"enabled": True, "application_id": "123456789012345678", "title": "Song", "artist": "Artist", "duration": 100, "position": 12, "playing": True})
                connection.request("POST", "/api/discord/presence", body=body, headers={"Content-Type": "application/json"})
                response = connection.getresponse()
                self.assertEqual(response.status, 202)
                self.assertTrue(json.loads(response.read())["ok"])
                self.assertEqual(manager.updates[-1]["title"], "Song")

                connection.request("POST", "/api/discord/presence", body='{"enabled":true,"application_id":"bad"}', headers={"Content-Type": "application/json"})
                response = connection.getresponse()
                self.assertEqual(response.status, 400)
                response.read()

                connection.request("POST", "/api/discord/presence", body='{"enabled":false}', headers={"Content-Type": "application/json"})
                response = connection.getresponse()
                self.assertEqual(response.status, 200)
                self.assertIsNone(manager.updates[-1])

                connection.request("GET", "/api/discord/status")
                response = connection.getresponse()
                self.assertEqual(response.status, 200)
                self.assertFalse(json.loads(response.read())["connected"])

                with patch("app.is_loopback_address", return_value=False):
                    connection.request("GET", "/api/discord/status")
                    response = connection.getresponse()
                    self.assertEqual(response.status, 401)
                    response.read()

                    connection.request("GET", "/api/discord/status", headers={"Authorization": f"Bearer {token}"})
                    response = connection.getresponse()
                    self.assertEqual(response.status, 200)
                    response.read()

                    connection.request("POST", "/api/discord/presence", body='{"enabled":false}', headers={"Content-Type": "application/json"})
                    response = connection.getresponse()
                    self.assertEqual(response.status, 401)
                    response.read()

                    connection.request("POST", "/api/discord/presence", body='{"enabled":false}', headers={"Content-Type": "application/json", "Authorization": f"Bearer {token}"})
                    response = connection.getresponse()
                    self.assertEqual(response.status, 200)
                    response.read()
                self.assertEqual(len(manager.updates), 3)
                connection.close()
        finally:
            server.shutdown()
            server.server_close()
            worker.join(timeout=3)

    def test_discord_status_controls_are_desktop_only_and_opt_in(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn('id="discordPresenceToggle"', page)
        self.assertIn('id="discordDetailsToggle"', page)
        self.assertNotIn('id="discordApplicationId"', page)
        player = page_source(Path(__file__).parent / 'web' / 'player.js')
        self.assertIn("1573350042746626168", player)
        self.assertIn("musicdesk-discord-presence", page)
        self.assertIn("musicdesk-discord-share-details", page)
        self.assertIn("Discord Rich Presence", page)
        self.assertIn("discord_presence", page)
        self.assertIn("Artist - Title", page)


class SaveToLibraryTests(unittest.TestCase):
    """The native window's downloads go to a folder and into the library, not through the browser."""

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.folder = self.root / "MusicDesk"
        self.server = app.create_musicdesk_server("127.0.0.1", 0)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def open_window(self):
        bridge = DesktopMediaBridge(self.server, self.root / "state" / "playback-state.json")
        bridge._save_folder.choose(self.folder)
        bridge._window = MagicMock()
        return bridge

    def post(self, path, payload):
        connection = http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=10)
        self.addCleanup(connection.close)
        connection.request("POST", path, body=json.dumps(payload), headers={"Content-Type": "application/json"})
        response = connection.getresponse()
        return response.status, json.loads(response.read())

    def download(self, **extra):
        def export(source_path, meta_info, output_dir, export_format, **_):
            Path(output_dir).mkdir(parents=True, exist_ok=True)
            target = Path(output_dir) / f"{meta_info['artist']} - {meta_info['title']}.{export_format}"
            target.write_bytes(b"audio")
            return target

        payload = {"url": "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "title": "Song", "artist": "Singer",
                   "lookup_lyrics": True, "save_to_library": True, **extra}
        with patch.object(app, "fetch_media_stream", return_value=(self.root / "source.webm", "https://youtu.be/x")), \
             patch.object(app, "find_lyrics_for_audio", return_value={"lyrics": "[00:01.00]La", "provider": "LRCLIB"}), \
             patch.object(app, "process_and_export_media", side_effect=export):
            return self.post("/api/download", payload)

    def test_a_song_is_saved_and_can_be_played_at_once(self):
        self.open_window()
        status, body = self.download(download_lrc=True)
        self.assertEqual(status, 200, body)
        song = self.folder / "Singer - Song.mp3"
        self.assertEqual(song.read_bytes(), b"audio")
        self.assertIn("La", song.with_suffix(".lrc").read_text(encoding="utf-8-sig"))
        self.assertEqual(Path(body["saved"]["path"]), song.resolve())
        self.assertEqual(body["saved"]["folderPath"], "MusicDesk")
        self.assertEqual((body["lyrics_source"], body["sidecar_missing"]), ("LRCLIB", False))
        connection = http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=10)
        self.addCleanup(connection.close)
        connection.request("GET", body["saved"]["url"])
        self.assertEqual(connection.getresponse().read(), b"audio")
        # The same song again must not replace a file the user may have edited.
        self.assertTrue(self.download()[1]["saved"]["name"].endswith("(1).mp3"))

    def test_only_the_native_window_can_save_to_the_library(self):
        status, body = self.download()
        self.assertEqual(status, 400)
        self.assertIn("独立窗口", body["error"])
        self.open_window()
        with patch.object(app, "is_loopback_address", return_value=False):
            self.assertNotEqual(self.download()[0], 200)
        self.assertEqual(list(self.folder.iterdir()), [])

    def test_a_list_is_saved_song_by_song_and_announced(self):
        bridge = self.open_window()

        def process(track, options, dest_dir):
            target = dest_dir / f"{track['title']}.mp3"
            target.write_bytes(b"audio")
            return target

        tracks = [{"id": f"dQw4w9WgXc{i}", "title": f"Song {i}", "artist": "Singer"} for i in range(2)]
        with patch.object(app, "process_batch_track", side_effect=process):
            status, body = self.post("/api/batch", {"tracks": tracks, "preferred_engine": "ytdlp", "save_to_library": True})
            self.assertEqual(status, 200, body)
            job = self.server.batch_manager.get(body["job_id"])
            for _ in range(200):
                if job.finished:
                    break
                time.sleep(0.02)
        snapshot = job.snapshot()
        self.assertEqual((snapshot["succeeded"], snapshot["saved"], snapshot["ready"]), (2, True, False))
        self.assertEqual(sorted(p.name for p in self.folder.iterdir()), ["Song 0.mp3", "Song 1.mp3"])
        calls = [call.args[0] for call in bridge._window.evaluate_js.call_args_list]
        self.assertEqual(len(calls), 2)
        self.assertTrue(all(call.startswith("window.onLibrarySongSaved({") for call in calls))
        job.cleanup()
        self.assertEqual(len(list(self.folder.iterdir())), 2, "forgetting the job keeps the songs")

    def test_save_folder_remembers_the_choice_and_finds_saved_songs(self):
        from desktop.save_folder import SaveFolder

        with patch("desktop.save_folder.music_folder", return_value=self.root / "Music"):
            saver = SaveFolder(self.root / "save-folder.json")
            self.assertEqual(saver.path, self.root / "Music" / "MusicDesk")
            self.assertFalse(saver.path.exists(), "nothing is created before the first download")
            self.assertEqual(saver.find_saved([{"title": "A", "artist": "B"}]), [])
            saver.choose(self.folder)
            self.assertEqual(SaveFolder(self.root / "save-folder.json").path, self.folder)
            (self.root / "save-folder.json").write_text("[]", encoding="utf-8")
            self.assertEqual(saver.path, self.root / "Music" / "MusicDesk")
            saver.choose(self.folder)
        (self.folder / "Singer - What_.flac").write_bytes(b"x")
        (self.folder / "Singer - Notes.txt").write_bytes(b"x")
        entries = [{"title": "Other", "artist": "Singer"}, {"title": "what?", "artist": "Singer"},
                   {"title": "Notes", "artist": "Singer"}, "junk"]
        self.assertEqual(saver.find_saved(entries), [1])
        blocker = self.root / "file"
        blocker.write_bytes(b"x")
        with self.assertRaisesRegex(ValueError, "保存位置"):
            saver.choose(blocker / "folder")
        self.assertEqual(saver.path, self.folder, "a folder that cannot be used is not kept")


class DesktopLauncherTests(unittest.TestCase):
    def test_server_lets_every_file_of_the_page_wait_for_its_turn(self):
        from app import MusicDeskServer
        self.assertGreaterEqual(MusicDeskServer.request_queue_size, 2 * len(local_assets()))

    def test_launcher_rejects_unprotected_lan_and_uses_shared_server_factory(self):
        with patch("sys.argv", ["MusicDesk", "--lan"]), self.assertRaises(SystemExit):
            launcher_main()

        fake_server = MagicMock()
        fake_server.server_port = 8765
        with patch("sys.argv", ["MusicDesk", "--browser", "--lan", "--token", "pairing-token-long-enough-for-tests"]), \
             patch.object(launcher, "create_musicdesk_server", return_value=fake_server) as factory, \
             patch.object(launcher.threading, "Thread") as thread, \
             patch.object(launcher, "_show_browser_mode"):
            launcher_main()
        factory.assert_called_once_with("0.0.0.0", 0, "pairing-token-long-enough-for-tests")
        thread.assert_called_once()

    def test_enables_native_file_downloads(self):
        webview_module = SimpleNamespace(settings={})
        enable_file_downloads(webview_module)
        self.assertTrue(webview_module.settings["ALLOW_DOWNLOADS"])

    def test_native_window_uses_supported_pywebview_arguments(self):
        captured = {}

        def create_window(title, url, width, height, min_size, background_color):
            captured.update(locals())
            return "window"

        webview_module = SimpleNamespace(create_window=create_window)
        result = create_native_window(webview_module, "http://127.0.0.1:8765")

        self.assertEqual(result, "window")
        self.assertEqual(captured["title"], "MusicDesk")
        self.assertEqual(captured["url"], "http://127.0.0.1:8765")
        self.assertEqual(captured["min_size"], (800, 600))

    def test_native_window_exposes_desktop_file_picker_api(self):
        captured = {}
        bridge = object()
        webview_module = SimpleNamespace(create_window=lambda **kwargs: captured.update(kwargs) or "window")
        create_native_window(webview_module, "http://127.0.0.1:8765", bridge)
        self.assertIs(captured["js_api"], bridge)

    def test_desktop_media_bridge_registers_and_persists_selected_files(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            audio = root / "local.mp3"
            audio.write_bytes(b"ID3audio")
            state_path = root / "state.json"
            server = SimpleNamespace()
            bridge = DesktopMediaBridge(server, state_path)
            records = bridge._register_files([audio])
            self.assertEqual(records[0]["name"], "local.mp3")
            self.assertTrue(records[0]["url"].startswith("/api/local-audio/"))
            state = {"desktopFiles": [records[0]["path"]], "uri": records[0]["path"]}
            self.assertTrue(bridge.save_playback_state(json.dumps(state)))
            self.assertEqual(bridge.load_playback_state(), state)
            restored = bridge.restore_audio_files()
            self.assertEqual([item["path"] for item in restored], [str(audio.resolve())])

    def test_desktop_bridge_exposes_only_methods_to_the_page(self):
        # pywebview walks every public attribute; a public window sent it into endless recursion
        # and the page never got its API.
        with tempfile.TemporaryDirectory() as directory:
            bridge = DesktopMediaBridge(SimpleNamespace(), Path(directory) / "state.json")
            public = [name for name in vars(bridge) if not name.startswith("_")]
            self.assertNotIn("window", public)
            self.assertNotIn("floating_lyrics", public)
            self.assertNotIn("page_settings", public)
            self.assertEqual([name for name in vars(bridge.server) if "settings" in name], ["_page_settings"])
            bridge._window = SimpleNamespace(evaluate_js=unittest.mock.Mock())
            bridge._send_floating_lyrics_command("next")
            bridge._window.evaluate_js.assert_called_once_with('window.onFloatingLyricsCommand("next")')
        self.assertIn("desktop_api._window = window", (Path(__file__).parent / "launcher.py").read_text(encoding="utf-8"))

    def test_native_interface_texts_exist_in_both_languages(self):
        import xml.etree.ElementTree as xml
        main = Path("android/app/src/main")
        texts = {folder: {item.get("name"): item.text for item in xml.parse(main / "res" / folder / "strings.xml").getroot()}
                 for folder in ("values", "values-en")}
        self.assertEqual(texts["values"].keys(), texts["values-en"].keys())
        for name, english in texts["values-en"].items():
            self.assertNotRegex(english, r"[\u4e00-\u9fff]")
            self.assertEqual(re.findall(r"%\w", texts["values"][name]), re.findall(r"%\w", english), name)
        screens = "".join((main / "java/com/musicdesk/android" / name).read_text(encoding="utf-8")
                          for name in ("NativeShell.java", "LibraryScreen.java", "PlayerScreen.java", "QueuePanel.java",
                                       "LyricsPanel.java", "LyricsTiming.java", "SongLyrics.java", "SongDeleter.java", "Ui.java",
                                       "SettingsScreen.java", "FolderChooser.java", "AppUpdater.java", "UpdateFile.java",
                                       "Texts.java", "MusicPlaybackService.java", "PlaylistDialogs.java", "DragList.java"))
        self.assertNotRegex(screens, r"[\u4e00-\u9fff]")
        # These also report to the page, where i18n.js translates; their notifications use the same texts as here.
        downloads = (main / "java/com/musicdesk/android/DownloadService.java").read_text(encoding="utf-8")
        for shown in re.findall(r"setContent(?:Title|Text)\([^\n]*|setDescription\([^\n]*|new NotificationChannel\([^\n]*", downloads):
            self.assertNotRegex(shown, r"[\u4e00-\u9fff]")
        screens += downloads + "".join((main / "java/com/musicdesk/android" / name).read_text(encoding="utf-8")
                                       for name in ("MainActivity.java", "AndroidMusicBridge.java"))
        self.assertEqual(set(re.findall(r"R\.string\.(\w+)", screens)), set(texts["values"]))

    def test_a_song_file_is_only_deleted_after_a_confirmation(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        shell = (java / "NativeShell.java").read_text(encoding="utf-8")
        deleter = (java / "SongDeleter.java").read_text(encoding="utf-8")
        self.assertEqual(shell.count("deleter.delete("), 1)
        self.assertIn("R.string.delete, () -> deleter.delete(song))", shell)
        # Hiding several songs at once must never become deleting several files.
        bar = re.findall(r"addChoice\(R\.string\.\w+, shell::(\w+)\)", (java / "LibraryScreen.java").read_text(encoding="utf-8"))
        self.assertEqual(bar, ["playAll", "playNext", "addToPlaylist", "hide"])
        # Songs restored or folders chosen in the settings must show up in the native list at once.
        activity = (java / "MainActivity.java").read_text(encoding="utf-8")
        publish = activity[activity.index("void publishTrackChunks("):]
        self.assertIn("shell.loadSongs()", publish[:publish.index("int chunkSize")])
        # Scanning a folder again must also drop songs that only the phone's own list still has.
        scan = activity[activity.index("void scanFolderAsync("):]
        self.assertIn("scanPhoneMusic(library.visibleAddresses())", scan[:scan.index("\n    }\n")])
        # Another folder than the song's, or a folder instead of a file, is refused.
        self.assertIn("if (tree == null || !holds(tree, song))", deleter)
        self.assertIn("!type.equals(Document.MIME_TYPE_DIR) && DocumentsContract.deleteDocument(files, file)", deleter)
        # Emptying the queue leaves the library alone.
        clear = shell[shell.index("void clearQueue()"):shell.index("// ---- Hiding and deleting")]
        self.assertNotIn("LibraryStore", clear)

    def test_the_library_does_not_use_the_systems_fast_scroll_bar(self):
        # It takes every touch along the right edge, where each song has its menu button.
        screen = Path("android/app/src/main/java/com/musicdesk/android/LibraryScreen.java").read_text(encoding="utf-8")
        self.assertNotIn("setFastScrollEnabled", screen)
        self.assertIn("new ScrollThumb(ui, list)", screen)

    def test_the_native_interface_opens_as_it_was_left(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        activity = (java / "MainActivity.java").read_text(encoding="utf-8")
        self.assertIn("if (shell != null) state.putBundle(SAVED_PLACE, shell.save());", activity)
        self.assertIn("if (place != null) shell.restore(place);", activity)
        # Without this it would not close itself until the next song starts.
        self.assertIn('playbackActive = PlaybackStore.enabled(this) && PlaybackStore.lastState(this).contains(', activity)
        # Closing itself to save memory must not finish(): Android then forgets the saved place.
        closing = activity[activity.index("private void closePageIfUnneeded()"):]
        closing = closing[:closing.index("\n    }\n")]
        self.assertLess(closing.index("else if (shell != null && openScreens == 1) {"), closing.index("finish();"))
        self.assertIn("android.os.Process.killProcess", closing)
        # The songs are only announced as "being read" after this, and a restored artist needs that.
        self.assertLess(activity.index("refreshLibrary(true);"), activity.index("shell.restore(place)"))
        saved, restored = (set(re.findall(r'place\.%s\w+\("([\w-]+)"' % way, "".join(
            (java / name).read_text(encoding="utf-8") for name in ("NativeShell.java", "LibraryScreen.java")))) for way in ("put", "get"))
        self.assertEqual(saved, restored)
        # Before its folders are listed, the settings page is too short to scroll there.
        settings = (java / "SettingsScreen.java").read_text(encoding="utf-8")
        self.assertLess(settings.index("for (Folder folder : chosen)"), settings.index("view.scrollTo(0, place)"))
        # A second interface on top of the first one would hide the place that was restored.
        manifest = Path("android/app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:launchMode="singleTop"', manifest)

    def test_native_settings_replace_exactly_those_of_the_page(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        screen = (java / "SettingsScreen.java").read_text(encoding="utf-8")
        shell = (java / "NativeShell.java").read_text(encoding="utf-8")
        html = Path("index.html").read_text(encoding="utf-8")
        cards = re.findall(r'<section ([^>]*settings-card[^>]*)>(.*?)</section>', html, re.S)
        hidden = " ".join(body for head, body in cards if "native-setting" in head)
        shown = " ".join(body for head, body in cards if "native-setting" not in head)
        for field in ("languageSelect", "bilingualLyricsToggle", "eqBands", "ringingRule", "nativeInterfaceToggle", "checkUpdatesBtn", "musicScanRow"):
            self.assertIn(f'id="{field}"', hidden)
        # Nothing may become unreachable: what has no native screen stays in the page.
        self.assertIn("androidApiConnectCard", " ".join(head for head, _ in cards if "native-setting" not in head))
        self.assertNotIn('id="languageSelect"', shown)
        self.assertIn("shell::openPageSettings", screen)
        # Switching the scan off must leave a visible way to switch it on, with the same folders.
        self.assertIn("scan = toggle(box, R.string.auto_scan", screen)
        self.assertIn("shell.choosePhoneFolders(Collections.emptyMap())", screen)
        # A page that is already loaded keeps its own copy of these, and must not write an old one back.
        for field in ("languageSelect", "bilingualLyricsToggle"):
            self.assertIn(f'tellPage("{field}"', shell)
        self.assertIn("if (nativePlayer && !inNativeShell)", Path("web/equalizer.js").read_text(encoding="utf-8"))
        self.assertIn("if (nativePlayer && !inNativeShell)", Path("web/native_player.js").read_text(encoding="utf-8"))

    def test_lyrics_are_only_read_while_they_are_shown(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        shell = (java / "NativeShell.java").read_text(encoding="utf-8")
        self.assertEqual(shell.count("lyrics.read("), 1)
        show = shell[shell.index("private void showLyrics()"):]
        self.assertLess(show.index("if (!lyricsOpen || !playerOpen || !loaded || uri.isEmpty()) return;"), show.index("lyrics.read("))
        # A slow answer about the song before must not appear under the new one.
        reader = (java / "SongLyrics.java").read_text(encoding="utf-8")
        self.assertIn("if (key.equals(wanted)) listener.onLyrics(found);", reader)
        self.assertIn("finally { copy.delete(); }", reader)

    def test_an_empty_place_in_the_native_player_is_no_button(self):
        # Pressing a clickable parent presses the progress bar too, whose dot then jumps.
        player = Path("android/app/src/main/java/com/musicdesk/android/PlayerScreen.java").read_text(encoding="utf-8")
        self.assertNotIn("view.setClickable(true)", player)
        # Two keys on each side keep the play button in the middle.
        keys = player[player.index("LinearLayout keys ="):player.index("lower.addView(keys")]
        before, after = keys.split("keys.addView(play")
        self.assertEqual((before.count("addKey(keys"), after.count("addKey(keys")), (2, 2))

    def test_native_interface_is_offered_in_every_build_but_off_at_first(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        shell = (java / "NativeShell.java").read_text(encoding="utf-8")
        self.assertIn("return PlaybackStore.enabled(context);", shell)
        self.assertNotIn("BuildConfig.DEBUG", shell)
        self.assertIn(".getBoolean(PREF_ON, false)", shell)
        # A crash while it opens must not lock the user out: the next start uses the old interface.
        activity = (java / "MainActivity.java").read_text(encoding="utf-8")
        self.assertIn("NativeShell.enabled(this) && NativeShell.opening(this)", activity)
        self.assertIn("NativeShell.opened(getApplicationContext())", activity)
        self.assertIn("putBoolean(PREF_ON, false).remove(PREF_ATTEMPTS).commit()", shell)
        # Being built twice within a second (text size, dark mode) is no crash, and one early end is not enough.
        stop = activity[activity.index("void onStop()"):activity.index("private void closePageIfUnneeded")]
        self.assertIn("if (shell != null) NativeShell.opened(getApplicationContext());", stop)
        self.assertIn("before >= ATTEMPTS", shell)
        # Listening to music must not load the page.
        self.assertEqual(shell.count("host.createPage()"), 1)
        self.assertEqual((java / "MainActivity.java").read_text(encoding="utf-8").count("createPage()"), 2)

    def test_phone_player_page_cannot_overlap_on_short_screens(self):
        # With min-height:0 the cover ran over the tabs and the title over the buttons.
        styles = Path("web/styles.css").read_text(encoding="utf-8")
        self.assertIn("body.android-app #playerSongPanel{flex:1 0 auto}", styles)
        cover = styles.split("body.android-app .now-playing-cover{", 1)[1].split("}", 1)[0]
        self.assertTrue(cover.startswith("flex:1 1 0;"), cover)
        self.assertIn("min-height:96px", cover)

    def test_screen_heights_have_a_form_that_older_web_engines_know(self):
        # Before Chrome 108 a rule with dvh is dropped; without the page height nothing could be scrolled.
        styles = Path("web/styles.css").read_text(encoding="utf-8")
        found = re.findall(r"[{;\n]\s*([a-z-]+:[^;{}]*dvh[^;{}]*)", styles)
        self.assertGreater(len(found), 5)
        for rule in found:
            self.assertIn(rule.replace("dvh", "vh") + ";" + rule, styles)

    def test_native_interface_says_what_is_going_on(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        self.assertIn("playback.playing() ? R.string.now_playing : R.string.paused", (java / "PlayerScreen.java").read_text(encoding="utf-8"))
        self.assertIn("sliding.setHorizontalFadingEdgeEnabled(true);", (java / "LibraryScreen.java").read_text(encoding="utf-8"))

    def test_settings_switches_all_look_the_same(self):
        rows = [line for line in Path("index.html").read_text(encoding="utf-8").splitlines()
                if "settings-row" in line and 'type="checkbox"' in line]
        self.assertGreater(len(rows), 3)
        for row in rows:
            self.assertIn('class="switch"', row)

    def test_native_interface_works_with_large_text_and_a_screen_reader(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        self.assertEqual((java / "SettingsScreen.java").read_text(encoding="utf-8").count(", wideEnough("), 2)
        queue = (java / "QueuePanel.java").read_text(encoding="utf-8")
        self.assertIn("view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);", queue)

    def test_native_interface_does_not_open_the_keyboard_by_itself(self):
        shell = Path("android/app/src/main/java/com/musicdesk/android/NativeShell.java").read_text(encoding="utf-8")
        self.assertIn("root.setFocusableInTouchMode(true);", shell)
        self.assertIn("root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);", shell)

    def test_page_settings_survive_a_restart_without_the_pairing_token(self):
        with tempfile.TemporaryDirectory() as directory:
            state_path = Path(directory) / "MusicDesk" / "state.json"
            bridge = DesktopMediaBridge(SimpleNamespace(), state_path)
            self.assertTrue(bridge.save_page_settings({
                "musicdesk-language": "en", "musicdesk-api-config": '{"token":"secret"}',
                "musicdesk-eq": 5, "musicdesk-favorites": "x" * 1_000_001, "other": "x"}))
            # A second window that started earlier must not undo what the first one saved.
            self.assertTrue(DesktopMediaBridge(SimpleNamespace(), state_path).save_page_settings(
                {"musicdesk-bilingual-lyrics": "0"}))
            path = state_path.with_name("page-settings.json")
            self.assertNotIn("secret", path.read_text(encoding="utf-8"))
            self.assertEqual(page_settings.PageSettings(path).load(),
                             {"musicdesk-language": "en", "musicdesk-bilingual-lyrics": "0"})
            for damaged in (b"{", b"[]", b"\xff\xfe"):
                path.write_bytes(damaged)
                self.assertEqual(page_settings.PageSettings(path).load(), {})
            with patch.object(page_settings.os, "replace", side_effect=OSError):
                self.assertFalse(bridge.save_page_settings({"musicdesk-language": "en"}))

    def test_page_settings_cover_every_key_the_page_stores(self):
        # A new setting must be listed, or named here as one that is deliberately left out.
        left_out = {
            "musicdesk-api-config",      # pairing token: never copied
            "musicdesk-playback-state",  # kept by save_playback_state()
            "musicdesk-interruptions",   # Android only
            "musicdesk-recent-days",     # Android only
            "musicdesk-unsaved-settings",  # Android only, see web/android_settings.js
            "musicdesk-file-access",     # name of an IndexedDB database
        }
        source = "".join(path.read_text(encoding="utf-8") for path in [launcher.ROOT / "i18n.js", *(launcher.ROOT / "web").glob("*.js")])
        used = set(re.findall(r"'(musicdesk-[a-z-]+)'", source))
        self.assertEqual(used - left_out, set(page_settings.KEYS))

    def test_only_the_native_window_gets_the_saved_settings(self):
        with tempfile.TemporaryDirectory() as directory:
            server = create_musicdesk_server("127.0.0.1", 0)
            bridge = DesktopMediaBridge(server, Path(directory) / "state.json")
            bridge.save_page_settings({"musicdesk-favorites": "</script><b>"})
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                def page(query):
                    with urllib.request.urlopen(f"http://127.0.0.1:{server.server_port}/{query}") as response:
                        return response.read().decode("utf-8")
                window = page(f"?window={bridge._page_settings.token}")
                self.assertLess(window.index("window.musicDeskSavedSettings ="), window.index("web/desktop_settings.js"))
                self.assertIn(r"\u003c/script>\u003cb>", window)
                self.assertNotIn("</script><b>", window)
                for query in ("", "?window=", "?window=wrong", "index.html"):
                    self.assertNotIn("musicDeskSavedSettings", page(query))
            finally:
                server.shutdown()
                server.server_close()

    def test_floating_lyrics_settings_reject_bad_values(self):
        clean = floating_lyrics.clean_settings
        self.assertEqual(clean("nonsense"), floating_lyrics.DEFAULTS)
        bad = {"enabled": 1, "mode": "x", "color": "red; }", "size": True, "back": "9", "x": float("nan"), "y": 1e9, "extra": 1}
        self.assertEqual(clean(bad), floating_lyrics.DEFAULTS)
        good = clean({"enabled": True, "size": 999, "back": -5, "color": "#FFFFFF", "mode": "next", "x": -300, "y": 40})
        self.assertEqual((good["size"], good["back"], good["color"], good["mode"], good["x"]), (48, 0, "#FFFFFF", "next", -300))

    def test_floating_lyrics_stay_reachable_on_screen(self):
        screen = (0, 0, 1920, 1080)
        self.assertEqual(floating_lyrics.keep_on_screen(960, 900, 1000, 100, screen), (460, 900))
        self.assertEqual(floating_lyrics.keep_on_screen(960, 1070, 1000, 150, screen), (460, 930))
        self.assertEqual(floating_lyrics.keep_on_screen(5000, -500, 1000, 100, screen), (1340, 0))

    def test_floating_lyrics_window_opens_only_when_needed(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "sub" / "floating.json"
            lyrics = floating_lyrics.FloatingLyrics(path, lambda command: None)
            window = unittest.mock.Mock()
            with patch.object(lyrics, "_open", return_value=window) as opened:
                lyrics.show("line", "")
                opened.assert_not_called()
                lyrics.update({"enabled": True})
                opened.assert_not_called()
                lyrics.show("a" * 9000, None, {"next": "Next"})
                lyrics.show("b", "c")
                opened.assert_called_once()
                self.assertEqual(len(window.show.call_args_list[0].args[0][0]), 500)
                self.assertEqual(window.show.call_args.args[0], ("b", "c"))
                self.assertEqual(window.show.call_args.args[1]["next"], "Next")
                lyrics._moved(400, 200)
                lyrics.update({"enabled": False})
                window.close.assert_called_once()
            again = floating_lyrics.FloatingLyrics(path, lambda command: None)
            self.assertEqual((again.settings["enabled"], again.settings["x"]), (False, 400.0))

    def test_floating_lyrics_failure_is_reported_not_raised(self):
        with tempfile.TemporaryDirectory() as directory:
            bridge = DesktopMediaBridge(SimpleNamespace(), Path(directory) / "state.json")
            bridge.update_floating_lyrics({"enabled": True})
            with patch.object(bridge._floating_lyrics, "_open", side_effect=RuntimeError("no WPF")):
                self.assertEqual(bridge.show_floating_lyrics("a", "b"), "no WPF")

    def test_desktop_media_route_supports_audio_range_requests(self):
        with tempfile.TemporaryDirectory() as directory:
            audio = Path(directory) / "sample.mp3"
            audio.write_bytes(b"0123456789")
            server = create_musicdesk_server("127.0.0.1", 0)
            server.desktop_media_lock = threading.Lock()
            server.desktop_media_files = {"selected-token": audio}
            worker = threading.Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                connection = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
                connection.request("GET", "/api/local-audio/selected-token", headers={"Range": "bytes=2-5"})
                response = connection.getresponse()
                self.assertEqual(response.status, 206)
                self.assertEqual(response.read(), b"2345")
                self.assertEqual(response.getheader("Content-Range"), "bytes 2-5/10")
                connection.close()
                connection = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
                connection.request("GET", "/api/local-audio/selected-token", headers={"Range": "bytes=-3"})
                response = connection.getresponse()
                self.assertEqual(response.status, 206)
                self.assertEqual(response.read(), b"789")
                self.assertEqual(response.getheader("Content-Range"), "bytes 7-9/10")
                connection.close()
                with patch("app.read_music_metadata", return_value={"title": "sample"}):
                    connection = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
                    body = json.dumps({"local_audio_id": "selected-token"})
                    connection.request("POST", "/api/parse_local_tag", body=body, headers={"Content-Type": "application/json"})
                    response = connection.getresponse()
                    self.assertEqual(response.status, 200)
                    self.assertEqual(json.loads(response.read()), {"title": "sample"})
                    connection.close()
            finally:
                server.shutdown()
                server.server_close()
                worker.join(timeout=2)

    def test_release_builds_and_signing_keys_are_never_committed(self):
        # Release files live on GitHub Releases. The Android keystore sits beside them in
        # releases/ and must never reach this public repository.
        for path in ("releases/musicdesk-release.jks", "releases/MusicDesk-v9.9.9-windows-portable.zip",
                     "android/app/release/app-release.apk", "any/where/upload.keystore"):
            ignored = subprocess.run(["git", "check-ignore", "-q", path], cwd=Path(__file__).parent)
            self.assertEqual(ignored.returncode, 0, f"{path} should be ignored by .gitignore")
        tracked = subprocess.run(["git", "ls-files"], cwd=Path(__file__).parent,
                                 capture_output=True, text=True, check=True).stdout.splitlines()
        self.assertFalse([p for p in tracked if p.endswith((".jks", ".keystore", ".apk")) or p.startswith("releases/")])

    def test_portable_archive_keeps_app_relative_paths(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "MusicDesk"
            (package / "_internal").mkdir(parents=True)
            (package / "MusicDesk.exe").write_bytes(b"app")
            (package / "_internal" / "music_tag.py").write_bytes(b"dependency")
            (package / "_internal" / "default_song_img.png").write_bytes(b"placeholder")
            with patch("package_portable.shutil.which", return_value=None):
                archive_path = create_portable_archive(package, root / "package.zip")

            import zipfile
            with zipfile.ZipFile(archive_path) as archive:
                self.assertEqual(set(archive.namelist()), {
                    "MusicDesk.exe", "MusicDesk.exe.config", "LICENSE", "THIRD_PARTY_NOTICES.txt", "_internal/music_tag.py", "_internal/default_song_img.png"
                })
                self.assertIsNone(archive.testzip())
                config = archive.read("MusicDesk.exe.config")
            # .NET refuses libraries that carry Windows' mark for downloaded files unless this is switched on.
            import xml.etree.ElementTree as ElementTree
            setting = ElementTree.fromstring(config).find("runtime/loadFromRemoteSources")
            self.assertEqual(setting.get("enabled"), "true")

    def test_portable_archive_bundles_a_javascript_runtime(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "MusicDesk"
            package.mkdir()
            (package / "MusicDesk.exe").write_bytes(b"app")
            runtime = root / "deno.exe"
            runtime.write_bytes(b"runtime")
            with patch("package_portable.shutil.which", side_effect=lambda name: str(runtime) if name == "deno" else None):
                archive_path = create_portable_archive(package, root / "package.zip", require_js_runtime=True)

            import zipfile
            with zipfile.ZipFile(archive_path) as archive:
                self.assertIn("deno.exe", archive.namelist())
                self.assertEqual(archive.read("deno.exe"), b"runtime")

    def test_portable_release_requires_a_javascript_runtime(self):
        with tempfile.TemporaryDirectory() as directory, \
             patch("package_portable.shutil.which", return_value=None):
            package = Path(directory) / "MusicDesk"
            package.mkdir()
            (package / "MusicDesk.exe").write_bytes(b"app")
            with self.assertRaisesRegex(RuntimeError, "需要 Deno、Node.js 或 QuickJS"):
                create_portable_archive(package, Path(directory) / "package.zip", require_js_runtime=True)

    def test_portable_executable_defaults_to_native_webview_window(self):
        launcher = (Path(__file__).parent / "launcher.py").read_text(encoding="utf-8")
        self.assertIn('"--browser",\n        action="store_true"', launcher)
        self.assertIn('webview_module.create_window(', launcher)
        self.assertNotIn('icon=icon', launcher)
        browser_branch = launcher.split('if args.browser:', 1)[1].split('try:\n        import webview', 1)[0]
        self.assertIn('_show_browser_mode(url, shutdown)', browser_branch)


class LocalTagMetadataTests(unittest.TestCase):
    def test_youtube_rich_metadata_is_available_through_compatibility_entry(self):
        info = {"track": "Song", "artist": "Artist", "album": "Album", "upload_date": "20240102",
                "thumbnail": "https://img.example/cover.jpg"}
        with patch("app.find_executable", return_value=["yt-dlp"]), \
             patch("app.subprocess.run", return_value=SimpleNamespace(
                 returncode=0, stdout=json.dumps(info), stderr="")) as run:
            result = fetch_youtube_rich_metadata("https://www.youtube.com/watch?v=track")
        self.assertEqual(result, {"title": "Song", "artist": "Artist", "album": "Album", "year": "2024",
                                  "thumbnail": "https://img.example/cover.jpg"})
        self.assertIn("--dump-json", run.call_args.args[0])

    def test_download_formats_preview_and_lyrics_format_controls_exist_on_all_frontends(self):
        root = Path(__file__).parent
        for page_path in (root / "index.html", root / "android/app/src/main/assets/index.html"):
            page = page_source(page_path)
            for marker in ('id="downloadFormat"', 'id="downloadBitrate"', 'id="downloadSidecarLrc"', 'id="youtubePreviewBtn"', 'id="tagLyricsFormat"', 'id="tagTrackNumber"', 'id="tagDiscNumber"', 'id="tagGenre"', 'id="tagComposer"', "function youtubeVideoId(metadata)", "function updateYouTubePreview()"):
                self.assertIn(marker, page)
            self.assertIn("localStorage.setItem('musicdesk-download-settings'", page)
            self.assertIn("formData.append('lyrics_format'", page)

    def test_android_player_keeps_display_queue_stable_while_shuffling_play_order(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn('if (!playbackQueue.includes(localTracks[idx]))', page)
        self.assertIn('let playbackOrder = [];', page)
        self.assertIn('function updatePlaybackOrder(firstTrack = null)', page)
        self.assertIn('shuffleTracks(remaining)', page)
        self.assertIn('playbackOrder = first ? [first, ...remaining] : remaining;', page)
        self.assertIn('const tracks = indices.map(index => localTracks[index]).filter(Boolean);', page)
        self.assertIn("playbackQueue = order === 'shuffle' ? shuffleTracks(tracks) : tracks;", page)
        self.assertIn('updatePlaybackOrder(playbackQueue[0]);', page)
        play_all = page.split('function startPlayAll(order)', 1)[1].split('function getPlaybackOrder()', 1)[0]
        self.assertIn("order === 'shuffle' ? shuffleTracks(tracks) : tracks", play_all)
        self.assertNotIn('playbackMode =', play_all)
        self.assertIn('return tracks;', page.split('function shuffleTracks(tracks)', 1)[1].split("$('playAllSequentialBtn')", 1)[0])
        play_all_handler = page.split("$('playAllBtn').addEventListener('click'", 1)[1].split("});", 1)[0]
        self.assertNotIn('displayedTrackIndices.length) return', play_all_handler)
        self.assertIn('if (!localTracks.length) return;', play_all_handler)
        persistence = page.split('function persistAndroidPlayback(force = false)', 1)[1].split('function tryRestoreSavedPlayback()', 1)[0]
        self.assertNotIn('currentTrackIdx < 0', persistence)
        self.assertIn('wasPlaying: !!track && !player.paused', persistence)
        self.assertIn('function renderQueue()', page)
        queue_renderer = page.split('function renderQueue()', 1)[1].split('function openPlayAllChoice()', 1)[0]
        self.assertIn('const queue = shownQueue();', queue_renderer)
        self.assertIn('// Initialize the playback mode control immediately on every platform', page)
        # The playback-mode control is initialized at the end of player.js before the equalizer.
        player_script = Path("web/player.js").read_text(encoding="utf-8")
        self.assertIn("initSettings();\nsyncPlayerControls();", player_script)
        self.assertIn('PLAYBACK_MODE_ICONS', page)
        self.assertIn('let lastMediaSessionUpdate = 0;', page)
        self.assertNotIn('playbackQueue = playbackQueue.filter(track => track !== current)', page)

    def test_android_library_cache_zoom_sheet_and_media_session_hooks_exist(self):
        root = Path(__file__).parent
        activity = (root / "android/app/src/main/java/com/musicdesk/android/MainActivity.java").read_text(encoding="utf-8") + (root / "android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java").read_text(encoding="utf-8")
        service = (root / "android/app/src/main/java/com/musicdesk/android/MusicPlaybackService.java").read_text(encoding="utf-8")
        manifest = (root / "android/app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        page = page_source(root / "index.html")
        self.assertIn('settings.setSupportZoom(false)', activity)
        library = (root / "android/app/src/main/java/com/musicdesk/android/LibraryStore.java").read_text(encoding="utf-8")
        self.assertIn('musicdesk-library-index.json', library)
        self.assertIn('COLUMN_LAST_MODIFIED', library)
        self.assertIn('audioExecutor.execute', activity)
        self.assertIn('android:foregroundServiceType="mediaPlayback"', manifest)
        # Downloads belong to a service, so destroying the screen must not stop them.
        self.assertIn('android:name=".DownloadService"', manifest)
        self.assertIn('android:foregroundServiceType="dataSync"', manifest)
        for permission in ("FOREGROUND_SERVICE_DATA_SYNC", "WAKE_LOCK"):
            self.assertIn("android.permission." + permission, manifest)
        download_service = (root / "android/app/src/main/java/com/musicdesk/android/DownloadService.java").read_text(encoding="utf-8")
        self.assertIn("wakeLock.acquire(WAKE_LIMIT_MS)", download_service)  # never without a limit
        self.assertIn("public void onTimeout(int startId, int fgsType)", download_service)
        # A playlist goes on after Android ended the app, but not after the user cancelled it.
        self.assertIn("queue == null ? START_NOT_STICKY : START_STICKY", download_service)
        self.assertIn("intent == null && reviveBatch(this) && batchRunning()", download_service)
        # The result is noted as well: the app is often ended before the page could show it.
        self.assertIn("queue.finish(state.cancelled());\n        remember(this, queue, null);", download_service)
        self.assertIn("DownloadService.forgetFinishedBatch(this);", activity)
        self.assertIn("DownloadService.resumeBatch(this);", activity)
        self.assertIn("if (tracker(context).cancelled()) return;", download_service)
        self.assertEqual(download_service.count("tracker(context).cancel();\n        forget(context);")
                         + download_service.count("state.cancel();\n            forget(this);"), 2)
        # Half a song in the folder would look like a finished one, so it is noted before it is written.
        folder = (root / "android/app/src/main/java/com/musicdesk/android/BatchFolder.java").read_text(encoding="utf-8")
        self.assertEqual(folder.count("created.accept(target);\n            copy(context, song, target);"), 2)
        self.assertIn('android.permission.POST_NOTIFICATIONS', manifest)
        self.assertIn('setMediaSession(mediaSession.getSessionToken())', service)
        self.assertIn('onSkipToNext()', service)
        self.assertIn('playbackActive = false', activity)
        self.assertIn('window.onAndroidMediaCommand', page)
        self.assertIn('finishPlayAllTouch', page)
        self.assertIn('const restoredQueue = savedQueue.map(key => localTracks.find(track => localTrackKey(track) === key)).filter(Boolean);', page)
        self.assertIn('playbackQueue = Array.isArray(state.queue)', page)
        self.assertIn('protected void onPause()', activity)
        self.assertIn('window.persistAndroidPlayback && window.persistAndroidPlayback(true)', activity)

    def test_lyrics_reader_sends_only_fields_needed_for_lookup(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn(
            "JSON.stringify({title: currentMetadata.title, artist: currentMetadata.artist})",
            page,
        )

    def test_default_cover_is_display_only_and_never_used_as_embedded_cover(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn("const DEFAULT_COVER = 'default_song_img.png'", page)
        self.assertIn('img[src$="default_song_img.png"]{background:#f3f6f1;padding:12px}', page)
        self.assertIn("$('customCoverPreview').dataset.embeddedCover = d.cover || ''", page)
        self.assertTrue((Path(__file__).parent / "default_song_img.png").is_file())

    def test_custom_packaging_and_player_have_drag_drop_zones(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn('id="customAudioDrop"', page)
        self.assertIn('id="playlistDropZone"', page)
        self.assertIn('function setupDropZone(zone, onDrop)', page)
        self.assertIn('async function getDroppedFiles(dataTransfer)', page)
        self.assertIn('function addLocalAudioFiles(inputFiles, replace)', page)

    def test_custom_packaging_has_audio_trim_and_lyric_calibration_on_web_and_android(self):
        root = Path(__file__).parent
        for page_path in (root / "index.html", root / "android/app/src/main/assets/index.html"):
            page = page_source(page_path)
            for marker in ('id="customAudioPreview"', 'id="customTrimStart"', 'id="customTrimEnd"', 'id="customLyricsPreview"', 'id="customLyricsSetTime"', 'id="customLyricsTimingMode"', 'id="customLyricsMarkCurrent"', 'id="customLyricsUndoMark"', 'id="customLyricsFinishTiming"', "function parseCustomLrc(text)", "function markCurrentPlainLyric()", "function finishPlainLyricTiming()", 'id="helpBtn"', 'id="helpDialog"', "event.code === 'Space'", "event.key.toLowerCase() === 'k'", "event.key.toLowerCase() === 'm'", "event.key.toLowerCase() === 't'"):
                self.assertIn(marker, page)
            self.assertIn("formData.append('trim_start'", page)

    def test_local_player_has_removal_and_custom_transport_controls(self):
        page = page_source(Path(__file__).parent / "index.html")
        for control_id in (
            "previousTrackBtn", "togglePlaybackBtn", "nextTrackBtn", "playbackSeek",
            "currentTimeLabel", "durationLabel",
        ):
            self.assertIn(f'id="{control_id}"', page)
        self.assertIn("function removeLocalTrack(idx, moreToCome = false)", page)
        self.assertIn("URL.revokeObjectURL(removed.objectUrl)", page)

    def test_navigation_is_the_same_four_destinations_on_web_and_android(self):
        page = page_source(Path(__file__).parent / "index.html")
        nav = page[page.index('id="navTabs"'):page.index('id="statusChip"')]
        labels = re.findall(r'data-tab="(\w+)"[^>]*>.*?<span>([^<]+)</span>', nav)
        self.assertEqual(labels, [("online", "下载"), ("custom", "编辑"), ("local", "播放"), ("settings", "设置")])
        self.assertIn('aria-current', nav)
        self.assertNotIn("android-only-tab", nav)
        self.assertIn("body:not(.android-app) .android-setting{display:none!important}", page)
        self.assertIn("min-height:72px", page)

    def test_desktop_player_bar_is_empty_and_hidden_until_the_desktop_script_fills_it(self):
        html = (Path(__file__).parent / "index.html").read_text(encoding="utf-8")
        bar = html[html.index('id="playerBar"'):html.index('id="queueBackdrop"')]
        self.assertIn(" hidden>", bar[:80])
        self.assertNotIn("togglePlaybackBtn", bar)  # moved in, never duplicated
        self.assertEqual(html.count('id="togglePlaybackBtn"'), 1)
        # An empty list is only called empty once the last library had its chance to come back.
        self.assertIn('class="playlist-card is-empty is-loading"', html)
        # It moves controls that player.js has already set up.
        self.assertLess(html.index('src="web/player.js"'), html.index('src="web/desktop_shell.js"'))

    def test_errors_shown_to_users_drop_exception_class_prefixes(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn("function friendlyMessage(value)", page)
        self.assertNotIn("$('lookupStatus').textContent = err.message", page)
        self.assertNotIn("escapeHTML(err.message)", page)

    def test_mini_player_and_queue_live_outside_the_play_tab(self):
        page = page_source(Path(__file__).parent / "index.html")
        play_tab = page[page.index('id="tab-local"'):page.index('id="tab-settings"')]
        for element_id in ("androidMiniPlayer", "queueBackdrop"):
            self.assertNotIn(f'id="{element_id}"', play_tab)
            self.assertIn(f'id="{element_id}"', page)
        self.assertIn("function updateMiniPlayerVisibility()", page)
        self.assertIn("switchTab('local'); showAndroidLocalTab('player')", page)

    def test_download_settings_panel_keeps_one_source_of_truth_per_setting(self):
        page = page_source(Path(__file__).parent / "index.html")
        for element_id in ("enginePriority", "downloadFormat", "downloadBitrate", "downloadSidecarLrc",
                           "downloadSettingsPanel", "openDownloadSettings", "downloadSettingsBackdrop"):
            self.assertEqual(page.count(f'id="{element_id}"'), 1, element_id)
        # The chips are views over the selects, so the selects stay hidden but present.
        for select_id in ("enginePriority", "downloadFormat", "downloadBitrate"):
            self.assertRegex(page, rf'<select id="{select_id}"[^>]*hidden')
        self.assertIn("function downloadOptionNeedsComputer(", page)
        self.assertIn("(min-width:960px)", page)

    def test_editor_shows_common_fields_and_folds_the_rest(self):
        page = page_source(Path(__file__).parent / "index.html")
        form = page[page.index('id="customTagForm"'):page.index('id="customStatus"')]
        accordions = form.index('class="acc"')
        for common in ("tagTitle", "tagArtist", "tagAlbum", "tagYear"):
            self.assertLess(form.index(f'id="{common}"'), accordions, common)
        for folded in ("tagLyrics", "customAudioEditor", "tagTrackNumber", "tagDiscNumber", "tagGenre", "tagComposer", "tagAlbumArtist", "filenameAppend"):
            self.assertGreater(form.index(f'id="{folded}"'), accordions, folded)
        self.assertIn('id="saveTagBtn"', form[form.index('class="save-bar"'):])
        self.assertNotIn("(Title)", form)
        self.assertIn("$('trimDetails').hidden = false;", page)

    def test_first_run_guide_is_body_level_skippable_and_translated(self):
        html = page_source(Path("index.html"))
        i18n = open("i18n.js", encoding="utf-8").read()
        self.assertIn("musicdesk-guide-done", html)
        self.assertIn("navigator.webdriver", html)
        for text in ("下一步", "跳过", "开始使用", "用“添加”导入歌曲或文件夹，离线播放、收藏和排队。"):
            self.assertIn("'%s'" % text, i18n)

    def test_device_feedback_fixes_are_in_the_page(self):
        html = page_source(Path("index.html"))
        activity = open("android/app/src/main/java/com/musicdesk/android/MainActivity.java", encoding="utf-8").read() + open("android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java", encoding="utf-8").read()
        # standalone .lrc is locked (not silently forced on) while the phone is unpaired
        for needle in ("function sidecarLrcLocked()", "function syncSidecarLrcLock()", 'id="sidecarLrcNote"'):
            self.assertIn(needle, html)
        # sheets can be swiped down, and the keyboard gets the whole screen
        for needle in ("function enableSwipeDown(", "document.body.classList.add('typing')", "body.android-app.typing .nav-tabs{display:none}", "!onEdit"):
            self.assertIn(needle, html)
        # library covers are fetched lazily from the phone and cached on disk
        for needle in ("window.onAndroidArtwork", "AndroidMusic.loadArtwork"):
            self.assertIn(needle, html)
        self.assertIn("public void loadArtwork(String contentUri)", activity)
        self.assertIn("musicdesk-art", activity)

    def test_english_mode_copy_and_long_titles_do_not_break_layout(self):
        html = page_source(Path("index.html"))
        i18n = open("i18n.js", encoding="utf-8").read()
        # buttons may wrap and long titles break, so English copy cannot widen the page
        self.assertNotIn(".dl-btn{margin-top:0;white-space:nowrap", html)
        self.assertIn(".btn-group{display:flex;gap:8px;flex-wrap:wrap", html)
        self.assertIn(".result-info>div{min-width:0;overflow-wrap:anywhere}", html)
        # text placed in areas the page translator skips goes through translateUi / .ui-text
        self.assertIn("window.translateUi", i18n)
        self.assertIn("parent.closest('.ui-text')", i18n)
        for needle in ("const ui = text =>", "ui('暂无内嵌歌词')" if "ui('暂无内嵌歌词')" in html else "emptyMessage"):
            self.assertIn(needle, html)

    def test_editor_fills_more_info_fields_from_file_tags(self):
        html = page_source(Path("index.html"))
        self.assertIn("function fillTagExtras(tags)", html)
        self.assertEqual(html.count("fillTagExtras("), 4)  # definition + three file-read sites

    def test_library_has_single_add_menu_and_back_closes_overlays(self):
        html = page_source(Path("index.html"))
        self.assertIn('id="addMusicBtn"', html)
        menu = html[html.index('id="addMusicMenu"'):]
        menu = menu[:menu.index("</div>")]
        self.assertIn('id="selectDirBtn"', menu)
        self.assertIn('id="selectFilesBtn"', menu)
        close = html[html.index("function closeQueue()"):]
        close = close[:close.index("$('queueSheet').classList.remove")]
        for name in ("closeTrackMenu", "closePlayAllChoice", "closeDownloadSettings"):
            self.assertIn(name, close)

    def test_player_rows_use_a_menu_instead_of_loud_remove_buttons(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertNotIn('class="track-remove"', page)
        self.assertEqual(page.count('class="track-more"'), 2)
        self.assertIn("function openTrackMenu(index)", page)
        self.assertIn('id="trackMenuRemove"', page)
        # Controls are pinned after the song/lyrics panels, so they stay put when switching views.
        self.assertIn(".player-main-card .player-controls{order:3;margin:auto 0 0;flex:none}", page)

    def test_android_assets_are_synced_copies_of_the_shared_web_ui(self):
        root = Path(__file__).parent
        script = root / "tools" / "sync_android_assets.py"
        result = subprocess.run([sys.executable, str(script), "--check"], capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr or "run python tools/sync_android_assets.py")

    def test_android_webview_mvp_has_mobile_audio_picker_and_bundled_web_assets(self):
        root = Path(__file__).parent
        page = page_source(root / "index.html")
        android_page = page_source(root / "android/app/src/main/assets/index.html")
        activity = (root / "android/app/src/main/java/com/musicdesk/android/MainActivity.java").read_text(encoding="utf-8") + (root / "android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java").read_text(encoding="utf-8")
        gradle = (root / "android/app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('id="audioFilesInput"', page)
        self.assertIn("MusicDeskAndroid", page)
        self.assertIn("if (!window.jsmediatags)", page)
        self.assertIn("onShowFileChooser", activity)
        self.assertIn('webView.loadUrl("file:///android_asset/index.html")', activity)
        self.assertIn("compileSdk = 36", gradle)
        self.assertIn('id("com.chaquo.python")', gradle)
        # Dependabot does not see the Chaquopy pins, so the phone must not fall behind the desktop.
        version = lambda text: tuple(int(part) for part in text.split("."))
        phone = re.search(r'install\("yt-dlp==([\d.]+)"\)', gradle)
        desktop = re.search(r"(?m)^yt-dlp\[default\]>=([\d.]+)", (root / "requirements.txt").read_text(encoding="utf-8"))
        self.assertGreaterEqual(version(phone[1]), version(desktop[1]))
        self.assertRegex(gradle, r'install\("yt-dlp-ejs==[\d.]+"\)')
        self.assertIn("minSdk = 24", gradle)
        downloader = (root / "android/app/src/main/python/musicdesk_downloader.py").read_text(encoding="utf-8")
        self.assertIn("def extract_metadata(source: str)", downloader)
        self.assertIn("def download_audio(source: str, work_dir: str)", downloader)
        self.assertIn("def search_musicbrainz(query: str)", downloader)
        self.assertIn("def lookup_lyrics(title: str, artist: str = \"\", duration=0, source_title: str = \"\"", downloader)
        self.assertIn("lookup_lyrics: true", android_page)
        self.assertIn("AndroidMusic.searchMusicBrainz(query)", page)
        self.assertIn("AndroidMusic.lookupLyrics(title, artist || '')", page)
        self.assertIn("$('viewLrcBtn').disabled = false", page)
        self.assertIn("AndroidMusic.lookupWithYtDlp(source)", page)
        self.assertIn("AndroidMusic.downloadWithYtDlp(source, JSON.stringify(metadata || {}))", page)
        self.assertIn('id="androidApiConnectCard"', android_page)
        self.assertIn("function shouldProcessOnAndroid()", android_page)
        self.assertIn("解析、歌词、下载、转换和封装任务由电脑处理", android_page)
        self.assertEqual((root / "android/app/src/main/assets/default_song_img.png").read_bytes(), (root / "default_song_img.png").read_bytes())
        self.assertEqual((root / "android/app/src/main/assets/i18n.js").read_bytes(), (root / "i18n.js").read_bytes())
        self.assertIn('id="languageSelect"', page)
        self.assertNotIn('id="navMobileBtn"', page)
        for tab_name in ("online", "custom", "local", "settings"):
            self.assertIn(f'data-tab="{tab_name}"', page)
        self.assertIn('id="statusChip"', page)
        self.assertIn("musicdesk-language", (root / "i18n.js").read_text(encoding="utf-8"))
        self.assertIn("ACTION_OPEN_DOCUMENT_TREE", activity)
        library = (root / "android/app/src/main/java/com/musicdesk/android/LibraryStore.java").read_text(encoding="utf-8")
        self.assertIn("buildChildDocumentsUriUsingTree", library)
        self.assertIn('webView.addJavascriptInterface(new AndroidMusicBridge(this), "AndroidMusic")', activity)
        self.assertIn('webView.loadUrl("file:///android_asset/index.html")', activity)
        self.assertIn('window.onAndroidFolderPicked', page)
        self.assertIn('AndroidMusic.loadAudio(track.contentUri, idx)', page)
        self.assertIn('id="androidLibraryTab"', page)
        self.assertIn('id="androidNowPlayingTab"', page)
        self.assertIn('id="playlistCard"', page)
        self.assertIn('id="playerMainCard"', page)
        self.assertIn('.nav-tabs{position:fixed', page)
        self.assertIn('id="libraryFilterTabs"', page)
        self.assertIn('id="playerLyricsViewBtn"', page)
        self.assertIn('id="androidMiniPlayer"', page)
        self.assertIn('id="tab-settings"', page)
        self.assertIn('id="androidSettingsNav"', page)
        self.assertIn('function renderQueue()', page)
        self.assertIn('String readArtwork(Uri source)', activity)
        self.assertNotIn('track.put("cover"', activity)
        for bridge_method in ('getAppVersion()', 'getSavedFolders()', 'removeSavedFolder(String value)', 'rescanSavedFolder(String value)', 'hasNotificationPermission()', 'openNotificationSettings()', 'openAppSettings()', 'checkForUpdates()', 'openReleasePage(String value)'):
            self.assertIn(bridge_method, activity)
        for setting_id in ('androidSettingsFolders', 'notificationPermissionStatus', 'checkUpdatesBtn', 'openSettingsHelpBtn'):
            self.assertIn(f'id="{setting_id}"', page)

    def test_i18n_script_is_included_and_bundled_for_portable_build(self):
        root = Path(__file__).parent
        page = page_source(root / "index.html")
        build_script = (root / "build_windows.bat").read_text(encoding="utf-8")
        self.assertIn('<script src="i18n.js"></script>', page)
        self.assertIn('--add-data "i18n.js;."', build_script)
        self.assertIn("function updateMobileTabLabel(tabName)", (root / "i18n.js").read_text(encoding="utf-8"))

    def test_portable_spotdl_is_built_from_our_launcher_with_its_data_files(self):
        # Without ytmusicapi's locale files spotdl.exe crashes on real work, though --version still passes.
        build_script = (Path(__file__).parent / "build_windows.bat").read_text(encoding="utf-8")
        line = next(line for line in build_script.splitlines() if "--name spotdl" in line)
        self.assertIn("--collect-all ytmusicapi", line)
        self.assertTrue(line.rstrip().endswith("spotdl_launcher.py"))

    def test_portable_tools_are_folders_that_start_quickly(self):
        # A single-file program unpacks itself on every start: five seconds for each lookup and song.
        build_script = (Path(__file__).parent / "build_windows.bat").read_text(encoding="utf-8")
        self.assertNotIn("--onefile", build_script)
        for name in ("yt-dlp", "spotdl"):
            self.assertIn(f'xcopy /e /i /y /q "dist\\{name}" "dist\\MusicDesk\\{name}"', build_script)

    def test_every_local_page_asset_is_bundled_in_the_portable_build(self):
        # The portable app serves files from its package folder; a script or image the page
        # loads but the build leaves out is a 404 there (library_sort.js once broke the library).
        # build_windows.bat is the source of truth; MusicDesk.spec is regenerated and gitignored.
        root = Path(__file__).parent
        page = page_source(root / "index.html")
        build_script = (root / "build_windows.bat").read_text(encoding="utf-8")
        assets = set(local_assets(root / "index.html"))
        assets |= set(re.findall(r"""\bDEFAULT_COVER\s*=\s*['"]([^'"]+)['"]""", page))
        for expected in ("library_sort.js", "default_song_img.png", "web/styles.css", "web/equalizer.js"):
            self.assertIn(expected, assets)
        for asset in sorted(assets):
            self.assertTrue((root / asset).is_file(), asset)
            if asset.startswith("web/"):
                self.assertIn('--add-data "web;web"', build_script, asset)  # the whole folder ships
            else:
                self.assertIn(f'--add-data "{asset};."', build_script, asset)
        self.assertIn('--add-data "index.html;."', build_script)

    def test_readme_links_and_pictures_exist_in_both_languages(self):
        root = Path(__file__).parent
        pages = {}
        for name in ("README.md", "README.zh-CN.md"):
            text = (root / name).read_text(encoding="utf-8")
            links = [link.split("#")[0] for link in re.findall(r"\]\(([^)]+)\)", text) if "://" not in link]
            self.assertTrue(any(link.startswith("docs/images/") for link in links), name)
            for link in links:
                self.assertTrue((root / link).is_file(), f"{name}: {link}")
            pages[name] = (text.count("\n## "), text.count("<details>"), text.count("!["))
        self.assertEqual(pages["README.md"], pages["README.zh-CN.md"])
        self.assertIn("\n## Run from source\n", (root / "CONTRIBUTING.md").read_text(encoding="utf-8"))  # linked above

    def test_notices_name_every_bundled_library_and_carry_the_gpl(self):
        root = Path(__file__).parent
        # Plain ASCII: the page shows the file in a frame, where nothing tells the encoding.
        notices = (root / "THIRD_PARTY_NOTICES.txt").read_text(encoding="ascii")
        listed = notices.split("=" * 78)[0].lower()
        gradle = (root / "android/app/build.gradle.kts").read_text(encoding="utf-8")
        names = re.findall(r"^([A-Za-z][A-Za-z0-9_-]*)", (root / "requirements.txt").read_text(encoding="utf-8"), re.M)
        names += re.findall(r"^([A-Za-z][A-Za-z0-9_-]*)", (root / "requirements-build.txt").read_text(encoding="utf-8"), re.M)
        names += re.findall(r'install\("([A-Za-z0-9_-]+)==', gradle)
        self.assertIn("yt-dlp-ejs", names)
        for name in names:
            self.assertRegex(listed, rf"(?<![a-z0-9-]){re.escape(name.lower())}(?![a-z0-9-])")
        for text in ("GNU GENERAL PUBLIC LICENSE\n                       Version 3", "GNU LESSER GENERAL PUBLIC LICENSE\n                       Version 3",
                     "END OF TERMS AND CONDITIONS"):
            self.assertIn(text, notices)
        self.assertIn("'THIRD_PARTY_NOTICES.txt'", page_source(root / "index.html"))
        self.assertIn('--add-data "THIRD_PARTY_NOTICES.txt;."', (root / "build_windows.bat").read_text(encoding="utf-8"))

    def test_android_assets_follow_the_files_the_page_loads(self):
        # sync_android_assets.py derives its list from index.html, so a file split out into
        # web/ reaches the Android app without editing the list.
        root = Path(__file__).parent
        import page_assets
        import sync_android_assets
        self.assertEqual(list(sync_android_assets.SHARED), page_assets.shared_files())
        for name in sync_android_assets.SHARED:
            self.assertTrue((root / "android/app/src/main/assets" / name).is_file(), name)
        self.assertEqual(sync_android_assets.differing(), [])
        # page_source() really includes the split files.
        self.assertIn("function ensureEqGraph()", page_source(root / "index.html"))

    def test_page_modules_load_in_dependency_order_and_own_their_features(self):
        root = Path(__file__).parent
        page = (root / "index.html").read_text(encoding="utf-8")
        sources = re.findall(r'<script src="([^"]+)"', page)
        self.assertLess(sources.index("web/core.js"), sources.index("web/settings.js"))
        self.assertLess(sources.index("web/android.js"), sources.index("web/settings.js"))
        for name in ("download.js", "editor.js", "player.js"):
            self.assertIn(f"web/{name}", sources)
        self.assertLess(sources.index("web/download.js"), sources.index("web/editor.js"))
        self.assertLess(sources.index("web/editor.js"), sources.index("web/player.js"))
        self.assertLess(sources.index("web/player.js"), sources.index("web/equalizer.js"))
        self.assertNotRegex(page, r"<script>\s*[^<]")
        self.assertIn("function requestMusicDeskApi(path, options)", (root / "web/core.js").read_text(encoding="utf-8"))
        self.assertIn("function lookupLyricsOnAndroid(title, artist)", (root / "web/android.js").read_text(encoding="utf-8"))
        self.assertIn("$('lookup').addEventListener('submit'", (root / "web/download.js").read_text(encoding="utf-8"))
        self.assertIn("$('customTagForm').addEventListener('submit'", (root / "web/editor.js").read_text(encoding="utf-8"))
        self.assertIn("function playLocalTrack(idx", (root / "web/player.js").read_text(encoding="utf-8"))
        self.assertNotIn("function ensureEqGraph()", (root / "index.html").read_text(encoding="utf-8"))

    def test_agents_guide_matches_the_repository(self):
        # AGENTS.md is the map agents and contributors start from; a stale path, version, or
        # required-check name there sends them the wrong way.
        root = Path(__file__).parent
        guide = (root / "AGENTS.md").read_text(encoding="utf-8")
        gradle = (root / "android/app/build.gradle.kts").read_text(encoding="utf-8")
        version = re.search(r'versionName = "([^"]+)"', gradle).group(1)
        self.assertIn(f"| 当前版本 | {version}", guide)
        # Every repository path the guide names in backticks or the directory map must exist.
        named = set(re.findall(r"`((?:[\w.-]+/)*[\w.-]+\.(?:py|js|html|java|bat|md|kts|png|jks))`", guide))
        tree = re.search(r"```\n(index\.html.*?)```", guide, re.S).group(1)
        prefixes = {"java/com/musicdesk/android/": "android/app/src/main/java/com/musicdesk/android/",
                    "python/": "android/app/src/main/python/"}
        for line in tree.splitlines():
            match = re.match(r"\s*([\w./-]+\.(?:py|js|html|java|bat|png))\b", line)
            if match:
                named.add(match.group(1))
        # Walk the tree once and skip the folders that hold no source: they are many times larger.
        by_name = {}
        for folder, folders, files in os.walk(root):
            folders[:] = [f for f in folders if f not in {".venv", ".git", ".claude", "build", "dist", "node_modules"}]
            for file in files:
                by_name.setdefault(file, []).append((Path(folder) / file).relative_to(root).as_posix())
        for name in sorted(named):
            if name.startswith("releases/") or "<" in name or "X.Y.Z" in name:
                continue  # local-only signing material and placeholders
            candidates = [name] + [full + name[len(short):] for short, full in prefixes.items() if name.startswith(short)]
            candidates += by_name.get(Path(name).name, [])
            self.assertTrue(any((root / c).exists() for c in candidates), f"AGENTS.md names missing file {name}")
        # And the other way round: a new module must be added to the map.
        for pattern in ("desktop/*.py", "musicdesk_core/*.py", "web/*"):
            for path in root.glob(pattern):
                if path.is_file() and path.name != "__init__.py":
                    self.assertRegex(tree, rf"(?m)^\s*{re.escape(path.name)}\s", f"AGENTS.md's directory map lacks {path.name}")
        self.assertTrue((root / "docs/design-notes.md").is_file())
        # Required checks named in the guide are the CI job names the ruleset enforces.
        ci = (root / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        for job in ("desktop-and-android-python", "android-compile"):
            self.assertIn(f"`{job}`", guide)
            self.assertIn(f"\n  {job}:", ci)
        self.assertTrue((root / "docs/architecture-plan.md").is_file())

    def test_release_apk_is_signed_only_from_environment_secrets(self):
        # Ordinary builds must not need the key; CI and the author sign by exporting four values.
        gradle = (Path(__file__).parent / "android/app/build.gradle.kts").read_text(encoding="utf-8")
        names = ("MUSICDESK_KEYSTORE_FILE", "MUSICDESK_KEYSTORE_PASSWORD", "MUSICDESK_KEY_ALIAS", "MUSICDESK_KEY_PASSWORD")
        for name in names:
            self.assertIn(f'"{name}"', gradle)
        self.assertIn("if (releaseSigningReady) signingConfig = signingConfigs.getByName(\"release\")", gradle)
        self.assertNotRegex(gradle, r"(storePassword|keyPassword)\s*=\s*\"")  # no literal passwords

    def test_release_workflow_signs_checks_the_certificate_and_only_drafts(self):
        root = Path(__file__).parent
        workflow = (root / ".github/workflows/release.yml").read_text(encoding="utf-8")
        guide = (root / "AGENTS.md").read_text(encoding="utf-8")
        fingerprint = re.search(r"RELEASE_CERT_SHA256: ([0-9a-f]{64})", workflow).group(1)
        # The certificate every release so far was signed with; a different one breaks upgrades.
        self.assertEqual(fingerprint, "5a826e425ba008a81add2f0fa861811c25e664aea31056da4a2d86c007553b9b")
        self.assertIn(fingerprint, guide)
        self.assertIn('certificate SHA-256 digest: $RELEASE_CERT_SHA256', workflow)
        self.assertIn("SIGN_RELEASE: ${{ github.event_name != 'pull_request' }}", workflow)  # never sign PRs
        for secret in ("MUSICDESK_KEYSTORE_BASE64", "MUSICDESK_KEYSTORE_PASSWORD", "MUSICDESK_KEY_ALIAS", "MUSICDESK_KEY_PASSWORD"):
            self.assertIn(f"secrets.{secret}", workflow)
            self.assertIn(f"`{secret}`", guide)
        self.assertIn('"$GITHUB_REF_NAME" != "v$version"', workflow)  # tag must equal versionName
        self.assertIn("--draft --verify-tag", workflow)  # the author publishes, not CI
        self.assertIn("docs/release-notes/$tag.md", workflow)
        self.assertIn('rm -f "$RUNNER_TEMP/musicdesk-release.jks"', workflow)
        # Every file the portable package must contain is checked after the CI build.
        for required in ("MusicDesk.exe", "MusicDesk.exe.config", "yt-dlp/yt-dlp.exe", "spotdl/spotdl.exe", "deno.exe", "_internal/library_sort.js"):
            self.assertIn(f'"{required}"', workflow)
        # A copy marked as downloaded is opened; marking the programs too makes Windows ask, and the job hangs.
        self.assertRegex(workflow, r"-File -Exclude \*\.exe \| ForEach-Object \{ Set-Content [^\n]*Zone\.Identifier")
        self.assertIn('if ($title -ne "MusicDesk") { throw', workflow)

    def test_ci_runs_every_test_suite(self):
        root = Path(__file__).parent
        ci = (root / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        for command in ("python -m unittest test_app", "python -m unittest discover -s android/app/src/test/python",
                        "python tests/test_batch_queue.py", "python tools/sync_android_assets.py --check",
                        ":app:testDebugUnitTest"):
            self.assertIn(command, ci)
        for script in sorted((root / "tests").glob("*.js")):
            self.assertIn(f"node tests/{script.name}", ci, f"{script.name} is not run in CI")

    def test_android_player_supports_repeat_shuffle_and_large_library_views(self):
        root = Path(__file__).parent
        page = page_source(root / "index.html")
        activity = (root / "android/app/src/main/java/com/musicdesk/android/MainActivity.java").read_text(encoding="utf-8") + (root / "android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java").read_text(encoding="utf-8")
        for mode in ("sequential", "repeat-one", "repeat-all", "shuffle", "shuffle+repeat-all", "shuffle+repeat-one"):
            self.assertIn(mode, page)
        self.assertIn("window.onAndroidAudioReady = (idx, contentUri, fileUri, error, artworkData)", page)
        self.assertIn("while (Math.max(options.outWidth / sample, options.outHeight / sample) > maxEdge)", (root / "android/app/src/main/java/com/musicdesk/android/Covers.java").read_text(encoding="utf-8"))
        self.assertIn("int chunkSize = 100", activity)
        self.assertIn("onAndroidFolderPicked(", activity)
        self.assertIn("isFinal = true", page)
        self.assertIn("rememberFolder(tree, data.getFlags())", activity)
        library = (root / "android/app/src/main/java/com/musicdesk/android/LibraryStore.java").read_text(encoding="utf-8")
        self.assertIn('"saved-folder-uris"', library)  # the name older versions saved the folders under
        self.assertIn("AndroidMusic.restoreFolders()", page)
        self.assertIn("JSONArray refreshed = new JSONArray()", activity)
        self.assertIn("publishTrackChunks(cached, true)", activity)
        self.assertIn("id=\"queueDragHandle\"", page)
        self.assertIn("queueDragHandle.addEventListener('pointermove'", page)
        self.assertIn("AndroidMusic.setQueueOpen(false)", page)
        self.assertIn("queueOpen && webView != null", activity)
        self.assertIn("body.android-app #tab-local{flex:1", page)
        self.assertIn("data-category=\"artists\"", page)
        self.assertIn("data-category=\"albums\"", page)
        self.assertIn("data-category=\"folders\"", page)
        self.assertIn("data-category=\"favorites\"", page)
        self.assertRegex(page, r'data-category="recent"[^>]* hidden')  # only the phone knows the dates

    def test_android_library_keeps_controls_fixed_and_restores_filtered_playback_queue(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn("body.android-app{position:fixed", page)
        self.assertIn("body.android-app #localTrackList{flex:1;min-height:0", page)
        self.assertIn("let playbackQueue = []", page)
        self.assertIn("displayedTrackIndices = filtered.map", page)
        self.assertIn("function startPlayAll(order)", page)
        self.assertIn('id="playAllSequentialBtn"', page)
        self.assertIn('id="playAllShuffleBtn"', page)
        self.assertIn("musicdesk-playback-state", page)
        self.assertIn("function tryRestoreSavedPlayback()", page)
        self.assertIn("window.pendingAudioResume = saved", page)
        self.assertIn("player.currentTime = Math.min(resume.position", page)
        self.assertIn("$('queueSheet').addEventListener('touchmove'", page)
        self.assertIn("body.android-app .player-main-card{height:100%;min-height:0", page)
        self.assertNotIn("document.querySelectorAll('.tab-btn')[0].textContent", page)
        self.assertIn("body.android-app .tab-content:not(.active){display:none!important}", page)
        self.assertIn("function requestMusicDeskApi(path, options)", page)
        self.assertIn('id="androidApiConnectCard"', page)
        self.assertIn('id="apiServerUrl"', page)
        self.assertIn('id="apiPairingToken"', page)
        self.assertIn("Authorization: `Bearer ${androidApiConfig.token}`", page)
        self.assertIn("let androidApiConnected = false", page)
        self.assertIn("function updateAndroidApiGates()", page)
        self.assertIn("function testAndroidApiConnection(config, showProgress = true)", page)
        self.assertIn("const REQUIRED_ANDROID_API_VERSION = 1", page)
        self.assertIn("result.api_version !== REQUIRED_ANDROID_API_VERSION", page)
        self.assertIn("REQUIRED_ANDROID_API_CAPABILITIES.every", page)
        self.assertIn("此功能已锁定。请先连接电脑上的 MusicDesk 服务", page)
        self.assertIn("testAndroidApiConnection(androidApiConfig, false)", page)
        self.assertIn("async function saveApiResponse(response, fallbackName)", page)
        self.assertIn("AndroidMusic.writeDownloadChunk", page)
        manifest = (Path(__file__).parent / "android/app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:usesCleartextTraffic="true"', manifest)

    def test_desktop_and_browser_restore_local_audio_and_use_native_desktop_picker(self):
        page = page_source(Path(__file__).parent / "index.html")
        persistence = page.split("function persistAndroidPlayback(force = false)", 1)[1].split("function tryRestoreSavedPlayback()", 1)[0]
        self.assertNotIn("if (!window.AndroidMusic)", persistence)
        self.assertIn("desktopFiles: localTracks.map(item => item.desktopPath).filter(Boolean)", persistence)
        self.assertIn("window.pywebview.api.save_playback_state", persistence)
        self.assertIn("select_music_folder()", page)
        self.assertIn("select_audio_files()", page)
        self.assertIn("async function restoreDesktopLibrary()", page)
        self.assertIn("async function restoreBrowserLibrary()", page)
        self.assertIn("window.showDirectoryPicker", page)
        self.assertIn("browserKey: source && source.key", page)
        self.assertIn("track.desktopPath", page)
        self.assertIn("metadataUrl: item.url", page)
        self.assertIn("local_audio_id", page)

    def test_plain_lyrics_are_rendered_without_timing_in_online_and_local_readers(self):
        page = page_source(Path(__file__).parent / "index.html")
        self.assertIn("function renderPlainLyrics(container, lyricText, emptyMessage)", page)
        self.assertIn("renderPlainLyrics(container, lrcText, '未检索到歌词')", page)
        self.assertIn("renderPlainLyrics(container, lrcText, '暂无内嵌歌词')", page)
        self.assertIn("class=\"plain-lyric-line\"", page)

    def test_keyword_lookup_result_becomes_youtube_search_for_download(self):
        self.assertEqual(
            build_download_query("", "月明かり", "ヨルシカ", keyword_search=True),
            "musicdesk-query:ヨルシカ - 月明かり",
        )
        self.assertEqual(
            build_download_query("https://open.spotify.com/track/id", "Track", "Artist", keyword_search=True),
            "https://open.spotify.com/track/id",
        )

    def test_multipart_text_uses_utf8_for_chinese_form_fields(self):
        boundary = "musicdesk-boundary"
        raw = (
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n"
            "月明かり\r\n"
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"artist\"\r\n"
            "Content-Type: text/plain; charset=UTF-8\r\n\r\nヨルシカ\r\n"
            f"--{boundary}--\r\n"
        ).encode("utf-8")
        fields = multipart_fields(f"multipart/form-data; boundary={boundary}", raw)

        self.assertEqual(multipart_text(fields, "title"), "月明かり")
        self.assertEqual(multipart_text(fields, "artist"), "ヨルシカ")

    def test_tag_export_filename_uses_artist_and_title(self):
        self.assertEqual(
            make_tag_export_filename("ヨルシカ", "月明かり", "source.wav", "mp3"),
            "ヨルシカ - 月明かり.mp3",
        )
        self.assertEqual(
            make_tag_export_filename("", "", "source track.wav", "mp3"),
            "未知艺人 - source track.mp3",
        )
        self.assertEqual(
            make_tag_export_filename("Artist", "Track", "source.wav", "mp3", "Live"),
            "Artist - Track - Live.mp3",
        )
        long_name = make_tag_export_filename("Artist", "Track" * 100, "source.wav", "mp3")
        self.assertLessEqual(len(long_name.encode("utf-16-le")) // 2, 240)

    def test_musicbrainz_search_escapes_quoted_user_terms(self):
        with patch("app.musicbrainzngs.search_recordings", return_value={"recording-list": []}) as search, redirect_stdout(StringIO()):
            lookup_musicbrainz_metadata('A "quoted" title', 'An\\Artist', 'The "Album"')
        query = search.call_args_list[0].kwargs["query"]
        self.assertIn('recording:"A \\"quoted\\" title"', query)
        self.assertIn('artist:"An\\\\Artist"', query)
        self.assertIn('release:"The \\"Album\\""', query)

    def test_keyword_query_accepts_artist_title_or_title(self):
        self.assertEqual(parse_metadata_search_query("  ヨルシカ - 月明かり  "), ("ヨルシカ", "月明かり"))
        self.assertEqual(parse_metadata_search_query("月明かり"), ("未知艺人", "月明かり"))

    def test_keyword_search_uses_metadata_and_lyrics_sources(self):
        with patch("app.lookup_musicbrainz_metadata", return_value={
            "artist": "Artist", "album": "Album", "year": "2020", "cover_url": None
        }) as musicbrainz, patch("app.search_lrc_track", return_value=None), \
             patch("app.fetch_lrc_lyrics", return_value="[00:01.00]Lyric") as lyrics:
            result = lookup_metadata_by_keyword("Artist - Track")

        musicbrainz.assert_called_once_with("Track", "Artist")
        lyrics.assert_called_once_with("Track", "Artist")
        self.assertEqual(result["title"], "Track")
        self.assertEqual(result["album"], "Album")
        self.assertEqual(result["lyrics"], "[00:01.00]Lyric")

    def test_keyword_lookup_can_use_lyrics_database_when_musicbrainz_has_no_release(self):
        lyric_track = {
            "trackName": "Elma", "artistName": "Yorushika", "albumName": "Elma",
            "syncedLyrics": "[00:01.00]Lyric", "plainLyrics": "",
        }
        with patch("app.lookup_musicbrainz_metadata", return_value={
            "artist": "未知艺人", "album": "", "year": "", "cover_url": None
        }), patch("app.search_lrc_track", return_value=lyric_track):
            result = lookup_metadata_by_keyword("Elma")

        self.assertEqual(result["artist"], "Yorushika")
        self.assertEqual(result["album"], "Elma")
        self.assertEqual(result["lyrics"], "[00:01.00]Lyric")

    def test_keyword_lookup_falls_back_to_ytdlp_when_public_catalogs_miss(self):
        fallback = {
            "title": "Own World (각자의 세계)", "artist": "SEOYUL", "album": "",
            "albumartist": "SEOYUL", "year": "", "lyrics": "", "cover": "https://img.test/cover.jpg",
            "thumbnail": "https://img.test/cover.jpg", "url": "https://youtu.be/selected", "provider": "yt-dlp",
        }
        with patch("app.lookup_musicbrainz_metadata", return_value={
            "artist": "未知艺人", "album": "", "year": "", "cover_url": None
        }), patch("app.search_lrc_track", return_value=None), \
             patch("app.search_ytdlp_metadata", return_value=fallback) as ytdlp, \
             patch("app.fetch_lrc_lyrics", return_value=""):
            result = lookup_metadata_by_keyword("SEOYUL - Own World")

        ytdlp.assert_called_once_with("SEOYUL - Own World")
        self.assertEqual(result["provider"], "yt-dlp")
        self.assertEqual(result["url"], "https://youtu.be/selected")

    def test_busy_musicbrainz_is_given_up_after_a_few_seconds(self):
        import app
        import urllib.error
        waits = []
        def busy(request, *args):
            raise urllib.error.HTTPError("https://musicbrainz.org", 503, "busy", {}, None)
        with patch("musicbrainzngs.musicbrainz.time.sleep", side_effect=waits.append), \
             self.assertRaises(app.musicbrainzngs.NetworkError):
            app.musicbrainzngs.musicbrainz._safe_read(SimpleNamespace(open=busy), "request")
        self.assertEqual(waits, [1.0, 2.0, 3.0])

    def test_album_cover_search_stops_after_a_while(self):
        import app
        releases = [{"id": f"r{n}", "title": "Album", "date": "2020", "release-group": {"type": "Album"}} for n in range(40)]
        found = {"recording-list": [{"title": "Song", "ext:score": "100", "artist-credit-phrase": "Artist", "release-list": releases}]}
        clock = iter(range(0, 1000, 3))  # every look at the clock is three seconds later
        import urllib.error
        with patch("app.musicbrainzngs.search_recordings", return_value=found), \
             patch("desktop.metadata.time.monotonic", side_effect=lambda: next(clock)), \
             patch("app.urllib.request.urlopen", side_effect=urllib.error.URLError("no cover")) as ask, redirect_stdout(StringIO()):
            result = app.lookup_musicbrainz_metadata("Song", "Artist")
        self.assertTrue(0 < ask.call_count < 5, ask.call_count)
        self.assertEqual((result["album"], result["year"]), ("Album", "2020"))

    def test_ytdlp_metadata_search_returns_selected_video_and_thumbnail(self):
        info = {
            "title": "Own World (각자의 세계)", "uploader": "SEOYUL", "id": "video-id",
            "extractor_key": "Youtube", "thumbnails": [
                {"url": "https://img.test/small.jpg", "width": 120, "height": 90},
                {"url": "https://img.test/cover.jpg", "width": 1280, "height": 720},
            ],
        }
        with patch("app.find_executable", return_value=["yt-dlp"]), \
             patch("app.get_ytdlp_js_runtime_args", return_value=["--js-runtimes", "deno:C:/Tools/deno.exe"]), \
             patch("app.subprocess.run", return_value=SimpleNamespace(
                 returncode=0, stdout=json.dumps(info), stderr=""
             )) as run:
            result = search_ytdlp_metadata("SEOYUL - Own World")

        self.assertEqual(result["url"], "https://www.youtube.com/watch?v=video-id")
        self.assertEqual(result["artist"], "SEOYUL")
        self.assertEqual(result["thumbnail"], "https://img.test/cover.jpg")
        self.assertIn("ytsearch1:SEOYUL - Own World", run.call_args.args[0])
        self.assertIn("--js-runtimes", run.call_args.args[0])
        self.assertNotIn("--flat-playlist", run.call_args.args[0])

    def test_ytdlp_metadata_search_builds_youtube_thumbnail_if_missing(self):
        info = {"title": "Song", "uploader": "Artist", "id": "video-id", "extractor_key": "Youtube"}
        with patch("app.find_executable", return_value=["yt-dlp"]), \
             patch("app.get_ytdlp_js_runtime_args", return_value=[]), \
             patch("app.subprocess.run", return_value=SimpleNamespace(
                 returncode=0, stdout=json.dumps(info), stderr=""
             )):
            result = search_ytdlp_metadata("Artist - Song")

        self.assertEqual(result["cover"], "https://i.ytimg.com/vi/video-id/hqdefault.jpg")

    def test_custom_export_can_fetch_source_when_no_local_audio_was_selected(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "downloaded.mp3"
            source.write_bytes(b"audio")
            with patch("app.fetch_media_stream", return_value=(source, "")) as fetch:
                result, filename = acquire_custom_audio_source(
                    None, "", "Track", "Artist", "spotdl", Path(directory)
                )

        fetch.assert_called_once_with("musicdesk-query:Artist - Track", "Track", "Artist", "spotdl", Path(directory))
        self.assertEqual(result, source)
        self.assertEqual(filename, "Artist - Track.mp3")

    def test_load_music_tag_is_imported_on_demand(self):
        fake_audio = object()
        fake_module = SimpleNamespace(load_file=lambda path: (path, fake_audio))
        with patch.dict(sys.modules, {"music_tag": fake_module}):
            self.assertEqual(load_music_tag("song.mp3"), ("song.mp3", fake_audio))

    def test_reads_tags_and_first_of_multiple_embedded_covers(self):
        class Values:
            def __init__(self, value="", values=None, first=None):
                self.value = value
                self.values = values if values is not None else ([value] if value else [])
                self.first = first

            def __bool__(self):
                return bool(self.values)

            def __str__(self):
                return str(self.value)

        cover = SimpleNamespace(mime="image/png", data=b"png-cover")
        tags = {
            "title": Values("Track"), "artist": Values("Artist"), "album": Values(),
            "albumartist": Values(), "year": Values("2024"), "lyrics": Values(),
            "artwork": Values(values=[cover, cover], first=cover),
        }
        class Audio:
            def __getitem__(self, key):
                return tags[key]
        with patch("app.load_music_tag", return_value=Audio()):
            result = read_music_metadata("song.mp3", "song.mp3")

        self.assertEqual(result["title"], "Track")
        self.assertEqual(result["artist"], "Artist")
        self.assertEqual(result["album"], "")
        self.assertEqual(result["cover"], "data:image/png;base64,cG5nLWNvdmVy")

    def test_music_tag_round_trips_wav_tags_and_artwork(self):
        import music_tag

        with tempfile.TemporaryDirectory() as directory:
            audio_path = Path(directory) / "tagged.wav"
            with wave.open(str(audio_path), "wb") as audio_file:
                audio_file.setnchannels(1)
                audio_file.setsampwidth(2)
                audio_file.setframerate(8000)
                audio_file.writeframes(b"\0\0" * 800)

            image_buffer = io.BytesIO()
            Image.new("RGB", (2, 2), "red").save(image_buffer, format="PNG")
            tags = music_tag.load_file(str(audio_path))
            tags["title"] = "Tag test"
            tags["artwork"] = image_buffer.getvalue()
            tags.save()

            result = read_music_metadata(str(audio_path), audio_path.name)

        self.assertEqual(result["title"], "Tag test")
        self.assertTrue(result["cover"].startswith("data:image/png;base64,"))


class ShareUrlTests(unittest.TestCase):
    def test_spotify_embed_metadata_decodes_entities(self):
        response = MagicMock()
        response.__enter__.return_value = response
        response.read.return_value = (
            b'<meta property="og:title" content="Song &amp; More">'
            b'<meta name="music:musician" content="Artist Name">'
            b'<meta property="og:image" content="https://img.example/cover.jpg">'
        )
        with patch("app.urllib.request.urlopen", return_value=response), redirect_stdout(StringIO()):
            result = fetch_spotify_embed_html("abc123")
        self.assertEqual(result["title"], "Song & More")
        self.assertEqual(result["artist"], "Artist Name")
        self.assertEqual(result["thumbnail"], "https://img.example/cover.jpg")

    def test_spotify_embed_page_keeps_the_singer_in_its_data(self):
        song = {"title": "アイドル", "artists": [{"name": "YOASOBI"}, {"name": "Guest"}]}
        data = json.dumps({"props": {"pageProps": {"state": {"data": {"entity": song}}}}})
        response = MagicMock()
        response.__enter__.return_value = response
        response.read.return_value = f'<script id="__NEXT_DATA__" type="application/json">{data}</script>'.encode()
        with patch("app.urllib.request.urlopen", return_value=response):
            result = fetch_spotify_embed_html("abc123")
        self.assertEqual((result["title"], result["artist"]), ("アイドル", "YOASOBI"))

    def test_spotify_song_page_names_everything_so_nothing_is_guessed(self):
        response = MagicMock()
        response.__enter__.return_value = response
        response.read.return_value = (
            '<meta property="og:title" content="Song &amp; More"/>'
            '<meta property="og:description" content="Main, Guest · Album · Part 2 · Song · 1987"/>'
            '<meta property="og:image" content="https://i.scdn.co/image/big"/>'
            '<meta name="music:album:track" content="3"/>'
            '<meta name="music:musician_description" content="Main"/>').encode()
        with patch("app.urllib.request.urlopen", return_value=response) as ask, \
             patch("app.lookup_musicbrainz_metadata") as catalog:
            result = lookup_metadata("https://open.spotify.com/track/abc123")
        catalog.assert_not_called()  # it would put a compilation's name and cover on the song
        self.assertEqual({key: result[key] for key in ("title", "artist", "album", "year", "track_num", "thumbnail")}, {
            "title": "Song & More", "artist": "Main", "album": "Album · Part 2", "year": "1987", "track_num": "3",
            "thumbnail": "https://i.scdn.co/image/big"})
        self.assertNotIn("Mozilla", ask.call_args.args[0].get_header("User-agent"))  # browsers get an empty page

    def test_spotify_song_without_a_known_singer_is_not_given_someone_elses_name(self):
        empty = {"title": "", "artist": "", "thumbnail": None}
        for artist, asked in (("", False), ("YOASOBI", True)):
            with self.subTest(artist=artist), patch("app.fetch_spotify_track_page", return_value=empty), \
                 patch("app.fetch_spotify_oembed", return_value={"title": "アイドル", "artist": "", "thumbnail": "https://img.example/c.jpg"}), \
                 patch("app.fetch_spotify_embed_html", return_value={**empty, "artist": artist}), \
                 patch("app.lookup_musicbrainz_metadata", return_value={"artist": "しろもん", "album": "Album", "year": "1990"}) as catalog:
                result = lookup_metadata("https://open.spotify.com/track/abc123")
            self.assertEqual(catalog.called, asked)
            self.assertEqual((result["artist"], result["album"]), (artist or "未知艺人", "Album" if asked else ""))

    def test_musicbrainz_can_fill_unknown_artist(self):
        with patch("app.fetch_youtube_rich_metadata", return_value={"title": "Song", "artist": "", "thumbnail": "https://img.example/cover.jpg"}), \
             patch("app.lookup_musicbrainz_metadata", return_value={
                 "artist": "Artist", "album": "Album", "year": "2000", "track_num": "", "cover_url": None
             }) as lookup:
            result = lookup_metadata("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        lookup.assert_called_once_with("Song", "\u672a\u77e5\u827a\u4eba", known_album="")
        self.assertEqual(result["artist"], "Artist")

    def test_spotify_oembed_reads_public_title_and_thumbnail(self):
        response = MagicMock()
        response.__enter__.return_value = response
        response.read.return_value = b'{"title":"Song","thumbnail_url":"https://img.example/cover.jpg"}'
        with patch("app.urllib.request.urlopen", return_value=response) as open_url:
            result = fetch_spotify_oembed("https://open.spotify.com/track/abc123")
        self.assertEqual(result["title"], "Song")
        self.assertEqual(result["thumbnail"], "https://img.example/cover.jpg")
        self.assertIn("open.spotify.com/oembed?url=", open_url.call_args.args[0].full_url)

    def test_spotify_track(self):
        self.assertEqual(parse_share_url("https://open.spotify.com/track/abc123?si=xyz"), {
            "provider": "spotify", "id": "abc123", "url": "https://open.spotify.com/track/abc123"
        })

    def test_youtube_music_video(self):
        result = parse_share_url("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=abc")
        self.assertEqual(result["provider"], "youtube")
        self.assertEqual(result["id"], "dQw4w9WgXcQ")

    def test_short_youtube_link(self):
        self.assertEqual(parse_share_url("https://youtu.be/dQw4w9WgXcQ")["id"], "dQw4w9WgXcQ")

    def test_rejects_untrusted_or_unsupported_urls(self):
        for url in ("http://open.spotify.com/track/abc", "https://example.com/track/abc", "https://open.spotify.com/album/abc"):
            with self.subTest(url=url), self.assertRaises(ValueError):
                parse_share_url(url)


class LyricsLookupTests(unittest.TestCase):
    def test_lyrics_lookup_uses_the_compatibility_service_wrapper(self):
        with patch("app._lyrics_service.fetch_lrc_lyrics", return_value="[00:01.00]Hello") as lookup:
            self.assertEqual(fetch_lrc_lyrics("Song", "Artist"), "[00:01.00]Hello")
        lookup.assert_called_once_with("Song", "Artist")

    def test_fetches_synced_lyrics_from_lrclib(self):
        response = MagicMock()
        response.__enter__.return_value = response
        response.read.return_value = b'{"syncedLyrics":"[00:01.00]Hello"}'
        with patch("app.urllib.request.urlopen", return_value=response), redirect_stdout(StringIO()):
            lyrics = fetch_lrc_lyrics("Song", "Artist")
        self.assertEqual(lyrics, "[00:01.00]Hello")

    def test_lyrics_search_fallback_does_not_search_unknown_artist(self):
        response = MagicMock()
        response.__enter__.return_value = response
        response.read.return_value = b'[{"trackName":"Elma","artistName":"Yorushika","syncedLyrics":"[00:01.00]Hello"}]'

        def mock_open(request, **kwargs):
            if "/api/get?" in request.full_url:
                raise OSError("no exact result")
            self.assertIn("q=Elma", request.full_url)
            self.assertNotIn("%E6%9C%AA%E7%9F%A5", request.full_url)
            return response

        with patch("app.urllib.request.urlopen", side_effect=mock_open), redirect_stdout(StringIO()):
            self.assertEqual(fetch_lrc_lyrics("Elma", "未知艺人"), "[00:01.00]Hello")

    def test_skips_lookup_without_a_track_title(self):
        with patch("app.urllib.request.urlopen") as open_url:
            self.assertEqual(fetch_lrc_lyrics("未知标题", "Artist"), "")
        open_url.assert_not_called()


class LyricsSourcesTests(unittest.TestCase):
    """LRCLIB is asked first; YouTube Music only fills what it cannot answer well."""

    def setUp(self):
        import app
        self.app = app
        self.lrclib, self.asked = [], []
        self.videos, self.lines, self.watch = [], {}, {}
        self.client = SimpleNamespace(
            search=lambda query, **_: self.videos,
            get_watch_playlist=lambda videoId, limit: {"lyrics": self.watch.get(videoId, "")},
            get_lyrics=lambda browse_id, timestamps: self.lines[browse_id])
        for target, value in (("app._lyrics_service._ytmusic", self.client),
                              ("app._lyrics_service._lrclib_json", self.answer),
                              ("musicdesk_core.lyrics_lookup.RETRY_PAUSE_SECONDS", 0)):
            patcher = patch(target, value)
            patcher.start()
            self.addCleanup(patcher.stop)
        silence = redirect_stdout(StringIO())
        silence.__enter__()
        self.addCleanup(silence.__exit__, None, None, None)

    def answer(self, url):
        self.asked.append(url)
        if isinstance(self.lrclib, Exception):
            raise self.lrclib
        if "/api/get?" in url:
            raise app_http_error(404)
        return self.lrclib

    def entry(self, text="line", artist="Artist", duration=200, synced=True):
        lyrics = {"syncedLyrics": f"[00:01.00]{text}"} if synced else {"plainLyrics": text}
        return {"trackName": "Song", "artistName": artist, "duration": duration, **lyrics}

    def youtube(self, text="from youtube", artist="Artist", duration=200, video="aaaaaaaaaaa", timed=True):
        self.videos.append({"videoId": video, "title": "Song", "artists": [{"name": artist}], "duration_seconds": duration})
        self.watch[video] = "MPLY" + video
        self.lines["MPLY" + video] = {"hasTimestamps": timed, "lyrics": [
            SimpleNamespace(text="\u266a", start_time=0), SimpleNamespace(text=text, start_time=61_239)] if timed else text}

    def test_a_good_lrclib_result_does_not_ask_youtube_music(self):
        self.lrclib = [self.entry()]
        self.client.search = MagicMock(side_effect=AssertionError)
        self.assertEqual(self.app.find_lyrics("Song", "Artist", duration=200)["provider"], "LRCLIB")

    def test_youtube_music_fills_a_gap_with_timestamps(self):
        self.youtube()
        found = self.app.find_lyrics("Song", "Artist", duration=201)
        self.assertEqual(found["provider"], "YouTube Music")
        self.assertEqual(found["lyrics"], "[00:00.00]\n[01:01.23]from youtube")

    def test_youtube_music_result_of_another_length_or_artist_is_not_used(self):
        self.youtube(duration=260)
        self.assertEqual(self.app.find_lyrics("Song", "Artist", duration=200)["lyrics"], "")
        self.videos.clear()
        self.youtube(artist="Somebody Else")
        self.assertEqual(self.app.find_lyrics("Song", "Artist")["lyrics"], "")

    def test_lyrics_in_the_wrong_language_are_not_taken_from_youtube_music(self):
        self.youtube(text="english words")
        self.assertEqual(self.app.find_lyrics("Song", "Artist", duration=200, source_title="Artist「曲」")["lyrics"], "")

    def test_the_downloaded_video_itself_is_tried_first(self):
        self.youtube()
        self.watch["bbbbbbbbbbb"] = "MPLYexact"
        self.lines["MPLYexact"] = {"hasTimestamps": True, "lyrics": [SimpleNamespace(text="exact", start_time=1000)]}
        found = self.app.find_lyrics("Song", "Artist", duration=200, source_url="https://www.youtube.com/watch?v=bbbbbbbbbbb")
        self.assertEqual(found["lyrics"], "[00:01.00]exact")

    def test_simplified_and_traditional_titles_match_only_with_the_same_length(self):
        self.youtube(text="歌詞", artist="草東沒有派對", duration=237)
        self.videos[0]["title"] = "大風吹"
        self.assertEqual(self.app.find_lyrics("大风吹", "草东没有派对", duration=237)["provider"], "YouTube Music")
        self.assertEqual(self.app.find_lyrics("大风吹", "草东没有派对", duration=250)["lyrics"], "")
        self.assertEqual(self.app.find_lyrics("大海边", "草东没有派对", duration=237)["lyrics"], "")

    def test_plain_lrclib_lyrics_are_replaced_only_by_synced_ones(self):
        self.lrclib = [self.entry("plain", synced=False)]
        self.youtube(timed=False)
        self.assertEqual(self.app.find_lyrics("Song", "Artist", duration=200)["lyrics"], "plain")
        self.videos.clear()
        self.youtube()
        self.assertEqual(self.app.find_lyrics("Song", "Artist", duration=200)["provider"], "YouTube Music")

    def test_another_artists_song_needs_the_same_length(self):
        self.lrclib = [self.entry(artist="Somebody Else")]
        self.assertEqual(self.app.find_lyrics("Song", "Artist")["lyrics"], "")
        self.assertEqual(self.app.find_lyrics("Song", "Artist", duration=260)["lyrics"], "")
        self.assertIn("line", self.app.find_lyrics("Song", "Artist", duration=201)["lyrics"])

    def test_a_youtube_music_failure_keeps_what_lrclib_had(self):
        self.lrclib = [self.entry("plain", synced=False)]
        self.client.search = MagicMock(side_effect=KeyError("layout changed"))
        self.assertEqual(self.app.find_lyrics("Song", "Artist", duration=200)["lyrics"], "plain")

    def test_a_temporary_failure_is_retried_and_reported_apart_from_no_lyrics(self):
        from musicdesk_core.lyrics_lookup import LyricsUnavailable
        self.lrclib = app_http_error(503)
        with self.assertRaises(LyricsUnavailable):
            self.app.find_lyrics("Song", "Artist")
        self.assertEqual(self.asked[0], self.asked[1])
        self.assertEqual(self.app.fetch_lrc_lyrics("Song", "Artist"), "")
        self.asked.clear()
        self.lrclib = app_http_error(404)
        with self.assertRaises(LyricsUnavailable):
            self.app.find_lyrics("Song", "Artist")
        self.assertEqual(len(self.asked), len(set(self.asked)))  # a definite answer is not asked twice

    def test_lyrics_for_a_download_use_the_videos_own_title_and_length(self):
        with tempfile.TemporaryDirectory() as directory:
            audio = Path(directory) / "ytdlp_x.mp3"
            audio.write_bytes(b"audio")
            (Path(directory) / "musicdesk_source.jsonl").write_text(
                '{"title": "old"}\n{"title": "Artist「曲」", "channel": "Artist Official"}\n', encoding="utf-8")
            with patch("app._lyrics_service.find_lyrics", return_value={}) as find, \
                 patch("app.audio_seconds", return_value=226):
                self.app.find_lyrics_for_audio(audio, "Song", "Artist", "https://youtu.be/x")
        find.assert_called_once_with("Song", "Artist", duration=226, source_title="Artist「曲」",
                                     source_artist="Artist Official", source_url="https://youtu.be/x")

    def test_the_clients_locale_change_does_not_leak(self):
        import locale
        before = locale.setlocale(locale.LC_ALL)
        with patch("app._lyrics_service._ytmusic", None):
            self.assertTrue(self.app._lyrics_service._youtube_music_client())
        self.assertEqual(locale.setlocale(locale.LC_ALL), before)

    def test_logging_never_fails_on_an_old_code_page(self):
        import io
        output = io.TextIOWrapper(io.BytesIO(), encoding="cp1252")
        with patch("sys.stdout", output):
            self.app.tolerate_unprintable_output()
            print("歌词")
            output.flush()
        self.assertIn(b"\\u6b4c", output.buffer.getvalue())

    def test_portable_build_and_requirements_include_the_library(self):
        root = Path(__file__).parent
        self.assertIn("ytmusicapi", (root / "requirements.txt").read_text(encoding="utf-8"))
        build = (root / "build_windows.bat").read_text(encoding="utf-8").split("--name yt-dlp")[0]
        self.assertIn("--collect-all ytmusicapi", build)


def app_http_error(code):
    import urllib.error
    return urllib.error.HTTPError("https://lrclib.net", code, "", {}, None)


class FetchMediaStreamTests(unittest.TestCase):
    def test_source_tools_use_modules_instead_of_path_bound_launchers(self):
        with patch("app.sys.executable", r"C:\Project\.venv\Scripts\python.exe"), \
             patch("app.sys.frozen", False, create=True), \
             patch("app.importlib.util.find_spec", return_value=object()), \
             patch("app.Path.exists", return_value=True), \
             patch("app.shutil.which", return_value=r"C:\Project\.venv\Scripts\yt-dlp.exe"):
            self.assertEqual(find_executable("yt-dlp"), [r"C:\Project\.venv\Scripts\python.exe", "-m", "yt_dlp"])
            self.assertEqual(find_executable("spotdl"), [r"C:\Project\.venv\Scripts\python.exe", "-m", "spotdl"])

    def test_portable_build_finds_each_tool_in_its_own_folder(self):
        with tempfile.TemporaryDirectory() as directory, \
             patch("app.sys.executable", str(Path(directory) / "MusicDesk.exe")), \
             patch("app.sys.frozen", True, create=True), \
             patch("app.shutil.which", return_value=None):
            suffix = ".exe" if os.name == "nt" else ""
            single = Path(directory) / f"spotdl{suffix}"
            single.write_bytes(b"")
            self.assertEqual(find_executable("spotdl"), [str(single)])
            if os.name == "nt":  # elsewhere the file and the folder would share one name
                folder = Path(directory) / "spotdl"
                folder.mkdir()
                (folder / "spotdl.exe").write_bytes(b"")
                self.assertEqual(find_executable("spotdl"), [str(folder / "spotdl.exe")])

    def test_download_tools_are_told_where_the_bundled_ffmpeg_is(self):
        # Its file is called ffmpeg-win-x86_64-v….exe, so on a PC without FFmpeg every download failed.
        import app
        failed = SimpleNamespace(returncode=1, stdout="", stderr="nothing found")
        for download, option in ((app.fetch_with_ytdlp, "--ffmpeg-location"), (app.fetch_with_spotdl, "--ffmpeg")):
            for ffmpeg in ("C:/App/ffmpeg-win.exe", None):
                with self.subTest(option=option, ffmpeg=ffmpeg), tempfile.TemporaryDirectory() as directory, \
                     patch("app.find_ffmpeg_exe", return_value=ffmpeg), \
                     patch("app.subprocess.run", return_value=failed) as run, redirect_stdout(StringIO()):
                    if option == "--ffmpeg":
                        download("https://open.spotify.com/track/x", Path(directory))
                    else:
                        download("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "T", "A", Path(directory))
                    command = run.call_args_list[-1].args[0]
                    if ffmpeg:
                        self.assertEqual(command[command.index(option) + 1], ffmpeg)
                        if "--" in command:  # after "--" yt-dlp would read it as a link
                            self.assertLess(command.index(option), command.index("--"))
                    else:
                        self.assertNotIn(option, command)

    def test_ytdlp_explicitly_selects_available_js_runtime(self):
        def find_runtime(name):
            return {"node": r"C:\Tools\node.exe"}.get(name)

        with patch("app.Path.is_file", return_value=False), patch("app.shutil.which", side_effect=find_runtime):
            self.assertEqual(
                get_ytdlp_js_runtime_args(),
                ["--js-runtimes", r"node:C:\Tools\node.exe"],
            )

    def test_ytdlp_failure_logs_actionable_stderr(self):
        with tempfile.TemporaryDirectory() as directory, \
             patch("app.find_executable", return_value=["yt-dlp"]), \
             patch("app.get_ytdlp_js_runtime_args", return_value=["--js-runtimes", "node:C:/Tools/node.exe"]), \
             patch("app.subprocess.run", return_value=SimpleNamespace(returncode=1, stdout="", stderr="No supported JavaScript runtime")) as run, \
             redirect_stdout(StringIO()) as output:
            with self.assertRaisesRegex(RuntimeError, "YouTube 下载需要 Deno 或 Node.js"):
                fetch_with_ytdlp(
                    "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "Track", "Artist", Path(directory)
                )
        self.assertIn("--js-runtimes", run.call_args.args[0])
        self.assertIn("[yt-dlp 失败详情] No supported JavaScript runtime", output.getvalue())

    def test_ytdlp_solver_failure_with_runtime_blames_outdated_ytdlp(self):
        stderr = (
            "WARNING: [youtube] abc: n challenge solving failed: Some formats may be missing. "
            "Ensure you have a supported JavaScript runtime and challenge solver script distribution installed.\n"
            "ERROR: unable to download video data: HTTP Error 403: Forbidden"
        )
        for runtime_args, message in (
            (["--js-runtimes", "deno:C:/Tools/deno.exe"], "请更新 MusicDesk"),
            ([], "YouTube 下载需要 Deno 或 Node.js"),
        ):
            with self.subTest(runtime=bool(runtime_args)), tempfile.TemporaryDirectory() as directory, \
                 patch("app.find_executable", return_value=["yt-dlp"]), \
                 patch("app.get_ytdlp_js_runtime_args", return_value=runtime_args), \
                 patch("app.subprocess.run", return_value=SimpleNamespace(returncode=1, stdout="", stderr=stderr)), \
                 redirect_stdout(StringIO()):
                with self.assertRaisesRegex(RuntimeError, message):
                    fetch_with_ytdlp("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "Track", "Artist", Path(directory))

    def test_throttled_ytdlp_is_reported_but_other_engine_still_gets_a_turn(self):
        import app
        failed = SimpleNamespace(returncode=1, stdout="", stderr="ERROR: unable to download video data: HTTP Error 403: Forbidden")
        with tempfile.TemporaryDirectory() as directory, redirect_stdout(StringIO()), \
             patch("app.find_executable", return_value=["yt-dlp"]), \
             patch("app.get_ytdlp_js_runtime_args", return_value=[]), \
             patch("app.subprocess.run", return_value=failed):
            with self.assertRaises(app.batch_queue.ThrottledError):
                fetch_media_stream("https://youtu.be/dQw4w9WgXcQ", temp_dir=directory)
            song = Path(directory) / "song.mp3"; song.write_bytes(b"x")
            spotify = "https://open.spotify.com/track/1pAbqGUiV6lQwofu1m31b3"
            with patch("app.fetch_with_spotdl", return_value=(song, spotify)):
                self.assertEqual(fetch_media_stream(spotify, "T", "A", "ytdlp", directory)[0], song)

    def test_source_launcher_updates_tools_when_requirements_change(self):
        launcher = (Path(__file__).parent / "start.bat").read_text(encoding="utf-8")
        self.assertIn('fc /b requirements.txt ".venv\\requirements-installed.txt"', launcher)
        self.assertIn('copy /y requirements.txt ".venv\\requirements-installed.txt"', launcher)

    def test_youtube_url_does_not_fall_back_to_spotdl(self):
        with patch("app.fetch_with_ytdlp", return_value=(None, "")), \
             patch("app.fetch_with_spotdl") as spotdl:
            with self.assertRaises(ValueError):
                fetch_media_stream("https://youtu.be/dQw4w9WgXcQ")

        spotdl.assert_not_called()

    def test_ytdlp_execution(self):
        def mock_run(cmd, **kwargs):
            # 找到输出路径参数中的基目录
            base_dir = Path(cmd[cmd.index("-o") + 1]).parent
            fake_mp3 = base_dir / "ytdlp_dQw4w9WgXcQ.mp3"
            fake_mp3.write_bytes(b"media")
            return SimpleNamespace(returncode=0, stdout="success", stderr="")

        with tempfile.TemporaryDirectory() as directory, patch("app.subprocess.run", side_effect=mock_run), redirect_stdout(StringIO()):
            path, source_url = fetch_media_stream("https://www.youtube.com/watch?v=dQw4w9WgXcQ", temp_dir=directory)
            self.assertTrue(path.exists())
            self.assertEqual(path.read_bytes(), b"media")
            self.assertEqual(source_url, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")

    def test_keyword_download_uses_the_selected_search_engine(self):
        with tempfile.TemporaryDirectory() as directory:
            downloaded = Path(directory) / "result.mp3"
            downloaded.write_bytes(b"audio")
            with patch("app.fetch_with_spotdl", return_value=(downloaded, "Artist - Track")) as spotdl, \
                 patch("app.fetch_with_ytdlp") as ytdlp:
                result, source_url = fetch_media_stream(
                    "musicdesk-query:Artist - Track", "Track", "Artist", "spotdl", directory
                )

        spotdl.assert_called_once()
        ytdlp.assert_not_called()
        self.assertEqual(result, downloaded)
        self.assertEqual(source_url, "")

    def test_process_batch_track_spotify_source_uses_spotdl_via_track_url(self):
        import app
        with tempfile.TemporaryDirectory() as directory:
            result_file = Path(directory) / "result.mp3"
            result_file.write_bytes(b"audio")
            track = {"id": "4cOdK2wGLETKBW3PvgPWqT", "title": "Song", "artist": "Artist",
                      "duration": 200, "thumbnail": "https://i.scdn.co/image/abc", "source": "spotify"}
            with patch("app.fetch_media_stream", return_value=(result_file, "")) as fetch, \
                 patch("app.crop_yt_padding_smart", return_value=b"cover"), \
                 patch("app.fetch_thumbnail", return_value=b"cover"), \
                 patch("app.find_lyrics_for_audio", return_value={"lyrics": "", "synced_lyrics": "", "provider": ""}), \
                 patch("app.process_and_export_media", return_value=result_file):
                app.process_batch_track(track, {"format": "mp3", "bitrate": "192"}, Path(directory))
        self.assertEqual(fetch.call_args.args[0], "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT")
        self.assertEqual(fetch.call_args.args[3], "spotdl")

    def test_spotify_track_downloads_the_result_with_the_right_length(self):
        import app
        listing = "\n".join(json.dumps(item) for item in (
            {"id": "aaaaaaaaaaa", "title": "You're The Only One", "duration": 266},
            {"id": "bbbbbbbbbbb", "title": "Artist - only you", "duration": 167}))
        spotify = "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT"
        for search_output, duration, expected in (
            (listing, 166, "https://www.youtube.com/watch?v=bbbbbbbbbbb"),
            ("", 166, "ytsearch1:Artist only you"),       # a failed search must not lose the song
            (listing, 0, "ytsearch1:Artist only you"),
        ):
            with self.subTest(expected=expected, duration=duration), tempfile.TemporaryDirectory() as directory, \
                 redirect_stdout(StringIO()), patch("app.find_executable", return_value=["yt-dlp"]):
                def run(cmd, **kwargs):
                    if "--flat-playlist" in cmd:
                        return SimpleNamespace(returncode=0, stdout=search_output, stderr="")
                    self.assertEqual(cmd[-1], expected)
                    (Path(directory) / "ytdlp_x.mp3").write_bytes(b"audio")
                    return SimpleNamespace(returncode=0, stdout="", stderr="")
                with patch("app.subprocess.run", side_effect=run):
                    path, _ = fetch_media_stream(spotify, "only you", "Artist", "ytdlp", directory, duration=duration)
            self.assertEqual(path.name, "ytdlp_x.mp3")

    def test_process_batch_track_records_the_downloaded_length(self):
        import app
        with tempfile.TemporaryDirectory() as directory:
            result_file = Path(directory) / "result.wav"
            with wave.open(str(result_file), "wb") as audio:
                audio.setnchannels(1); audio.setsampwidth(1); audio.setframerate(8000); audio.writeframes(b"\x80" * 16000)
            track = {"id": "4cOdK2wGLETKBW3PvgPWqT", "title": "Song", "artist": "Artist",
                     "duration": 200, "thumbnail": "", "source": "spotify"}
            with patch("app.fetch_media_stream", return_value=(result_file, "")) as fetch, \
                 patch("app.find_lyrics_for_audio", return_value={"lyrics": "", "synced_lyrics": "", "provider": ""}), \
                 patch("app.process_and_export_media", return_value=result_file):
                app.process_batch_track(track, {"format": "mp3", "bitrate": "192"}, Path(directory))
        self.assertEqual(fetch.call_args.kwargs["duration"], 200)
        self.assertEqual(track["actual_duration"], 2)

    def test_process_batch_track_spotify_source_honors_preferred_engine(self):
        import app
        with tempfile.TemporaryDirectory() as directory:
            result_file = Path(directory) / "result.mp3"
            result_file.write_bytes(b"audio")
            track = {"id": "4cOdK2wGLETKBW3PvgPWqT", "title": "Song", "artist": "Artist",
                      "duration": 200, "thumbnail": "https://i.scdn.co/image/abc", "source": "spotify"}
            with patch("app.fetch_media_stream", return_value=(result_file, "")) as fetch, \
                 patch("app.crop_yt_padding_smart", return_value=b"cover"), \
                 patch("app.fetch_thumbnail", return_value=b"cover"), \
                 patch("app.find_lyrics_for_audio", return_value={"lyrics": "", "synced_lyrics": "", "provider": ""}), \
                 patch("app.process_and_export_media", return_value=result_file):
                app.process_batch_track(track, {"format": "mp3", "bitrate": "192", "preferred_engine": "ytdlp"}, Path(directory))
        self.assertEqual(fetch.call_args.args[3], "ytdlp")

    def test_list_playlist_entries_routes_spotify_urls_to_spotdl(self):
        import app
        with patch("app.find_executable", return_value=["spotdl"]) as find_exec:
            def mock_run(cmd, **kwargs):
                if "--musicdesk-list" in cmd:  # the quick way is broken, so the slow one must take over
                    return SimpleNamespace(returncode=1, stdout="", stderr="KeyError: 'data'")
                save_path = Path(cmd[cmd.index("--save-file") + 1])
                save_path.write_text(json.dumps([
                    {"name": "Song", "song_id": "4cOdK2wGLETKBW3PvgPWqT", "artists": ["Artist"],
                     "duration": 200, "cover_url": "https://i.scdn.co/image/abc", "list_name": "My Album"},
                ]), encoding="utf-8")
                return SimpleNamespace(returncode=0, stdout="", stderr="")
            with patch("app.subprocess.run", side_effect=mock_run), redirect_stdout(StringIO()):
                result = app.list_playlist_entries("https://open.spotify.com/album/31JQweeO9WbTQo3TtNUUTh")
        find_exec.assert_called_with("spotdl")
        self.assertEqual(result["title"], "My Album")
        self.assertEqual(len(result["entries"]), 1)
        self.assertEqual(result["entries"][0]["source"], "spotify")


class SpotifyQuickListTests(unittest.TestCase):
    TRACK_ID = "4cOdK2wGLETKBW3PvgPWqT"

    def _raw(self, **extra):
        return {"uri": "spotify:track:" + self.TRACK_ID, "name": "Song",
                "artists": {"items": [{"profile": {"name": "Main"}}, {"profile": {"name": "Guest"}}]}, **extra}

    def _list(self, kind, info):
        import spotdl_launcher
        client = SimpleNamespace(
            PublicPlaylist=lambda i: SimpleNamespace(get_playlist_info=lambda limit: {"data": {"playlistV2": info}}),
            PublicAlbum=lambda i: SimpleNamespace(get_album_info=lambda limit: {"data": {"albumUnion": info}}))
        with patch.dict("sys.modules", {"spotapi": client}):
            return spotdl_launcher.list_tracks(kind, "x", 200)

    def test_playlist_and_album_become_batch_entries_with_the_largest_cover(self):
        cover = {"sources": [{"url": "https://i.scdn.co/image/small", "width": 64}, {"url": "https://i.scdn.co/image/big", "width": 640}]}
        playlist = {"name": "Mix", "content": {"items": [
            {"itemV2": {"data": self._raw(trackDuration={"totalMilliseconds": 200900}, albumOfTrack={"coverArt": cover})}},
            {"itemV2": {"data": {"uri": "spotify:episode:abc", "name": "Podcast"}}},
            {"itemV2": {"data": {"uri": "spotify:local:abc", "name": "Local"}}}, {"itemV2": None}]}}
        album = {"name": "Mix", "coverArt": cover, "tracksV2": {"items": [{"track": self._raw(duration={"totalMilliseconds": 200900})}]}}
        for kind, info in (("playlist", playlist), ("album", album)):
            with self.subTest(kind=kind):
                records = self._list(kind, info)
                self.assertEqual(len(records), 1)
                self.assertEqual(records[0]["list_name"], "Mix")
                from musicdesk_core.batch import clean_spotify_track_entry
                self.assertEqual(clean_spotify_track_entry(records[0]), {
                    "id": self.TRACK_ID, "title": "Song", "artist": "Main", "duration": 200,
                    "thumbnail": "https://i.scdn.co/image/big", "source": "spotify"})

    def test_launcher_prints_names_that_the_code_page_lacks(self):
        import io
        import spotdl_launcher
        output = io.TextIOWrapper(io.BytesIO(), encoding="cp1252")
        with patch("sys.stdout", output), patch("sys.stderr", None):
            spotdl_launcher.use_utf8_output()
            print("アイドル")
            output.flush()
        self.assertEqual(output.buffer.getvalue().decode("utf-8").strip(), "アイドル")

    @unittest.skipUnless(os.name == "nt", "Windows paths")
    def test_launcher_gives_curl_a_certificate_path_it_can_read(self):
        import spotdl_launcher
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "音乐" / "cacert.pem"
            path.parent.mkdir()
            path.write_bytes(b"certificate")
            fake = SimpleNamespace(where=lambda: str(path))
            for encoding, needed in (("cp1252", True), ("utf-8", False)):
                with self.subTest(encoding=encoding), patch.dict("sys.modules", certifi=fake), \
                     patch("locale.getpreferredencoding", return_value=encoding), patch.dict(os.environ):
                    os.environ.pop("CURL_CA_BUNDLE", None)
                    spotdl_launcher.use_readable_certificates()
                    given = os.environ.get("CURL_CA_BUNDLE")
                    self.assertEqual(given is not None, needed)
                    if given:
                        self.assertEqual(Path(given).read_bytes(), b"certificate")

    def test_missing_playlist_is_an_error_so_the_slow_way_can_report_it(self):
        with self.assertRaises(KeyError):
            self._list("playlist", {"__typename": "NotFound"})

    def test_quick_list_is_used_alone_and_runs_the_launcher_from_source(self):
        import app
        for found, start in ((["py", "-m", "spotdl"], ["py", str(app.ROOT / "spotdl_launcher.py")]), (["spotdl.exe"], ["spotdl.exe"])):
            commands = []
            def mock_run(cmd, **kwargs):
                commands.append(cmd)
                Path(cmd[-1]).write_text(json.dumps([{"name": "Song", "song_id": self.TRACK_ID, "artist": "A", "list_name": "Mix"}]), encoding="utf-8")
                return SimpleNamespace(returncode=0, stdout="", stderr="")
            with self.subTest(found=found), patch("app.find_executable", return_value=found), patch("app.subprocess.run", side_effect=mock_run):
                result = app.list_playlist_entries("https://open.spotify.com/playlist/0BQ268VfFvKMUOSlvGjwoL?si=x")
                self.assertEqual((result["title"], len(result["entries"])), ("Mix", 1))
                self.assertEqual(len(commands), 1)
                self.assertEqual(commands[0][:-1], start + ["--musicdesk-list", "playlist", "0BQ268VfFvKMUOSlvGjwoL", "200"])


class LanApiTests(unittest.TestCase):
    def test_http_handler_is_exported_from_compatibility_entry(self):
        self.assertEqual(Handler.__name__, "Handler")
        self.assertEqual(Handler.__module__, "desktop.server")

    def test_non_lan_mode_rejects_wildcard_bind(self):
        from app import main
        with self.assertRaises(SystemExit) as result:
            main(["--host", "0.0.0.0"])
        self.assertEqual(result.exception.code, 2)

    def test_bearer_token_comparison_and_local_mode(self):
        self.assertFalse(is_api_authorized("", ""))
        self.assertTrue(is_api_authorized("Bearer secret", "secret"))
        self.assertFalse(is_api_authorized("Bearer wrong", "secret"))
        self.assertFalse(is_api_authorized("", "secret"))
        self.assertFalse(is_api_authorized("Bearer 秘密", "secret"))

    def test_lan_server_requires_token_and_rejects_ytdlp_options_and_unsafe_covers(self):
        with self.assertRaises(ValueError):
            create_musicdesk_server("0.0.0.0", 0)
        with self.assertRaises(ValueError):
            create_musicdesk_server("0.0.0.0", 0, "short")
        with self.assertRaises(ValueError):
            validate_download_source("--version")
        with self.assertRaises(ValueError):
            validate_download_source("file:///private/secret")
        with self.assertRaises(ValueError):
            validate_download_source("http://127.0.0.1:8765/")
        self.assertEqual(validate_download_source("https://youtu.be/abcdefghijk"), "https://www.youtube.com/watch?v=abcdefghijk")
        self.assertEqual(validate_thumbnail_url("https://i.ytimg.com/vi/abc/default.jpg"), "https://i.ytimg.com/vi/abc/default.jpg")
        for unsafe in ("file:///secret", "http://127.0.0.1/private", "https://evil.example/cover.jpg", "https://i.ytimg.com.evil.example/image"):
            with self.subTest(url=unsafe), self.assertRaises(ValueError):
                validate_thumbnail_url(unsafe)

    def test_loopback_is_local_but_private_lan_ip_is_remote(self):
        self.assertTrue(is_loopback_address("127.0.0.1"))
        self.assertTrue(is_loopback_address("::1"))
        self.assertFalse(is_loopback_address("192.168.1.7"))

    def test_lan_server_auth_cors_and_api_only_surface(self):
        server = create_musicdesk_server("0.0.0.0", 0, "pairing-secret-for-regression-tests")
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            connection = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
            connection.request("GET", "/")
            response = connection.getresponse()
            self.assertEqual(response.status, 200)
            response.read()

            connection.request("GET", "/api/status")
            response = connection.getresponse()
            self.assertEqual(response.status, 200)
            response.read()

            origin = f"http://127.0.0.1:{server.server_port}"
            connection.request("GET", "/api/status", headers={"Origin": origin})
            response = connection.getresponse()
            self.assertEqual(response.status, 200)
            self.assertEqual(response.getheader("Access-Control-Allow-Origin"), origin)
            response.read()

            connection.request("GET", "/api/status", headers={"Host": "evil.example", "Origin": "http://evil.example"})
            response = connection.getresponse()
            self.assertEqual(response.status, 403)
            response.read()

            connection.request("GET", "/api/status", headers={"Host": f"127.0.0.1:{server.server_port}", "Origin": "http://evil.example"})
            response = connection.getresponse()
            self.assertEqual(response.status, 403)
            response.read()

            connection.request("POST", "/api/metadata", body="{}", headers={"Content-Type": "text/plain"})
            response = connection.getresponse()
            self.assertEqual(response.status, 400)
            response.read()

            connection.request("POST", "/api/metadata", body="[]", headers={"Content-Type": "application/json"})
            response = connection.getresponse()
            self.assertEqual(response.status, 400)
            response.read()

            connection.request("POST", "/api/download", body='{"title":null}', headers={"Content-Type": "application/json"})
            response = connection.getresponse()
            self.assertEqual(response.status, 400)
            response.read()

            for invalid_payload in ('{"format":"exe"}', '{"download_lrc":"yes"}', '{"lyrics":null}'):
                connection.request("POST", "/api/download", body=invalid_payload, headers={"Content-Type": "application/json"})
                response = connection.getresponse()
                self.assertEqual(response.status, 400)
                response.read()

            with socket.create_connection(("127.0.0.1", server.server_port), timeout=3) as malformed:
                malformed.sendall(
                    f"POST /api/metadata HTTP/1.1\r\nHost: 127.0.0.1:{server.server_port}\r\n"
                    "Content-Type: application/json\r\nContent-Length: -1\r\nConnection: close\r\n\r\n".encode("ascii")
                )
                malformed_response = malformed.recv(4096)
                self.assertIn(b"400", malformed_response.split(b"\r\n", 1)[0])

            connection.request("GET", "/api/status", headers={"Authorization": "Bearer pairing-secret-for-regression-tests"})
            response = connection.getresponse()
            self.assertEqual(response.status, 200)
            status = __import__("json").loads(response.read())
            self.assertTrue(status["ok"])
            self.assertEqual(status["api_version"], MUSICDESK_API_VERSION)
            self.assertEqual(set(status["capabilities"]), set(MUSICDESK_API_CAPABILITIES))

            connection.request("OPTIONS", "/api/download", headers={"Origin": "null"})
            response = connection.getresponse()
            self.assertEqual(response.status, 204)
            self.assertIn("Authorization", response.getheader("Access-Control-Allow-Headers"))

            connection.close()
        finally:
            server.shutdown()
            server.server_close()
            worker.join(timeout=3)

    def test_api_transcribe_lyrics_endpoint(self):
        server = create_musicdesk_server("0.0.0.0", 0, "pairing-secret-for-regression-tests")
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        boundary = "musicdesk-transcribe-boundary"

        def post_multipart(parts: bytes):
            connection = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
            connection.request(
                "POST", "/api/transcribe_lyrics", body=parts,
                headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
            )
            response = connection.getresponse()
            payload = json.loads(response.read())
            connection.close()
            return response.status, payload

        audio_part = (
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"audio_file\"; filename=\"a.mp3\"\r\n"
            "Content-Type: audio/mpeg\r\n\r\n"
        ).encode("utf-8") + b"\x00\x00" + f"\r\n--{boundary}--\r\n".encode("utf-8")
        empty_body = f"--{boundary}--\r\n".encode("utf-8")

        try:
            with patch("app.transcribe_lyrics_from_audio", return_value="[00:01.00]la la la") as mocked:
                status, payload = post_multipart(audio_part)
                self.assertEqual(status, 200)
                self.assertEqual(payload["lyrics"], "[00:01.00]la la la")
                mocked.assert_called_once()

            with patch("app.transcribe_lyrics_from_audio", side_effect=ValueError("未能从音频中识别出歌词，请确认音频包含人声。")) as mocked:
                status, payload = post_multipart(audio_part)
                self.assertEqual(status, 400)
                self.assertEqual(payload["error"], "未能从音频中识别出歌词，请确认音频包含人声。")

            with patch("app.transcribe_lyrics_from_audio") as mocked:
                status, payload = post_multipart(empty_body)
                self.assertEqual(status, 400)
                self.assertEqual(payload["error"], "请先选择本地音频文件。")
                mocked.assert_not_called()
        finally:
            server.shutdown()
            server.server_close()
            worker.join(timeout=3)

    def test_transcribe_module_keeps_faster_whisper_import_lazy(self):
        source = (Path(__file__).parent / "desktop" / "transcribe.py").read_text(encoding="utf-8")
        for line in source.splitlines():
            if "import faster_whisper" in line:
                self.assertNotEqual(line, line.lstrip(), "faster_whisper must be imported inside a function, not at module level")


class BatchDownloadWiringTests(unittest.TestCase):
    def test_batch_ui_and_capability_are_wired(self):
        html = page_source(Path("index.html"))
        for needle in ("batchPanel", "/api/playlist", "/api/batch", "PLAYLIST_URL_RE", "batchLimit", "batchParallelSelect", "parallel: batchParallelSetting()"):
            self.assertIn(needle, html)
        self.assertIn("playlist_batch", MUSICDESK_API_CAPABILITIES)
        bridge = Path("android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java").read_text(encoding="utf-8")
        for method in ("listPlaylist", "getBatchFolder", "pickBatchFolder", "startBatchDownload", "cancelNativeDownload"):
            self.assertIn(f"AndroidMusic.{method}(", html)
            self.assertRegex(bridge, rf"@JavascriptInterface\s+public \w+ {method}\(")
        self.assertIn("Download selected", Path("i18n.js").read_text(encoding="utf-8"))


class BilingualLyricsWiringTests(unittest.TestCase):
    def test_bilingual_lyrics_ui_is_wired(self):
        html = page_source(Path("index.html"))
        for needle in ("bilingualLyricsToggle", "groupLyricTranslations", "mergeTranslationIntoLyrics", "mergeTranslationBtn", "musicdesk-bilingual-lyrics"):
            self.assertIn(needle, html)
        self.assertIn("Show lyric translations", Path("i18n.js").read_text(encoding="utf-8"))


class EqualizerWiringTests(unittest.TestCase):
    def test_equalizer_ui_is_wired(self):
        html = page_source(Path("index.html"))
        for needle in ("eqCard", "createMediaElementSource", "EQ_PRESETS", "musicdesk-eq", "eqPreset"):
            self.assertIn(needle, html)
        self.assertIn("Enable equalizer", Path("i18n.js").read_text(encoding="utf-8"))
        # Android serves player audio from a CORS https path so Web Audio is not silenced there.
        self.assertIn("ANDROID_MEDIA_PREFIX = 'https://appassets.androidplatform.net/musicdesk-audio/'", html)
        self.assertIn("player.crossOrigin = 'anonymous'", html)
        self.assertNotIn("!window.AndroidMusic && Boolean(window.AudioContext", html)
        activity = Path("android/app/src/main/java/com/musicdesk/android/MainActivity.java").read_text(encoding="utf-8") + Path("android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java").read_text(encoding="utf-8")
        self.assertIn("LocalMediaRoutes.urlFor(cached)", activity)
        self.assertIn("serveCachedAudio(request)", activity)
        self.assertIn("is-translation", html)

    def test_native_equalizer_uses_the_bands_of_the_page(self):
        page = Path("web/equalizer.js").read_text(encoding="utf-8")
        native = Path("android/app/src/main/java/com/musicdesk/android/NativeEqualizer.java").read_text(encoding="utf-8")
        bands = re.findall(r"\[(\d+), '", page.split("EQ_BANDS = [", 1)[1].split("];", 1)[0])
        centres = re.search(r"CENTRES = \{([^}]*)\}", native).group(1).replace(" ", "").split(",")
        self.assertEqual(bands, centres)
        presets = re.search(r"EQ_PRESETS = \{(.*?)\};", page).group(1)
        self.assertEqual(re.findall(r"(\w+): \[([^\]]*)\]", presets), re.findall(r'PRESETS\.put\("(\w+)", new int\[\]\{([^}]*)\}\)', native))
        edges = [float(value) for value in re.search(r"EDGES = \{([^}]*)\}", native).group(1).split(",")]
        for index, edge in enumerate(edges):
            self.assertGreater(edge, float(centres[index]))
            if index + 1 < len(centres):
                self.assertLess(edge, float(centres[index + 1]))

    def test_interruption_rules_match_between_page_and_player(self):
        page = Path("index.html").read_text(encoding="utf-8")
        rules = Path("android/app/src/main/java/com/musicdesk/android/Interruptions.java").read_text(encoding="utf-8")
        acts = set(re.search(r"enum Act \{([^}]*)\}", rules).group(1).lower().replace(" ", "").split(","))
        for select, first in (("ringingRule", "play"), ("othersRule", "pause")):
            values = re.findall(r'value="(\w+)"', page.split(f'<select id="{select}"', 1)[1].split("</select>", 1)[0])
            self.assertEqual(set(values), acts)
            self.assertEqual(values[0], first)

    def test_a_settings_order_does_not_stop_a_waiting_play_order(self):
        service = Path("android/app/src/main/java/com/musicdesk/android/MusicPlaybackService.java").read_text(encoding="utf-8")
        orders = service.split("if (!obey(", 1)[1].split("} else if", 1)[0]
        self.assertIn("stopSelf(startId);", orders)
        self.assertNotIn("stopSelf();", orders)

    def test_native_playback_is_the_same_in_release_and_debug_builds(self):
        android = Path("android/app/src")
        manifest = (android / "main/AndroidManifest.xml").read_text(encoding="utf-8")
        # Without its own process the player would end together with the page, which is what it is there to avoid.
        self.assertRegex(manifest, r'android:name="\.MusicPlaybackService"\s+android:process=":player"')
        self.assertIn("android.permission.READ_PHONE_STATE", manifest)
        self.assertFalse((android / "debug/AndroidManifest.xml").exists(), "a debug-only manifest hides what the release lacks")
        store = (android / "main/java/com/musicdesk/android/PlaybackStore.java").read_text(encoding="utf-8")
        self.assertNotIn("BuildConfig.DEBUG", store)
        self.assertIn(".getBoolean(PREF_ENABLED, true)", store)
        page = page_source(Path("index.html"))
        self.assertIn('id="pagePlaybackToggle"', page)
        self.assertIn("AndroidMusic.setNativePlaybackEnabled(!event.target.checked)", page)

    def test_an_update_comes_only_from_the_release_and_is_checked_before_android_asks(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        updater = (java / "AppUpdater.java").read_text(encoding="utf-8")
        bridge = (java / "AndroidMusicBridge.java").read_text(encoding="utf-8")
        # A page that could name an address could make the app install anything.
        self.assertIn("public void installUpdate() {", bridge)
        run = updater.split("private void run(UpdateFile update) {", 1)[1].split("\n    }\n", 1)[0]
        self.assertLess(run.index("update.matches(file)"), run.index("problemWith(file)"))
        self.assertLess(run.index("problemWith(file)"), run.index("install();"))
        download = updater.split("private boolean download(", 1)[1].split("\n    }\n", 1)[0]
        self.assertLess(download.index("UpdateFile.trusted(connection.getURL()"), download.index("update.save("))
        self.assertIn("signers(offer).equals(signers(installed))", updater)
        manifest = Path("android/app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn("android.permission.REQUEST_INSTALL_PACKAGES", manifest)
        # Closing the hidden screen must not end a download that is still going on.
        self.assertEqual((java / "MainActivity.java").read_text(encoding="utf-8").count("AppUpdater.get(this).busy()"), 2)

    def test_each_playback_file_has_one_writer(self):
        # Nothing locks these files between the two processes, and readFully() repairs, which is a write.
        java = Path("android/app/src/main/java/com/musicdesk/android")
        files = {path.name: path.read_text(encoding="utf-8") for path in java.glob("*.java")}
        for name, text in files.items():
            in_player = name in ("MusicPlaybackService.java", "NativePlayback.java")
            theirs = "queueFile|equalizerFile|interruptionsFile" if in_player else "actualQueueFile|stateFile"
            self.assertNotRegex(text, rf"(?<!void )\b(?:read|write)\((?:PlaybackStore\.)?(?:{theirs})\(", name)
        service = files["MusicPlaybackService.java"]
        # The page reads the actual queue as soon as it hears of it, so it has to be there by then.
        show = service.split("private void showNative() {", 1)[1].split("\n    }\n", 1)[0]
        self.assertLess(show.index("saveQueue("), show.index("sendBroadcast("))
        # After "stop" the next queue starts from the page again.
        self.assertIn("PlaybackStore.actualQueueFile(this).delete();", service)

    def test_a_long_pause_keeps_the_media_session_for_the_headset(self):
        service = Path("android/app/src/main/java/com/musicdesk/android/MusicPlaybackService.java").read_text(encoding="utf-8")
        rest = service.split("Runnable rest = () -> {", 1)[1].split("};", 1)[0]
        self.assertIn("stopNative();", rest)
        self.assertNotIn("stopSelf", rest)
        self.assertNotIn("stopForeground", rest)
        # Settings and queue orders must not end a service that only waits for "play".
        self.assertIn("return nativePlayback != null || resting;", service)

    def test_a_player_ended_during_an_interruption_waits_and_goes_on(self):
        java = Path("android/app/src/main/java/com/musicdesk/android")
        service = (java / "MusicPlaybackService.java").read_text(encoding="utf-8")
        self.assertIn('.putOpt("interrupted", nativePlayback.isInterrupted()', service)
        come_back = service.split("private boolean comeBack() {", 1)[1].split("\n    }\n", 1)[0]
        # A new call only makes music wait that was going to play; it must not start paused music.
        self.assertIn('state.optBoolean("playing") || state.has("interrupted")', come_back)
        self.assertIn('!state.optBoolean("voice") && NativePlayback.inVoiceMode(this)', come_back)
        # Android took 15.5 s in a stress test, so the page's 15 s limit is too short here.
        self.assertIn("age < COME_BACK_MS", come_back)
        self.assertNotIn("lastState", come_back)
        self.assertIn('state.optBoolean("headset") && !NativePlayback.usesHeadset(this)', come_back)
        # A sleep timer that ran out while the player was gone must not be followed by music all night.
        self.assertIn('boolean asleep = sleep.due(System.currentTimeMillis());', come_back)
        self.assertIn('recent && !wouldSurprise && !asleep && (', come_back)
        self.assertIn('.put("sleep", sleep.toString())', service)
        self.assertIn('state.put("playing", false)', come_back)
        # The play mode button has to reach the player, also while it rests after a long pause.
        reload_queue = service.split("case ACTION_RELOAD_QUEUE:", 1)[1].split("default:", 1)[0]
        self.assertIn("noteMode(queue.mode())", reload_queue)
        change = page_source().split("function changePlaybackMode(", 1)[1].split("\n}", 1)[0]
        self.assertIn("syncAndroidMediaSession(true);", change)
        # A long press in the library: the phone answers with a short vibration, and "back" ends the selection first.
        bridge = (java / "AndroidMusicBridge.java").read_text(encoding="utf-8")
        self.assertIn("public void longPressFeedback()", bridge)
        self.assertIn("else if (selectedTracks) stopSelecting();", page_source())
        self.assertIn("body.android-app #playlistCard,body.android-app .android-mini-player,body.android-app .header-bar{-webkit-user-select:none", page_source())
        # The notification has the same two buttons, for the native player and for the page.
        for command in ("toggle_shuffle", "toggle_repeat"):
            self.assertIn(f"command === '{command}'", page_source())
            self.assertIn(f'case "{command}":', service)
            self.assertIn(f'.addAction(action("{command}"', service)
            self.assertIn(f'CustomAction.Builder("{command}"', service)
        player = (java / "NativePlayback.java").read_text(encoding="utf-8")
        # The call still has the sound at that moment, and asking for it would take it away.
        waiting = player.split("if (interrupted == null) wanted = requestFocus();", 1)[1].split("open(position);", 1)[0]
        self.assertIn("goOnWaiting", waiting)
        self.assertNotIn("requestFocus", waiting)

    def test_unsaved_edits_keep_the_android_page_open(self):
        editor = Path("web/editor.js").read_text(encoding="utf-8")
        self.assertIn("if (!error) keepPageFor('tags', false);", editor)
        activity = Path("android/app/src/main/java/com/musicdesk/android/MainActivity.java").read_text(encoding="utf-8")
        self.assertIn("boolean needed = pageNeeded || waitingForResult", activity)


class SmartPaddingCropTests(unittest.TestCase):
    def test_crops_uniform_padding_from_all_sides(self):
        canvas = Image.new("RGB", (200, 200), (240, 240, 240))
        content = Image.new("RGB", (100, 100), (20, 80, 160))
        canvas.paste(content, (50, 50))
        buf = io.BytesIO()
        canvas.save(buf, format="JPEG")

        cropped = crop_yt_padding_smart(buf.getvalue())
        result = Image.open(io.BytesIO(cropped)).convert("RGB")
        rw, rh = result.size
        corner = result.getpixel((min(5, rw - 1), min(5, rh - 1)))
        center = result.getpixel((rw // 2, rh // 2))
        self.assertLess(abs(corner[0] - 20), 40)
        self.assertLess(abs(center[0] - 20), 40)
        self.assertGreaterEqual(rw, 50)
        self.assertGreaterEqual(rh, 50)
        self.assertLessEqual(rw, 150)
        self.assertLessEqual(rh, 150)

    def test_returns_original_when_cropped_region_would_be_too_small(self):
        plain = Image.new("RGB", (120, 120), (240, 240, 240))
        tiny = Image.new("RGB", (10, 10), (20, 20, 20))
        plain.paste(tiny, (55, 55))
        buf = io.BytesIO()
        plain.save(buf, format="JPEG")

        cropped = crop_yt_padding_smart(buf.getvalue())
        result = Image.open(io.BytesIO(cropped)).convert("RGB")
        self.assertEqual(result.size, (120, 120))

    def test_handles_empty_bytes_gracefully(self):
        self.assertEqual(crop_yt_padding_smart(b""), b"")


class ProcessAndExportTests(unittest.TestCase):
    def test_exports_mp3_with_id3_and_cover_then_cleans_source(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "cached.bin"
            cover = root / "cover.jpg"
            output = root / "out"
            source.write_bytes(b"source")
            cover.write_bytes(b"cover-data")

            def fake_ffmpeg(args, **kwargs):
                Path(args[-1]).write_bytes(b"mp3-data")
                return SimpleNamespace(returncode=0)

            with patch("app.find_ffmpeg", return_value="ffmpeg"), patch("app.subprocess.run", side_effect=fake_ffmpeg), \
                 patch("mutagen.id3.ID3.save") as save, patch("app.fetch_lrc_lyrics", return_value=""):
                result = process_and_export_media(
                    source, {"title": "Song", "artist": "Artist"}, cover, "MP3", output
                )

            self.assertEqual(result.read_bytes(), b"mp3-data")
            self.assertFalse(source.exists())
            save.assert_called_once()

    def test_exports_each_supported_download_container_with_real_ffmpeg(self):
        ffmpeg = find_ffmpeg()
        if not ffmpeg:
            self.skipTest("FFmpeg is not installed")
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "source.wav"
            with wave.open(str(source), "wb") as audio:
                audio.setnchannels(1); audio.setsampwidth(2); audio.setframerate(44100)
                audio.writeframes(b"\x01\x00" * 44100)
            cover = root / "cover.png"
            Image.new("RGB", (16, 16), (60, 130, 200)).save(cover, format="PNG")
            for fmt in ("mp3", "m4a", "flac", "wav", "ogg"):
                with self.subTest(format=fmt), patch("app.fetch_lrc_lyrics", return_value=""):
                    output = process_and_export_media(
                        source, {"title":"Test", "artist":"Artist", "year":"2024", "track_num":"2", "genre":"Test", "composer":"Writer"},
                        cover, fmt, root / "out", cleanup_source=False, bitrate="128",
                    )
                    self.assertTrue(output.is_file())
                    self.assertGreater(output.stat().st_size, 0)
                    parsed = load_music_tag(str(output))
                    self.assertEqual(str(parsed["title"]), "Test")
                    self.assertTrue(parsed["artwork"].values)


class AndroidPythonBehaviourTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        import importlib.util, os, tempfile
        path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "android/app/src/main/python/musicdesk_downloader.py")
        spec = importlib.util.spec_from_file_location("musicdesk_downloader_under_test", path)
        cls.module = importlib.util.module_from_spec(spec)
        sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
        spec.loader.exec_module(cls.module)
        cls.tmp = tempfile.mkdtemp()

    def test_player_reads_embedded_lyrics_from_every_format(self):
        import shutil, subprocess
        from mutagen.id3 import ID3, USLT, SYLT
        ffmpeg = shutil.which("ffmpeg")
        if not ffmpeg:
            self.skipTest("ffmpeg is required to generate test audio")
        lyrics = "[00:01.00]hello\n[00:02.00]world"
        for ext in ("mp3", "m4a", "flac", "ogg"):
            path = os.path.join(self.tmp, f"lyrics.{ext}")
            subprocess.run([ffmpeg, "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=duration=1", "-metadata", f"lyrics={lyrics}", path], check=True)
            self.assertEqual(self.module.read_local_lyrics(path), lyrics, ext)
        usl = os.path.join(self.tmp, "uslt.mp3")
        shutil.copy(os.path.join(self.tmp, "lyrics.mp3"), usl)
        tags = ID3(usl); tags.delall("TXXX"); tags.add(USLT(encoding=3, lang="eng", desc="", text="line one")); tags.save()
        self.assertEqual(self.module.read_local_lyrics(usl), "line one")
        syl = os.path.join(self.tmp, "sylt.mp3")
        shutil.copy(os.path.join(self.tmp, "lyrics.mp3"), syl)
        tags = ID3(syl); tags.delall("TXXX"); tags.add(SYLT(encoding=3, lang="eng", format=2, type=1, desc="", text=[("a", 1000)])); tags.save()
        self.assertEqual(self.module.read_local_lyrics(syl), "[00:01.00]a")

    def test_editor_names_the_tag_fields_that_hold_lyrics(self):
        import shutil, subprocess
        from mutagen.id3 import ID3, USLT, SYLT
        from musicdesk_core import describe_embedded_lyrics
        ffmpeg = shutil.which("ffmpeg")
        if not ffmpeg:
            self.skipTest("ffmpeg is required to generate test audio")
        expected = {"m4a": ["MP4 ©lyr"], "flac": ["Vorbis LYRICS"], "ogg": ["Vorbis LYRICS"]}
        for ext, fields in expected.items():
            path = os.path.join(self.tmp, f"describe.{ext}")
            subprocess.run([ffmpeg, "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=duration=1",
                            "-metadata", "lyrics=[00:01.00]hi", path], check=True)
            self.assertEqual(describe_embedded_lyrics(path), fields, ext)
        mp3 = os.path.join(self.tmp, "describe.mp3")
        subprocess.run([ffmpeg, "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=duration=1", mp3], check=True)
        self.assertEqual(describe_embedded_lyrics(mp3), [])
        tags = ID3(mp3)
        tags.add(USLT(encoding=3, lang="eng", desc="", text="line one"))
        tags.add(SYLT(encoding=3, lang="eng", format=2, type=1, desc="", text=[("a", 1000)]))
        tags.save()
        self.assertEqual(sorted(describe_embedded_lyrics(mp3)), ["ID3 SYLT", "ID3 USLT"])
        self.assertEqual(describe_embedded_lyrics(os.path.join(self.tmp, "missing.mp3")), [])
        tags_json = json.loads(self.module.read_local_audio_tags(mp3))
        self.assertEqual(sorted(tags_json["lyrics_fields"]), ["ID3 SYLT", "ID3 USLT"])
        self.assertEqual(sorted(read_music_metadata(mp3, "describe.mp3")["lyrics_fields"]), ["ID3 SYLT", "ID3 USLT"])

    def test_editor_shows_where_lyrics_are_embedded(self):
        html = page_source(Path("index.html"))
        self.assertIn('id="tagLyricsSource"', html)
        self.assertEqual(html.count("showEmbeddedLyricsSource(data);"), 2)  # desktop and Android readers
        self.assertIn("Embedded lyrics: $1 · $2", Path("i18n.js").read_text(encoding="utf-8"))
        # Once the lyrics box differs from the file, the note says the file changes only on save.
        self.assertIn("function renderCustomLyricsPreview() {\n  refreshLyricsSourceNote();", html.replace("\r\n", "\n"))
        self.assertIn("（已修改，保存后写入）", html)
        self.assertIn("'（已修改，保存后写入）': ' (edited; written when you save)'", Path("i18n.js").read_text(encoding="utf-8"))

    def test_queue_sheet_requests_and_receives_track_covers(self):
        html = page_source(Path("index.html"))
        self.assertIn('<img data-artwork-idx="${idx}"', html)
        self.assertIn("observeLibraryArtwork($('queueList'))", html)
        self.assertIn('document.querySelectorAll(`img[data-artwork-idx="${idx}"]`)', html)

    def test_android_player_requests_lyrics_after_loading_audio(self):
        java = Path("android/app/src/main/java/com/musicdesk/android/MainActivity.java").read_text(encoding="utf-8") + Path("android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java").read_text(encoding="utf-8")
        html = page_source(Path("index.html"))
        self.assertIn('"read_local_lyrics"', java)
        self.assertIn("window.onAndroidLyrics", java)
        self.assertIn("window.onAndroidLyrics = ", html)

    def test_bot_check_retries_with_other_player_clients(self):
        seen = []
        def action(options):
            clients = options.get("extractor_args", {}).get("youtube", {}).get("player_client")
            seen.append(clients)
            if clients != ["tv"]:
                raise RuntimeError("Sign in to confirm you're not a bot")
            return "ok"
        self.assertEqual(self.module._run_with_client_fallbacks({}, action), "ok")
        self.assertEqual(seen, [None, ["android_vr"], ["tv"]])

    def test_bot_check_gives_readable_message_when_every_client_is_blocked(self):
        def action(options):
            raise RuntimeError("ERROR: Sign in to confirm you're not a bot")
        with self.assertRaises(RuntimeError) as caught:
            self.module._run_with_client_fallbacks({}, action)
        self.assertIn("YouTube", str(caught.exception))
        self.assertNotIn("ERROR", str(caught.exception))

    def test_other_errors_are_not_retried(self):
        calls = []
        def action(options):
            calls.append(1)
            raise ValueError("Video unavailable")
        with self.assertRaises(ValueError):
            self.module._run_with_client_fallbacks({}, action)
        self.assertEqual(len(calls), 1)

    def test_packaging_over_the_same_path_does_not_fail(self):
        import os, shutil
        ffmpeg = shutil.which("ffmpeg")
        if not ffmpeg:
            self.skipTest("ffmpeg not available")
        path = os.path.join(self.tmp, "same.mp3")
        subprocess.run([ffmpeg, "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=d=1", path], check=True)
        self.module.package_audio_file(path, path, json.dumps({"title": "Same", "artist": "A"}), "")
        self.assertEqual(json.loads(self.module.read_local_audio_tags(path))["title"], "Same")

    def test_native_export_uses_a_separate_output_folder(self):
        activity = open("android/app/src/main/java/com/musicdesk/android/MainActivity.java", encoding="utf-8").read() + open("android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java", encoding="utf-8").read()
        self.assertGreaterEqual(activity.count('new File(work, "out")'), 2)

    def test_extra_tags_and_missing_lyrics_are_read_for_every_format(self):
        import os, shutil
        ffmpeg = shutil.which("ffmpeg")
        if not ffmpeg:
            self.skipTest("ffmpeg not available")
        import app as desktop
        for ext in ("mp3", "m4a", "flac", "ogg"):
            with self.subTest(ext=ext):
                path = os.path.join(self.tmp, "extras." + ext)
                subprocess.run([ffmpeg, "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=d=1",
                                "-metadata", "title=T", "-metadata", "genre=Vocaloid", "-metadata", "composer=wanko",
                                "-metadata", "track=3/12", "-metadata", "disc=1", path], check=True)
                android = json.loads(self.module.read_local_audio_tags(path))
                web = desktop.read_music_metadata(path, os.path.basename(path))
                for result in (android, web):
                    self.assertEqual(
                        (result["track_num"], result["disc_num"], result["genre"], result["composer"]),
                        ("3/12", "1", "Vocaloid", "wanko"))

    def test_android_candidates_are_deduplicated_and_ranked_by_album(self):
        recordings = {"recordings": [
            {"id": "1", "title": "Song", "length": 212000, "artist-credit": [{"name": "A", "artist": {"name": "A"}}],
             "releases": [{"title": "Single", "date": "2020-01-01", "release-group": {"primary-type": "Single"}},
                          {"title": "Album", "date": "2021-05-05", "release-group": {"primary-type": "Album"}}]},
            {"id": "2", "title": "Song", "length": 212000, "artist-credit": [{"name": "A", "artist": {"name": "A"}}],
             "releases": [{"title": "Album", "date": "2021-05-05", "release-group": {"primary-type": "Album"}}]},
            {"id": "3", "title": "Song", "disambiguation": "live", "artist-credit": [{"name": "B", "artist": {"name": "B"}}]},
        ]}
        original = self.module._musicbrainz_json
        self.module._musicbrainz_json = lambda url: recordings
        try:
            result = json.loads(self.module.search_candidates("Song"))["candidates"]
        finally:
            self.module._musicbrainz_json = original
        self.assertEqual([(c["artist"], c["album"]) for c in result], [("A", "Album"), ("B", "")])
        self.assertEqual(result[0]["duration"], 212)

    def test_desktop_candidates_endpoint_and_ui_are_wired(self):
        source = Path("app.py").read_text(encoding="utf-8") + Path("desktop/server.py").read_text(encoding="utf-8")
        html = page_source(Path("index.html"))
        activity = open("android/app/src/main/java/com/musicdesk/android/MainActivity.java", encoding="utf-8").read() + open("android/app/src/main/java/com/musicdesk/android/AndroidMusicBridge.java", encoding="utf-8").read()
        for needle in ('"/api/search_candidates"', "def search_metadata_candidates(", "album_hint"):
            self.assertIn(needle, source)
        for needle in ('id="candidatesPanel"', "function pickCandidate(", "function finishKeywordSearch(", "AndroidMusic.searchCandidates"):
            self.assertIn(needle, html)
        self.assertIn("public String searchCandidates(String query)", activity)

    def test_embedded_lyrics_are_read_back_from_packaged_mp3(self):
        import os, shutil
        ffmpeg = shutil.which("ffmpeg")
        if not ffmpeg:
            self.skipTest("ffmpeg not available")
        source = os.path.join(self.tmp, "in.mp3"); output = os.path.join(self.tmp, "out.mp3")
        subprocess.run([ffmpeg, "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=d=1", source], check=True)
        meta = {"title": "T", "artist": "A", "lyrics": "[00:01.00]hello\n[00:02.00]world", "lyrics_format": "auto"}
        self.module.package_audio_file(source, output, json.dumps(meta), "")
        self.assertIn("hello", json.loads(self.module.read_local_audio_tags(output))["lyrics"])


if __name__ == "__main__":
    unittest.main()

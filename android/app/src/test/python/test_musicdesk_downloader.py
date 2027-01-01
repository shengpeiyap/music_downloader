import importlib.util
import io
import json
import sys
import tempfile
import unittest
import wave
from pathlib import Path
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

from musicdesk_core.metadata import build_musicbrainz_search_query, split_artist_title


MODULE_PATH = Path(__file__).parents[2] / "main" / "python" / "musicdesk_downloader.py"
sys.path.insert(0, str(Path(__file__).parents[5]))
SPEC = importlib.util.spec_from_file_location("musicdesk_downloader", MODULE_PATH)
musicdesk_downloader = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(musicdesk_downloader)


class DownloadProgressTests(unittest.TestCase):
    def test_hook_reports_percent_and_stops_a_cancelled_download(self):
        class Progress:
            def __init__(self): self.seen, self.go_on = [], True
            def report(self, percent): self.seen.append(percent); return self.go_on
        progress = Progress()
        hook = musicdesk_downloader._progress_hook(progress)
        hook({"status": "downloading", "downloaded_bytes": 50, "total_bytes": 200})
        hook({"status": "downloading", "downloaded_bytes": 300, "total_bytes_estimate": 200.5})
        hook({"status": "downloading", "downloaded_bytes": 50})
        hook({"status": "finished"})
        self.assertEqual(progress.seen, [25, 100, -1, 100])
        progress.go_on = False
        with self.assertRaises(musicdesk_downloader.yt_dlp.utils.DownloadCancelled):
            hook({"status": "downloading", "downloaded_bytes": 60, "total_bytes": 200})
        musicdesk_downloader._progress_hook(None)({"status": "downloading"})  # progress is optional


class PlaylistTests(unittest.TestCase):
    def test_lists_playable_songs_and_skips_private_ones(self):
        seen = {}
        class FakeYoutubeDL:
            def __init__(self, options): seen.update(options)
            def __enter__(self): self.open = True; return self
            def __exit__(self, *_): self.open = False
            def extract_info(self, url, download):
                seen["url"] = url
                def entries():
                    self_check = self.open  # lazy entries need the downloader open
                    assert self_check
                    yield {"id": "dQw4w9WgXcQ", "title": "Rick Astley - Never Gonna Give You Up", "duration": 213}
                    yield {"id": "aaaaaaaaaaa", "title": "[Private video]"}
                return {"title": "Mix", "entries": entries()}
        with patch.object(musicdesk_downloader.yt_dlp, "YoutubeDL", FakeYoutubeDL):
            result = json.loads(musicdesk_downloader.list_playlist("https://music.youtube.com/playlist?list=PL1234567890&si=x"))
        self.assertEqual(result["title"], "Mix")
        self.assertEqual([(item["artist"], item["title"]) for item in result["entries"]], [("Rick Astley", "Never Gonna Give You Up")])
        self.assertEqual(seen["url"], "https://www.youtube.com/playlist?list=PL1234567890")
        self.assertEqual(seen["playlistend"], 200)

    ALBUM = "https://open.spotify.com/album/" + "a" * 22

    @staticmethod
    def embed_page(count):
        track = {"uri": "spotify:track:" + "b" * 22, "title": "Song", "subtitle": "Tyler, The Creator,\u00a0Other", "duration": 166400}
        episode = {"uri": "spotify:episode:" + "c" * 22, "title": "Talk", "subtitle": "Host", "duration": 1000}
        data = {"props": {"pageProps": {"state": {"data": {"entity": {"name": "List", "trackList": [track] * (count - 1) + [episode]}}}}}}
        return ('<html><script id="__NEXT_DATA__" type="application/json">' + json.dumps(data) + "</script></html>").encode()

    def test_reads_a_spotify_list_from_its_embed_page(self):
        with patch.object(musicdesk_downloader, "urlopen", return_value=io.BytesIO(self.embed_page(3))) as opened:
            result = json.loads(musicdesk_downloader.list_playlist(self.ALBUM + "?si=x"))
        self.assertEqual(opened.call_args.args[0].full_url, "https://open.spotify.com/embed/album/" + "a" * 22)
        self.assertEqual((result["title"], len(result["entries"]), result["maybe_more"]), ("List", 2, False))
        entry = result["entries"][0]
        self.assertEqual((entry["artist"], entry["title"], entry["duration"], entry["source"]), ("Tyler, The Creator", "Song", 166, "spotify"))
        with patch.object(musicdesk_downloader, "urlopen", return_value=io.BytesIO(self.embed_page(100))):
            self.assertTrue(json.loads(musicdesk_downloader.list_playlist(self.ALBUM))["maybe_more"])

    def test_a_changed_or_private_spotify_page_gives_a_readable_reason(self):
        for page, reason in ((b"<html></html>", "改版"),
                             (b'<script id="__NEXT_DATA__">{"props":{"pageProps":{"status":404}}}</script>', "私有")):
            with patch.object(musicdesk_downloader, "urlopen", return_value=io.BytesIO(page)), \
                 self.assertRaisesRegex((RuntimeError, ValueError), reason):
                musicdesk_downloader.list_playlist(self.ALBUM)

    def test_a_spotify_song_keeps_the_name_from_its_list(self):
        info = {"title": "PAINTER", "track": "PAINTER (feat. うぐ)"}
        listed = json.dumps({"title": "PAINTER (feat. ugu)", "expected_duration": 178})
        self.assertEqual(musicdesk_downloader._combine_metadata(info, listed)[0]["track"], "PAINTER (feat. ugu)")
        # Without a list, YouTube's clean track name is still better than a video title.
        self.assertEqual(musicdesk_downloader._combine_metadata(info, '{"title": "MV"}')[0]["track"], "PAINTER (feat. うぐ)")

    def test_reads_a_single_spotify_song_and_finds_its_upload(self):
        page = ('<meta property="og:title" content="only you"/><meta property="og:description" content="Mikazuki BIGWAVE · Album · Song · 2021"/>'
                '<meta property="og:image" content="https://i.scdn.co/image/big"/><meta name="music:duration" content="166"/>').encode()
        results = [{"id": "wrongsong00", "title": "only you live", "duration": 266}, {"id": "rightsong00", "title": "only you", "duration": 167}]
        with patch.object(musicdesk_downloader, "urlopen", return_value=io.BytesIO(page)) as opened, \
             patch.object(musicdesk_downloader, "_run_with_client_fallbacks", return_value=results):
            song = json.loads(musicdesk_downloader.extract_metadata("https://open.spotify.com/track/" + "b" * 22 + "?si=x"))
        self.assertEqual(opened.call_args.args[0].full_url, "https://open.spotify.com/track/" + "b" * 22)
        self.assertEqual({key: song[key] for key in ("title", "artist", "album", "year", "url", "expected_duration", "provider", "thumbnail")}, {
            "title": "only you", "artist": "Mikazuki BIGWAVE", "album": "Album", "year": "2021", "expected_duration": 166,
            "url": "https://www.youtube.com/watch?v=rightsong00", "provider": "spotify", "thumbnail": "https://i.scdn.co/image/big"})
        with patch.object(musicdesk_downloader, "urlopen", return_value=io.BytesIO(b"<html></html>")), self.assertRaisesRegex(RuntimeError, "改版"):
            musicdesk_downloader.extract_metadata("https://open.spotify.com/track/" + "b" * 22)

    def test_finds_the_upload_with_the_right_length_and_survives_a_missing_cover(self):
        results = [{"id": "wrongsong00", "title": "You're The Only One", "duration": 266},
                   {"id": "rightsong00", "title": "BIGWAVE - only you", "duration": 167}]
        with patch.object(musicdesk_downloader, "_run_with_client_fallbacks", return_value=results), \
             patch.object(musicdesk_downloader, "_json_request", side_effect=OSError):
            found = json.loads(musicdesk_downloader.find_spotify_song("b" * 22, "only you", "Mikazuki BIGWAVE", 166))
        self.assertEqual(found, {"source": "https://www.youtube.com/watch?v=rightsong00", "thumbnail": ""})


class ClientFallbackTests(unittest.TestCase):
    def setUp(self):
        sleeper = patch.object(musicdesk_downloader.time, "sleep")
        self.sleep = sleeper.start()
        self.addCleanup(sleeper.stop)

    def test_a_refused_download_gets_a_fresh_address_from_the_same_client(self):
        clients = []
        def action(options):
            clients.append(options.get("extractor_args"))
            if len(clients) < 3:
                raise RuntimeError("ERROR: unable to download video data: HTTP Error 403: Forbidden")
            return "ok"
        self.assertEqual(musicdesk_downloader._run_with_client_fallbacks({}, action), "ok")
        self.assertEqual(clients, [None, None, None])
        self.assertEqual(self.sleep.call_count, 2)

    def test_a_lasting_403_is_reported_as_it_is_and_a_cancel_never_retried(self):
        # The batch queue recognises the 403 and tries the song again at the end.
        def refused(_options): raise RuntimeError("HTTP Error 403: Forbidden")
        with self.assertRaisesRegex(RuntimeError, "403"):
            musicdesk_downloader._run_with_client_fallbacks({}, refused)
        calls = []
        def cancelled(_options):
            calls.append(1)
            raise musicdesk_downloader.yt_dlp.utils.DownloadCancelled("已取消下载。")
        with self.assertRaises(musicdesk_downloader.yt_dlp.utils.DownloadCancelled):
            musicdesk_downloader._run_with_client_fallbacks({}, cancelled)
        self.assertEqual(len(calls), 1)


class DownloaderTests(unittest.TestCase):
    def test_parses_lrc_timestamps_for_id3_synchronised_lyrics(self):
        parsed = musicdesk_downloader._parse_lrc_timestamps(
            "[00:02.5]later\n[00:01.23][00:03.00]repeat\n[00:04.00]<00:04.10>word<00:04.50>by\nuntimed"
        )
        self.assertEqual(parsed, [("repeat", 1230), ("later", 2500), ("repeat", 3000), ("word", 4100), ("by", 4500)])

    def test_lrc_parser_skips_timestamp_only_lines_and_plain_lyrics(self):
        self.assertEqual(
            musicdesk_downloader._parse_lrc_timestamps("[00:00.00]\nplain lyric"), []
        )

    def test_parsed_lrc_can_be_serialized_as_id3_sylt(self):
        from mutagen.id3 import ID3, SYLT

        frame = SYLT(
            encoding=3, lang="eng", format=2, type=1, desc="",
            text=musicdesk_downloader._parse_lrc_timestamps("[00:01.25]line"),
        )
        tags = ID3()
        tags.add(frame)
        self.assertEqual(tags.getall("SYLT")[0].text, [("line", 1250)])

    def test_wav_tags_and_lyrics_are_preserved_by_android_packager(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "track.wav"
            with wave.open(str(source), "wb") as audio:
                audio.setnchannels(1); audio.setsampwidth(2); audio.setframerate(8000)
                audio.writeframes(b"\x00\x00" * 800)
            tagged = musicdesk_downloader._write_metadata(source, {
                "title": "Song", "artist": "Artist", "track_number": "3/12", "genre": "J-pop",
                "lyrics": "[00:01.25]line",
            }, None)
            self.assertTrue(tagged)
            from mutagen.wave import WAVE
            tags = WAVE(source).tags
            self.assertEqual(tags.getall("TIT2")[0].text, ["Song"])
            self.assertEqual(tags.getall("TRCK")[0].text, ["3/12"])
            self.assertEqual(tags.getall("USLT")[0].text, "[00:01.25]line")

    def test_packages_local_audio_without_reencoding_and_writes_metadata(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "track.mp3"
            output = Path(directory) / "packaged.mp3"
            source.write_bytes(b"source audio bytes")
            with patch.object(musicdesk_downloader, "_write_metadata", return_value=True) as write_tags:
                result = musicdesk_downloader.package_audio_file(
                    str(source), str(output), json.dumps({"title": "New title"})
                )
            self.assertEqual(result, str(output))
            self.assertEqual(output.read_bytes(), source.read_bytes())
            self.assertEqual(write_tags.call_args.args[1], {"title": "New title"})

    def test_package_accepts_the_metadata_keys_sent_by_the_android_page(self):
        page_metadata = {
            "title": "Song", "artist": "Artist", "album": "Album", "album_artist": "Album artist",
            "release_year": "2024", "track_num": "3/12", "disc_num": "1/2", "genre": "J-pop",
            "composer": "Composer", "lyrics_format": "srt", "lyrics": "1\n00:00:02,120 --> 00:00:03,000\nLine",
        }
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "track.wav"
            output = Path(directory) / "packaged.wav"
            with wave.open(str(source), "wb") as audio:
                audio.setnchannels(1); audio.setsampwidth(2); audio.setframerate(8000)
                audio.writeframes(b"\x00\x00" * 800)
            musicdesk_downloader.package_audio_file(str(source), str(output), json.dumps(page_metadata))
            from mutagen.wave import WAVE
            tags = WAVE(output).tags
            self.assertEqual(tags.getall("TRCK")[0].text, ["3/12"])
            self.assertEqual(tags.getall("TPOS")[0].text, ["1/2"])
            self.assertEqual(tags.getall("TCON")[0].text, ["J-pop"])
            self.assertEqual(tags.getall("TCOM")[0].text, ["Composer"])
            self.assertEqual(tags.getall("TPE2")[0].text, ["Album artist"])
            self.assertEqual(str(tags.getall("TDRC")[0].text[0]), "2024")
            self.assertEqual(tags.getall("USLT")[0].text, "[00:02.12]Line")

    def test_package_rejects_unknown_lyrics_format_without_leaving_output(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "track.mp3"
            output = Path(directory) / "packaged.mp3"
            source.write_bytes(b"source audio bytes")
            with self.assertRaisesRegex(ValueError, "不支持的歌词格式"):
                musicdesk_downloader.package_audio_file(
                    str(source), str(output), json.dumps({"lyrics": "x", "lyrics_format": "bogus"})
                )
            self.assertFalse(output.exists())

    def test_package_refuses_empty_source(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "empty.mp3"
            source.touch()
            with self.assertRaisesRegex(ValueError, "为空"):
                musicdesk_downloader.package_audio_file(str(source), str(Path(directory) / "out.mp3"), "{}")

    def test_reads_local_tags_for_android_custom_form(self):
        class FakeAudio(dict):
            pass

        with patch.object(musicdesk_downloader.mutagen, "File", return_value=FakeAudio({
            "title": ["Song"], "artist": ["Artist"], "album": ["Album"],
            "albumartist": ["Album Artist"], "date": ["2024-09-01"], "lyrics": ["[00:01.00]line"],
        })):
            result = json.loads(musicdesk_downloader.read_local_audio_tags("unused.mp3"))
        self.assertEqual(result["title"], "Song")
        self.assertEqual(result["albumartist"], "Album Artist")
        self.assertEqual(result["year"], "2024-09-01")
        self.assertEqual(result["lyrics"], "[00:01.00]line")

    def test_rejects_unsupported_source_without_starting_ytdlp(self):
        with patch.object(musicdesk_downloader.yt_dlp, "YoutubeDL") as youtube_dl:
            with self.assertRaisesRegex(ValueError, "只支持"):
                musicdesk_downloader.download_audio("file:///private/file.mp3", "unused")
        youtube_dl.assert_not_called()

    def test_extracts_first_search_result_metadata_without_downloading(self):
        class FakeYoutubeDL:
            def __init__(self, options):
                self.options = options

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

            def extract_info(self, source, download):
                self.request = (source, download)
                return {"entries": [None, {
                    "title": "Track", "artist": "Artist", "webpage_url": "https://example.test/track",
                    "thumbnail": "https://example.test/cover.jpg", "duration": 123,
                }]}

        with patch.object(musicdesk_downloader.yt_dlp, "YoutubeDL", FakeYoutubeDL):
            result = json.loads(musicdesk_downloader.extract_metadata("ytsearch1:Artist Track"))

        self.assertEqual(result["title"], "Track")
        self.assertEqual(result["artist"], "Artist")
        self.assertEqual(result["url"], "https://example.test/track")
        self.assertEqual(result["duration"], 123)

    def test_searches_musicbrainz_and_returns_album_year_and_cover(self):
        response = {"recordings": [{
            "title": "Song", "score": 100,
            "artist-credit": [{"name": "Artist", "artist": {"name": "Artist"}}],
            "releases": [{
                "id": "release-id", "title": "Album", "date": "2020-03-12",
                "release-group": {"primary-type": "Album", "secondary-types": []},
            }],
        }]}
        with patch.object(musicdesk_downloader, "_musicbrainz_json", return_value=response) as request:
            result = json.loads(musicdesk_downloader.search_musicbrainz("Artist - Song"))

        self.assertEqual(result["title"], "Song")
        self.assertEqual(result["artist"], "Artist")
        self.assertEqual(result["album"], "Album")
        self.assertEqual(result["year"], "2020")
        self.assertEqual(result["cover"], "https://coverartarchive.org/release/release-id/front-500")
        self.assertIn("fmt=json", request.call_args.args[0])
        query = parse_qs(urlsplit(request.call_args.args[0]).query)["query"][0]
        self.assertEqual(query, build_musicbrainz_search_query("Song", "Artist"))

    def test_android_and_shared_metadata_parsers_use_the_same_artist_title_split(self):
        self.assertEqual(split_artist_title(" Artist — Song "), ("Artist", "Song"))
        self.assertEqual(musicdesk_downloader._split_metadata_query(" Artist — Song "), ("Artist", "Song"))

    def test_lyrics_lookup_uses_exact_then_search_fallback(self):
        with patch.object(musicdesk_downloader, "_json_request", side_effect=[
            RuntimeError("exact match unavailable"),
            [{"trackName": "Song", "artistName": "Artist", "syncedLyrics": "[00:01.00]line", "plainLyrics": "line"}],
        ]) as request:
            result = json.loads(musicdesk_downloader.lookup_lyrics("Song", "Artist"))
        self.assertEqual(result["lyrics"], "[00:01.00]line")
        self.assertEqual(result["synced_lyrics"], "[00:01.00]line")
        self.assertEqual(result["provider"], "LRCLIB")
        self.assertEqual(request.call_count, 2)
        self.assertIn("/api/get?", request.call_args_list[0].args[0])
        self.assertIn("/api/search?", request.call_args_list[1].args[0])

    def test_lyrics_lookup_retries_search_by_title_when_artist_query_misses(self):
        with patch.object(musicdesk_downloader, "_json_request", side_effect=[
            RuntimeError("exact match unavailable"),
            [],
            [{"trackName": "Song", "artistName": "Different Artist", "syncedLyrics": "[00:01.00]line"}],
        ]) as request:
            result = json.loads(musicdesk_downloader.lookup_lyrics("Song", "Artist"))
        self.assertEqual(result["lyrics"], "[00:01.00]line")
        self.assertEqual(request.call_count, 3)
        self.assertIn("q=Artist+Song", request.call_args_list[1].args[0])
        self.assertIn("q=Song", request.call_args_list[2].args[0])

    def test_lyrics_lookup_extracts_song_from_youtube_music_video_title(self):
        with patch.object(musicdesk_downloader, "_json_request", side_effect=[
            RuntimeError("full video title did not match"),
            {"trackName": "アンコール", "syncedLyrics": "[00:01.00]line"},
        ]) as request:
            result = json.loads(musicdesk_downloader.lookup_lyrics(
                "YOASOBI 「アンコール」 Official Music Video", "YOASOBI, Echoes"
            ))
        self.assertEqual(result["lyrics"], "[00:01.00]line")
        self.assertIn("track_name=%E3%82%A2%E3%83%B3%E3%82%B3%E3%83%BC%E3%83%AB", request.call_args_list[1].args[0])
        self.assertIn("artist_name=YOASOBI", request.call_args_list[1].args[0])

    def test_lyrics_lookup_prefers_original_language_version_of_translated_title(self):
        # MusicBrainz names YOASOBI's アイドル "Idol", which is also the title of the English
        # version. The downloaded MV's own title and length must decide which lyrics win.
        english = {"trackName": "Idol", "artistName": "YOASOBI", "duration": 226.0,
                   "syncedLyrics": "[00:00.58] Couldn't beat her smile"}
        japanese = {"trackName": "アイドル", "artistName": "YOASOBI", "duration": 226.0,
                    "syncedLyrics": "[00:00.58] 無敵の笑顔で荒らすメディア"}

        def fake_request(url, timeout=8):
            query = parse_qs(urlsplit(url).query)
            if "/api/get?" in url:
                self.assertEqual(query.get("duration"), ["226"])
                return japanese if query["track_name"] == ["アイドル"] else english
            return []

        with patch.object(musicdesk_downloader, "_json_request", side_effect=fake_request):
            result = json.loads(musicdesk_downloader.lookup_lyrics(
                "Idol", "YOASOBI", duration=225.8,
                source_title="YOASOBI「アイドル」 Official Music Video", source_artist="YOASOBI",
            ))
        self.assertIn("無敵の笑顔", result["lyrics"])

    def test_lyrics_lookup_ranks_search_results_by_script_and_audio_length(self):
        results = [
            {"trackName": "アイドル", "artistName": "YOASOBI", "duration": 222.0, "syncedLyrics": "[00:01.00] 相壊す"},
            {"trackName": "Idol", "artistName": "YOASOBI", "duration": 226.0, "syncedLyrics": "[00:01.00] Couldn't beat"},
            {"trackName": "アイドル", "artistName": "YOASOBI", "duration": 226.0, "syncedLyrics": "[00:01.00] 無敵の笑顔"},
        ]
        with patch.object(musicdesk_downloader, "_json_request",
                          side_effect=lambda url, timeout=8: results if "/api/search?" in url else {}):
            result = json.loads(musicdesk_downloader.lookup_lyrics(
                "Idol", "YOASOBI", duration=226, source_title="YOASOBI「アイドル」 Official Music Video",
            ))
        self.assertIn("無敵の笑顔", result["lyrics"])

    def test_lyrics_lookup_keeps_english_lyrics_for_english_audio(self):
        english = {"trackName": "Idol", "artistName": "YOASOBI", "duration": 213.0,
                   "syncedLyrics": "[00:00.58] Couldn't beat her smile"}
        with patch.object(musicdesk_downloader, "_json_request", return_value=english) as request:
            result = json.loads(musicdesk_downloader.lookup_lyrics(
                "Idol", "YOASOBI", duration=213, source_title="YOASOBI - Idol (English Version)",
            ))
        self.assertIn("Couldn't beat", result["lyrics"])
        self.assertEqual(request.call_count, 1)

    def test_download_looks_up_lyrics_against_downloaded_audio(self):
        with tempfile.TemporaryDirectory() as directory:
            audio = Path(directory) / "video.m4a"
            audio.write_bytes(b"audio")
            info = {"title": "YOASOBI「アイドル」 Official Music Video", "channel": "YOASOBI", "duration": 226,
                    "requested_downloads": [{"filepath": str(audio)}]}
            with patch.object(musicdesk_downloader, "_run_with_client_fallbacks", return_value=(info, audio)), \
                 patch.object(musicdesk_downloader, "_metadata_cover", return_value=None), \
                 patch.object(musicdesk_downloader, "_write_metadata", return_value=True), \
                 patch.object(musicdesk_downloader, "lookup_lyrics",
                              return_value=json.dumps({"lyrics": "[00:01.00]無敵", "synced_lyrics": "[00:01.00]無敵"})) as lookup:
                result = json.loads(musicdesk_downloader.download_audio_with_metadata(
                    "ytsearch1:YOASOBI Idol", directory,
                    json.dumps({"title": "Idol", "artist": "YOASOBI", "lookup_lyrics": True}),
                ))
        lookup.assert_called_once_with("Idol", "YOASOBI", duration=226,
                                       source_title="YOASOBI「アイドル」 Official Music Video", source_artist="YOASOBI")
        self.assertEqual(result["lyrics_status"], "synced")
        self.assertIn("無敵", result["tag_metadata"]["lyrics"])

    def test_download_without_lookup_flag_does_not_fetch_lyrics(self):
        with tempfile.TemporaryDirectory() as directory:
            audio = Path(directory) / "video.m4a"
            audio.write_bytes(b"audio")
            with patch.object(musicdesk_downloader, "_run_with_client_fallbacks", return_value=({"title": "Song"}, audio)), \
                 patch.object(musicdesk_downloader, "_metadata_cover", return_value=None), \
                 patch.object(musicdesk_downloader, "_write_metadata", return_value=True), \
                 patch.object(musicdesk_downloader, "lookup_lyrics") as lookup:
                result = json.loads(musicdesk_downloader.download_audio_with_metadata(
                    "ytsearch1:Song", directory, json.dumps({"lyrics": "plain words"})))
        lookup.assert_not_called()
        self.assertEqual(result["lyrics_status"], "plain")

    def test_search_metadata_overrides_source_fields_for_download_tags(self):
        info, cover = musicdesk_downloader._combine_metadata(
            {"title": "YouTube title", "artist": "Channel", "thumbnail": "https://example.test/source.jpg"},
            json.dumps({"title": "Catalog title", "artist": "Catalog artist", "album": "Catalog album", "albumartist": "Album artist", "year": "2021", "lyrics": "[00:01.00]line", "cover": "data:image/jpeg;base64,/9j/"}),
        )
        self.assertEqual(info["title"], "Catalog title")
        self.assertEqual(info["artist"], "Catalog artist")
        self.assertEqual(info["album"], "Catalog album")
        self.assertEqual(info["album_artist"], "Album artist")
        self.assertEqual(info["release_year"], "2021")
        self.assertEqual(info["lyrics"], "[00:01.00]line")
        self.assertEqual(cover, "data:image/jpeg;base64,/9j/")

    def test_custom_package_metadata_includes_advanced_fields_and_normalizes_srt(self):
        metadata, _cover = musicdesk_downloader._combine_metadata({}, json.dumps({
            "track_num": "3/12", "disc_num": "1", "genre": "J-pop", "composer": "Composer",
            "lyrics_format": "srt", "lyrics": "1\n00:00:02,120 --> 00:00:03,000\nLine",
        }))
        self.assertEqual(metadata["track_number"], "3/12")
        self.assertEqual(metadata["disc_number"], "1")
        self.assertEqual(metadata["genre"], "J-pop")
        self.assertEqual(metadata["composer"], "Composer")
        self.assertEqual(metadata["lyrics"], "[00:02.12]Line")

    def test_writes_available_tags_to_mutagen_comment_container(self):
        class FakeAudio:
            def __init__(self):
                self.tags = {}
                self.saved = False

            def save(self):
                self.saved = True

        audio = FakeAudio()
        with patch.object(musicdesk_downloader.mutagen, "File", return_value=audio):
            result = musicdesk_downloader._write_metadata(Path("sample.ogg"), {
                "title": "Sample", "artist": "Artist", "album": "Album", "release_date": "20240615",
            }, None)

        self.assertTrue(result)
        self.assertEqual(audio.tags["title"], ["Sample"])
        self.assertEqual(audio.tags["artist"], ["Artist"])
        self.assertEqual(audio.tags["album"], ["Album"])
        self.assertEqual(audio.tags["date"], ["2024"])
        self.assertTrue(audio.saved)

    def test_download_embeds_tags_and_thumbnail_status_in_result(self):
        with tempfile.TemporaryDirectory() as directory:
            audio_file = Path(directory) / "sample.m4a"
            captured_options = {}

            class FakeYoutubeDL:
                def __init__(self, options):
                    self.options = options
                    captured_options.update(options)

                def __enter__(self):
                    return self

                def __exit__(self, *_args):
                    return False

                def extract_info(self, source, download):
                    audio_file.write_bytes(b"audio")
                    return {
                        "title": "Sample / Track", "artist": "Artist", "thumbnail": "https://example.test/cover.jpg",
                        "requested_downloads": [{"filepath": str(audio_file)}],
                    }

                @staticmethod
                def prepare_filename(_info):
                    return str(audio_file)

            with patch.object(musicdesk_downloader.yt_dlp, "YoutubeDL", FakeYoutubeDL), \
                 patch.object(musicdesk_downloader, "_download_thumbnail", return_value=(b"cover", "image/jpeg", Path("cover.jpg"))) as thumbnail, \
                 patch.object(musicdesk_downloader, "_write_metadata", return_value=True) as write_metadata:
                result = json.loads(musicdesk_downloader.download_audio_with_metadata("https://example.test/song", directory, json.dumps({"title": "Catalog Track", "artist": "Catalog Artist"})))

            self.assertEqual(result["path"], str(audio_file))
            self.assertEqual(result["title"], "Catalog Track")
            self.assertTrue(result["metadata_embedded"])
            self.assertTrue(result["cover_embedded"])
            self.assertTrue(captured_options["writethumbnail"])
            self.assertEqual(result["cover_path"], "cover.jpg")
            self.assertEqual(result["tag_metadata"]["artist"], "Catalog Artist")
            self.assertEqual(result["tag_metadata"]["title"], "Catalog Track")
            thumbnail.assert_called_once()
            write_metadata.assert_called_once()
            self.assertEqual(write_metadata.call_args.args[1]["artist"], "Catalog Artist")

    def test_detects_webp_thumbnail_for_android_cover_conversion(self):
        image = b"RIFF" + (4).to_bytes(4, "little") + b"WEBP"
        self.assertEqual(musicdesk_downloader._image_mime(image), "image/webp")

    def test_download_falls_back_to_ytdlp_thumbnail_when_catalog_cover_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            audio_file = Path(directory) / "sample.m4a"

            class FakeYoutubeDL:
                def __init__(self, options): pass
                def __enter__(self): return self
                def __exit__(self, *_args): return False
                def extract_info(self, _source, download):
                    audio_file.write_bytes(b"audio")
                    return {"title": "Sample", "thumbnail": "https://example.test/ytdlp.jpg",
                            "requested_downloads": [{"filepath": str(audio_file)}]}
                @staticmethod
                def prepare_filename(_info): return str(audio_file)

            valid_cover = (b"thumbnail", "image/jpeg", Path("cover.jpg"))
            with patch.object(musicdesk_downloader.yt_dlp, "YoutubeDL", FakeYoutubeDL), \
                 patch.object(musicdesk_downloader, "_metadata_cover", side_effect=[None, valid_cover]) as cover_lookup, \
                 patch.object(musicdesk_downloader, "_write_metadata", return_value=True) as write_metadata:
                result = json.loads(musicdesk_downloader.download_audio_with_metadata(
                    "https://example.test/song", directory,
                    json.dumps({"cover": "https://coverartarchive.org/release/missing/front-500"}),
                ))

            self.assertTrue(result["cover_embedded"])
            self.assertEqual(cover_lookup.call_args_list[1].args[0], "https://example.test/ytdlp.jpg")
            self.assertEqual(write_metadata.call_args.args[2], valid_cover)

    def test_returns_untagged_file_when_container_is_not_supported(self):
        with tempfile.TemporaryDirectory() as directory:
            audio_file = Path(directory) / "sample.webm"
            audio_file.write_bytes(b"audio")
            with patch.object(musicdesk_downloader.mutagen, "File", return_value=None):
                result = musicdesk_downloader._write_metadata(audio_file, {"title": "Sample"}, None)
        self.assertFalse(result)


if __name__ == "__main__":
    unittest.main()

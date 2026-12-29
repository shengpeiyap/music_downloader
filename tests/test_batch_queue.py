import http.client, json, sys, tempfile, threading, time, unittest, zipfile
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from musicdesk_core import batch, matching


def track(i, title=None):
    return {"id": f"abcdefghi{i:02d}"[:11], "title": title or f"Song {i}", "artist": "A", "duration": 100, "thumbnail": ""}


def wait(job, timeout=5):
    end = time.time() + timeout
    while job.state in ("queued", "running") and time.time() < end:
        time.sleep(0.02)


class DurationMatchTests(unittest.TestCase):
    # Real results for a playlist song whose first YouTube hit is a different song.
    RESULTS = [
        {"id": "wrong", "title": "You're The Only One", "duration": 266},
        {"id": "other", "title": "Mikazuki Bigwave - Just U and Me", "duration": 170},
        {"id": "remix", "title": "only you (Remix)", "duration": 166},
        {"id": "right", "title": "ミカヅキBIGWAVE - only you", "duration": 167},
    ]

    def pick(self, results, title, duration):
        return matching.choose_search_result(results, title, duration)["id"]

    def test_wrong_first_result_is_replaced_by_the_matching_song(self):
        self.assertEqual(self.pick(self.RESULTS, "only you - feat. Someone", 166), "right")

    def test_first_result_is_kept_when_it_fits_or_nothing_clearly_better_exists(self):
        self.assertEqual(self.pick(self.RESULTS, "only you", 260), "wrong")
        self.assertEqual(self.pick(self.RESULTS, "only you", 0), "wrong")
        self.assertEqual(self.pick(self.RESULTS, "Hakuchuumu", 166), "wrong")  # length alone is not enough
        self.assertIsNone(matching.choose_search_result([], "x", 100))

    def test_remix_is_allowed_when_it_was_asked_for(self):
        self.assertEqual(self.pick(self.RESULTS, "only you (Remix)", 166), "remix")

    def test_job_reports_songs_whose_length_is_wrong(self):
        lengths = {"Song 0": 104, "Song 1": 200, "Song 2": 0}
        def make(t, o, d):
            t["actual_duration"] = lengths[t["title"]]
            f = d / f"{t['title']}.mp3"; f.write_bytes(b"x"); return f
        job = batch.BatchJob([track(i) for i in range(3)], {})
        job.run(make)
        self.assertEqual(job.snapshot()["doubtful"], [{"title": "Song 1", "artist": "A", "expected": 100, "actual": 200}])
        self.assertEqual((job.succeeded, job.failed), (3, []))
        job.cleanup()


class BatchTests(unittest.TestCase):
    def test_batch_longer_than_an_hour_keeps_its_songs(self):
        def make(t, o, d):
            f = d / f"{t['title']}.mp3"; f.write_bytes(b"x"); return f
        mgr = batch.BatchManager()
        real_time, start = time.time, time.time()
        try:
            batch.time.time = lambda: start - 2 * batch.JOB_TTL_SECONDS
            gate = threading.Event()
            job = mgr.start([track(0), track(1)], {}, lambda *a: (gate.wait(5), make(*a))[1])
        finally:
            batch.time.time = real_time
        gate.set(); wait(job)
        while job.finished is None: time.sleep(0.01)
        mgr.prune()
        self.assertIs(mgr.get(job.id), job)
        self.assertTrue(job.zip_path.is_file())
        self.assertEqual(list(job.files_dir.iterdir()), [])  # not stored twice
        job.finished -= batch.JOB_TTL_SECONDS + 1
        mgr.prune()
        self.assertIsNone(mgr.get(job.id))
        self.assertFalse(job.workdir.exists())

    def test_parallel_limit_is_respected_and_names_do_not_collide(self):
        for asked, expected in ((1, 1), (3, 3), (9, batch.MAX_PARALLEL)):
            running, peak, lock = 0, 0, threading.Lock()
            def make(t, o, d):
                nonlocal running, peak
                with lock:
                    running += 1; peak = max(peak, running)
                time.sleep(0.02)
                with tempfile.TemporaryDirectory() as tmp:
                    f = Path(tmp) / "same.mp3"; f.write_bytes(t["title"].encode()); batch.move_into(d, f)
                with lock: running -= 1
            job = batch.BatchJob([track(i) for i in range(12)], {"parallel": asked})
            job.run(make)
            self.assertEqual((peak, job.succeeded, job.index), (expected, 12, 12))
            with zipfile.ZipFile(job.zip_path) as z:
                self.assertEqual({z.read(n).decode() for n in z.namelist()}, {f"Song {i}" for i in range(12)})
            job.cleanup()

    def _throttled_job(self, count, parallel, process):
        saved, batch.RETRY_PAUSE_SECONDS = batch.RETRY_PAUSE_SECONDS, 0
        try:
            job = batch.BatchJob([track(i) for i in range(count)], {"parallel": parallel}); job.run(process)
        finally:
            batch.RETRY_PAUSE_SECONDS = saved
        self.addCleanup(job.cleanup)
        return job

    def test_throttling_drops_to_one_and_retries_once(self):
        tries, running, late_peak, lock = {}, 0, 0, threading.Lock()
        def process(t, o, d):
            nonlocal running, late_peak
            with lock:
                running += 1; tries[t["title"]] = tries.get(t["title"], 0) + 1
                if sum(tries.values()) > 8: late_peak = max(late_peak, running)
            time.sleep(0.01)
            with lock: running -= 1
            if t["title"] == "Song 5" or (tries[t["title"]] == 1 and int(t["title"][5:]) < 4):
                raise batch.ThrottledError("slow down")
            (d / f"{t['title']}.mp3").write_bytes(b"x")
        job = self._throttled_job(20, 3, process)
        snap = job.snapshot()
        self.assertTrue(snap["slowed"])
        self.assertEqual(late_peak, 1)
        self.assertEqual((snap["done"], snap["succeeded"]), (20, 19))
        self.assertEqual([f["title"] for f in snap["failed"]], ["Song 5"])
        self.assertEqual(tries["Song 5"], 2)
        self.assertEqual(snap["active"], [])

    def test_ordinary_failures_neither_slow_down_nor_retry(self):
        calls = []
        def process(t, o, d):
            calls.append(t["title"]); raise ValueError("no match")
        job = self._throttled_job(6, 2, process)
        self.assertFalse(job.slowed)
        self.assertEqual((len(calls), len(job.failed), job.index), (6, 6, 6))

    def test_cancel_during_parallel_download_stops_new_songs(self):
        calls = []
        def process(t, o, d):
            calls.append(1); job.cancel_event.set(); time.sleep(0.02)
        job = batch.BatchJob([track(i) for i in range(20)], {"parallel": 3}); self.addCleanup(job.cleanup)
        job.run(process)
        self.assertEqual(job.state, "cancelled")
        self.assertLessEqual(len(calls), 3)

    def test_close_removes_every_job(self):
        mgr = batch.BatchManager()
        job = mgr.start([track(0)], {}, lambda t, o, d: (d / "a.mp3").write_bytes(b"x"))
        wait(job)
        mgr.close()
        self.assertFalse(job.workdir.exists())
        self.assertIsNone(mgr.get(job.id))

    def test_parse_playlist_url(self):
        ok = batch.parse_playlist_url("https://music.youtube.com/playlist?list=PLabcdefghijk123")
        self.assertEqual(ok["url"], "https://www.youtube.com/playlist?list=PLabcdefghijk123")
        for bad in ("http://youtube.com/playlist?list=PLabcdefghijk123", "https://evil.com/playlist?list=PLabcdefghijk123",
                    "https://www.youtube.com/watch?v=abcdefghijk&list=PLabcdefghijk123", "https://www.youtube.com/playlist?list=x"):
            with self.assertRaises(ValueError):
                batch.parse_playlist_url(bad)

    def test_clean_entry(self):
        e = batch.clean_playlist_entry({"id": "abcdefghijk", "title": "Foo - Bar", "uploader": "X - Topic"})
        self.assertEqual((e["artist"], e["title"]), ("Foo", "Bar"))
        self.assertEqual(e["source"], "youtube")
        repeated = batch.clean_playlist_entry({"id": "abcdefghijk", "title": "Becky G - Por el contrario ft. X", "uploader": "Becky G"})
        self.assertEqual((repeated["artist"], repeated["title"]), ("Becky G", "Por el contrario ft. X"))
        reversed_title = batch.clean_playlist_entry({"id": "abcdefghijk", "title": "Song - Becky G", "uploader": "Becky G"})
        self.assertEqual((reversed_title["artist"], reversed_title["title"]), ("Becky G", "Song - Becky G"))
        self.assertIsNone(batch.clean_playlist_entry({"id": "bad", "title": "t"}))
        self.assertIsNone(batch.clean_playlist_entry({"id": "abcdefghijk", "title": "[Private video]"}))

    def test_parse_playlist_url_spotify(self):
        pl = batch.parse_playlist_url("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123")
        self.assertEqual(pl, {"id": "37i9dQZF1DXcBWIGoYBM5M", "url": "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", "kind": "spotify-playlist"})
        al = batch.parse_playlist_url("https://open.spotify.com/album/31JQweeO9WbTQo3TtNUUTh")
        self.assertEqual((al["kind"], al["id"]), ("spotify-album", "31JQweeO9WbTQo3TtNUUTh"))
        for bad in ("https://open.spotify.com/track/31JQweeO9WbTQo3TtNUUTh",
                    "https://open.spotify.com/playlist/tooshort",
                    "http://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"):
            with self.assertRaises(ValueError):
                batch.parse_playlist_url(bad)

    def test_clean_spotify_track_entry(self):
        raw = {
            "name": "Song Title", "song_id": "4cOdK2wGLETKBW3PvgPWqT",
            "artists": ["Artist A", "Artist B"], "duration": 215,
            "cover_url": "https://i.scdn.co/image/abc",
        }
        e = batch.clean_spotify_track_entry(raw)
        self.assertEqual(e, {
            "id": "4cOdK2wGLETKBW3PvgPWqT", "title": "Song Title", "artist": "Artist A, Artist B",
            "duration": 215, "thumbnail": "https://i.scdn.co/image/abc", "source": "spotify",
        })
        self.assertIsNone(batch.clean_spotify_track_entry({"song_id": "tooshort", "name": "x"}))
        self.assertIsNone(batch.clean_spotify_track_entry({"song_id": "4cOdK2wGLETKBW3PvgPWqT", "name": ""}))
        # /api/batch re-cleans its own previously-cleaned shape (round-tripped from the browser).
        self.assertEqual(batch.clean_spotify_track_entry(e), e)

    def test_queue_skips_failures_dedupes_names_and_zips(self):
        def process(t, opts, dest):
            if t["title"] == "Song 1":
                raise ValueError("boom")
            f = batch.unique_name(dest, "same.mp3")
            f.write_bytes(b"x")
            return f
        mgr = batch.BatchManager()
        job = mgr.start([track(0), track(1), track(2)], {}, process)
        wait(job)
        snap = job.snapshot()
        self.assertEqual(snap["state"], "done")
        self.assertEqual((snap["total"], snap["succeeded"]), (3, 2))
        self.assertEqual(len(snap["failed"]), 1)
        self.assertTrue(snap["ready"])
        with zipfile.ZipFile(job.zip_path) as z:
            self.assertEqual(sorted(z.namelist()), ["same (1).mp3", "same.mp3"])
        job.cleanup()

    def test_saved_songs_survive_a_page_that_does_not_answer(self):
        def process(t, opts, dest):
            f = dest / f"{t['title']}.mp3"
            f.write_bytes(b"x")
            return f
        def announce(path):
            raise RuntimeError("window closed")
        with tempfile.TemporaryDirectory() as folder:
            job = batch.BatchManager().start([track(0), track(1)], {}, process, dest_dir=Path(folder), on_saved=announce)
            wait(job)
            snap = job.snapshot()
            self.assertEqual((snap["succeeded"], snap["failed"], snap["ready"], snap["saved"]), (2, [], False, True))
            job.cleanup()
            self.assertEqual(len(list(Path(folder).iterdir())), 2)

    def test_single_active_job_and_cancel(self):
        gate = threading.Event()
        def slow(t, o, d):
            gate.wait(2)
            f = d / f"{t['id']}.mp3"; f.write_bytes(b"x"); return f
        mgr = batch.BatchManager()
        job = mgr.start([track(0), track(1), track(2)], {}, slow)
        with self.assertRaises(RuntimeError):
            mgr.start([track(3)], {}, slow)
        self.assertTrue(mgr.cancel(job.id))
        gate.set()
        wait(job)
        self.assertEqual(job.state, "cancelled")
        self.assertLess(job.snapshot()["succeeded"], 3)
        job.cleanup()

    def test_limits(self):
        mgr = batch.BatchManager()
        with self.assertRaises(ValueError):
            mgr.start([], {}, lambda *a: None)
        with self.assertRaises(ValueError):
            mgr.start([track(0)] * (batch.MAX_BATCH_TRACKS + 1), {}, lambda *a: None)

    def test_listing_job_reports_result_and_error(self):
        mgr = batch.ListingManager()
        ok_job = mgr.start("u1", lambda url: {"title": "PL", "entries": [track(0)]})
        bad_job = mgr.start("u2", lambda url: (_ for _ in ()).throw(ValueError("boom")))
        end = time.time() + 5
        while {ok_job.state, bad_job.state} & {"queued", "running"} and time.time() < end:
            time.sleep(0.02)
        self.assertEqual(ok_job.snapshot(), {"id": ok_job.id, "state": "done", "title": "PL", "entries": [track(0)]})
        self.assertEqual(bad_job.snapshot(), {"id": bad_job.id, "state": "error", "error": "boom"})
        self.assertIsNone(mgr.get("missing"))


def local_assets_from(html):
    from tools.page_assets import local_assets
    with tempfile.TemporaryDirectory() as tmp:
        page = Path(tmp) / "index.html"; page.write_text(html, encoding="utf-8")
        return local_assets(page)


class PageCachingTests(unittest.TestCase):
    def test_a_changed_script_gets_a_new_url(self):
        from desktop.server import render_page
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "index.html").write_text('<script src="https://cdn.example/x.js"></script><script src="a.js"></script><script src="gone.js"></script>', encoding="utf-8")
            (root / "a.js").write_text("1"); first = render_page(root)
            self.assertEqual(first, render_page(root))
            (root / "a.js").write_text("2"); self.assertNotEqual(first, render_page(root))
            self.assertIn(b'src="https://cdn.example/x.js"', first)
            self.assertIn(b'src="gone.js"', first)

    def test_page_files_are_revalidated_so_old_html_never_meets_new_scripts(self):
        import app
        server = app.create_musicdesk_server("127.0.0.1", 0)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            def get(path, headers=None):
                c = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=5)
                c.request("GET", path, headers=headers or {}); r = c.getresponse(); r.body = r.read(); c.close(); return r
            for path in ("/web/download.js", "/i18n.js"):
                r = get(path)
                self.assertEqual((r.status, r.getheader("Cache-Control")), (200, "no-cache"), path)
                again = get(path, {"If-Modified-Since": r.getheader("Last-Modified")})
                self.assertEqual((again.status, again.getheader("Cache-Control")), (304, "no-cache"), path)
            self.assertIsNone(get("/api/status").getheader("Cache-Control"))
            from tools.page_assets import local_assets
            page = get("/", {"If-Modified-Since": "Fri, 01 Jan 2100 00:00:00 GMT"})
            self.assertEqual((page.status, page.getheader("Cache-Control")), (200, "no-cache"))
            served = local_assets_from(page.body.decode("utf-8"))
            self.assertEqual([ref.split("?v=")[0] for ref in served], local_assets())
            for ref in served:
                self.assertRegex(ref, r"\?v=[0-9a-f]{12}$")
                self.assertEqual(get("/" + ref).status, 200, ref)
        finally:
            server.shutdown(); server.server_close()


class BatchEndpointTests(unittest.TestCase):
    def test_endpoints(self):
        import app
        server = app.create_musicdesk_server("127.0.0.1", 0) if hasattr(app, "create_musicdesk_server") else None
        self.assertIsNotNone(server)
        seen_options = []
        def fake(t, o, d):
            seen_options.append(o)
            f = d / "a.mp3"; f.write_bytes(b"x"); return f
        orig_proc, orig_list = app.process_batch_track, app.list_playlist_entries
        app.process_batch_track = fake
        app.list_playlist_entries = lambda url: {"title": "PL", "entries": [track(0), track(1)]}
        worker = threading.Thread(target=server.serve_forever, daemon=True); worker.start()
        try:
            c = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=5)
            def call(method, path, body=None):
                c.request(method, path, body=json.dumps(body) if body is not None else None, headers={"Content-Type": "application/json"})
                r = c.getresponse(); return r.status, r.read()
            s, b = call("POST", "/api/playlist/start", {"url": "https://music.youtube.com/playlist?list=PLabcdefghijk123"})
            self.assertEqual(s, 200)
            listing_jid = json.loads(b)["job_id"]
            for _ in range(100):
                s, b = call("GET", f"/api/playlist/{listing_jid}")
                if json.loads(b)["state"] in ("done", "error"): break
                time.sleep(0.05)
            self.assertEqual(json.loads(b)["state"], "done")
            self.assertEqual(len(json.loads(b)["entries"]), 2)
            s, _ = call("GET", "/api/playlist/" + "0" * 32); self.assertEqual(s, 404)
            s, _ = call("POST", "/api/batch", {"tracks": "nope"}); self.assertEqual(s, 400)
            for bad in (0, 4, "2", True):
                s, _ = call("POST", "/api/batch", {"tracks": [track(0)], "parallel": bad}); self.assertEqual(s, 400, bad)
            s, b = call("POST", "/api/batch", {"tracks": [track(0), track(1)], "format": "mp3", "bitrate": "192", "preferred_engine": "ytdlp", "parallel": 3})
            self.assertEqual(s, 200); jid = json.loads(b)["job_id"]
            for _ in range(100):
                s, b = call("GET", f"/api/batch/{jid}")
                if json.loads(b)["state"] == "done": break
                time.sleep(0.05)
            self.assertEqual(json.loads(b)["succeeded"], 2)
            self.assertTrue(all(o["preferred_engine"] == "ytdlp" for o in seen_options))
            self.assertTrue(all(o["parallel"] == 3 for o in seen_options))
            s, b = call("GET", f"/api/batch/{jid}/zip"); self.assertEqual(s, 200)
            self.assertTrue(b.startswith(b"PK"))
            s, _ = call("GET", "/api/batch/" + "0" * 32); self.assertEqual(s, 404)
            spotify_track = {
                "id": "4cOdK2wGLETKBW3PvgPWqT", "title": "Song Title", "artist": "Artist A",
                "duration": 200, "thumbnail": "https://i.scdn.co/image/abc", "source": "spotify",
            }
            s, b = call("POST", "/api/batch", {"tracks": [spotify_track], "format": "mp3", "bitrate": "192"})
            self.assertEqual(s, 200)
            jid = json.loads(b)["job_id"]
            for _ in range(100):
                s, b = call("GET", f"/api/batch/{jid}")
                if json.loads(b)["state"] == "done": break
                time.sleep(0.05)
            self.assertEqual(json.loads(b)["succeeded"], 1)
        finally:
            app.process_batch_track, app.list_playlist_entries = orig_proc, orig_list
            server.shutdown(); server.server_close()


if __name__ == "__main__":
    unittest.main()

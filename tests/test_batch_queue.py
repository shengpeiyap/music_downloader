import http.client, json, sys, threading, time, unittest, zipfile
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from musicdesk_core import batch


def track(i, title=None):
    return {"id": f"abcdefghi{i:02d}"[:11], "title": title or f"Song {i}", "artist": "A", "duration": 100, "thumbnail": ""}


def wait(job, timeout=5):
    end = time.time() + timeout
    while job.state in ("queued", "running") and time.time() < end:
        time.sleep(0.02)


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
            s, b = call("POST", "/api/batch", {"tracks": [track(0), track(1)], "format": "mp3", "bitrate": "192", "preferred_engine": "ytdlp"})
            self.assertEqual(s, 200); jid = json.loads(b)["job_id"]
            for _ in range(100):
                s, b = call("GET", f"/api/batch/{jid}")
                if json.loads(b)["state"] == "done": break
                time.sleep(0.05)
            self.assertEqual(json.loads(b)["succeeded"], 2)
            self.assertTrue(all(o["preferred_engine"] == "ytdlp" for o in seen_options))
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

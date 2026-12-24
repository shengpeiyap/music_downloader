package com.musicdesk.android;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DownloadTrackerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File ready;
    private DownloadTracker tracker;

    @Before public void setUp() {
        ready = new File(temp.getRoot(), "ready");
        tracker = new DownloadTracker(ready);
    }

    private File song(String name) throws IOException {
        File file = temp.newFile(name);
        Files.write(file.toPath(), new byte[]{1, 2, 3});
        return file;
    }

    @Test public void onlyOneDownloadRunsAtATime() {
        assertTrue(tracker.begin("A"));
        assertFalse(tracker.begin("B"));
        assertEquals("A", tracker.title());
    }

    @Test public void cancellingTellsTheDownloaderToStop() {
        tracker.begin("A");
        assertTrue(tracker.report(40));
        assertEquals(40, tracker.percent());
        tracker.cancel();
        assertFalse(tracker.report(41));
        tracker.fail("cancelled");
        assertEquals("cancelled", tracker.take().error);
        assertTrue("the next download starts clean", tracker.begin("B") && tracker.report(0));
    }

    @Test public void resultIsDeliveredOnce() throws IOException {
        tracker.begin("A");
        assertNull(tracker.take());
        tracker.finish(song("a.mp3"), "warn", "synced");
        DownloadTracker.Result result = tracker.take();
        assertTrue(result.file.isFile());
        assertEquals("warn", result.warning);
        assertNull(tracker.take());
        assertFalse("an unsaved song must not be overwritten", tracker.begin("B"));
        tracker.done();
        assertFalse(result.file.exists());
        assertTrue(tracker.begin("B"));
    }

    @Test public void finishedSongSurvivesTheProcess() throws IOException {
        tracker.begin("アイドル");
        tracker.finish(song("YOASOBI - アイドル.mp3"), "", "synced");
        DownloadTracker restarted = new DownloadTracker(ready);
        assertEquals("アイドル", restarted.title());
        DownloadTracker.Result result = restarted.take();
        assertEquals("YOASOBI - アイドル.mp3", result.file.getName());
        assertEquals("synced", result.lyricsStatus);
        restarted.done();
        assertNull(new DownloadTracker(ready).take());
    }

    @Test public void songIsOfferedAgainWhenTheScreenWithTheDialogIsGone() throws IOException {
        tracker.begin("A");
        tracker.finish(song("a.mp3"), "", "");
        assertNotNull(tracker.take());
        assertNotNull(tracker.resumeSaving());
        tracker.offerAgain();
        assertNotNull(tracker.take());
    }
}

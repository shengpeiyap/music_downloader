package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ShownPlaybackTest {
    private static final long NOW = 1_800_000_000_000L;
    private final ShownPlayback shown = new ShownPlayback();

    private boolean report(String song, double position, boolean playing, long now) {
        return shown.report(song, position, 200, playing, "shuffle+repeat-all", "", now, now);
    }

    @Test public void timeGoesOnBetweenReportsButNotPastTheEnd() {
        report("a", 10, true, NOW);
        assertEquals(12.5, shown.position(NOW + 2500), 0.001);
        assertEquals(200, shown.position(NOW + 900_000), 0.001);
        shown.setPlaying(false, NOW + 5000);
        assertEquals(15, shown.position(NOW + 60_000), 0.001);
    }

    @Test public void aLateReportAboutThePreviousSongIsIgnored() {
        report("a", 10, true, NOW);
        shown.start("b", NOW);
        assertFalse(report("a", 11, true, NOW + 300));
        assertEquals("b", shown.uri());
        assertTrue(report("b", 0, true, NOW + 500));
        assertTrue("the next song may follow at once", report("c", 0, true, NOW + 600));
    }

    @Test public void aSongThePlayerCouldNotReadGivesWayAfterAMoment() {
        shown.start("broken", NOW);
        assertFalse(report("next", 0, true, NOW + 999));
        assertTrue(report("next", 1, true, NOW + ShownPlayback.SETTLE_MS));
    }

    @Test public void choosingASongKeepsTheMode() {
        report("a", 10, true, NOW);
        shown.start("b", NOW);
        assertTrue(shown.shuffle() && shown.repeatsAll() && !shown.repeatsOne() && shown.playing());
    }

    @Test public void shufflingDoesNotChangeHowSongsRepeat() {
        for (String repeat : new String[]{"", "repeat-all", "repeat-one"}) {
            String inOrder = repeat.isEmpty() ? "sequential" : repeat, shuffled = repeat.isEmpty() ? "shuffle" : "shuffle+" + repeat;
            shown.report("a", 0, 200, true, inOrder, "", NOW, NOW);
            shown.setShuffle(true);
            assertEquals(shuffled, shown.mode());
            shown.setShuffle(true);
            assertEquals(shuffled, shown.mode());
            shown.setShuffle(false);
            assertEquals(inOrder, shown.mode());
        }
    }

    @Test public void playAfterTheEndStartsTheSongAgain() {
        report("a", 199.8, false, NOW);
        assertEquals(0, shown.resumeAt(NOW), 0);
        shown.seek(50, NOW);
        assertEquals(50, shown.resumeAt(NOW), 0);
    }

    @Test public void noticesWhenThePlayerHasGoneSilent() {
        report("a", 10, true, NOW);
        assertFalse(shown.overdue(NOW + 15_000));
        assertTrue(shown.overdue(NOW + 15_001));
        shown.setPlaying(false, NOW + 15_001);
        assertFalse(shown.overdue(NOW + 99_000));
    }

    @Test public void readsTheSleepTimer() {
        assertEquals(0, shown.sleepMinutes(NOW));
        shown.report("a", 0, 1, true, "sequential", "song", NOW, NOW);
        assertEquals(-1, shown.sleepMinutes(NOW));
        shown.report("a", 0, 1, true, "sequential", String.valueOf(NOW + 90_000), NOW, NOW);
        assertEquals(2, shown.sleepMinutes(NOW));
        assertEquals(0, shown.sleepMinutes(NOW + 100_000));
    }

    @Test public void writesTimes() {
        assertEquals("0:00", ShownPlayback.clock(-1));
        assertEquals("4:03", ShownPlayback.clock(243.9));
        assertEquals("1:02:05", ShownPlayback.clock(3725));
    }

    @Test public void anEmptiedQueueStaysEmptyWhenALateReportArrives() {
        ShownPlayback playback = new ShownPlayback();
        playback.start("a", 1_000);
        playback.clear(5_000);
        org.junit.Assert.assertFalse(playback.report("a", 3, 100, true, "sequential", "", 5_000, 5_100));
        org.junit.Assert.assertEquals("", playback.uri());
        org.junit.Assert.assertFalse(playback.playing());
    }
}

package com.musicdesk.android;

import static org.junit.Assert.*;

import org.junit.Test;

public class SleepTimerTest {
    private static final long NOW = 1_800_000_000_000L;
    private final SleepTimer timer = new SleepTimer();

    @Test public void theMusicFadesOutAndThenStops() {
        timer.set(60_000, NOW);
        assertEquals(1, timer.volume(NOW), 0);
        assertEquals(50_000, timer.nextCheck(NOW));  // nothing to do until the fade
        assertEquals(0.5, timer.volume(NOW + 55_000), 0.001);
        assertTrue(timer.nextCheck(NOW + 55_000) <= 250);
        assertFalse(timer.due(NOW + 59_999));
        assertTrue(timer.due(NOW + 60_000));
        assertEquals(0, timer.volume(NOW + 70_000), 0);
    }

    @Test public void withoutATimerNothingHappens() {
        assertFalse(timer.active());
        assertFalse(timer.due(NOW));
        assertFalse(timer.endsWithSong());
        assertEquals(1, timer.volume(NOW), 0);
        assertEquals(-1, timer.nextCheck(NOW));
    }

    @Test public void stoppingAfterTheSongHappensOnce() {
        timer.set(SleepTimer.AFTER_SONG, NOW);
        assertTrue(timer.active());
        assertFalse(timer.due(NOW + 3_600_000));
        assertEquals(1, timer.volume(NOW), 0);
        assertTrue(timer.endsWithSong());
        assertFalse(timer.endsWithSong());
        assertFalse(timer.active());
    }

    @Test public void aNewChoiceReplacesTheOldOne() {
        timer.set(SleepTimer.AFTER_SONG, NOW);
        timer.set(60_000, NOW);
        assertFalse(timer.endsWithSong());
        assertTrue(timer.due(NOW + 60_000));
        timer.set(0, NOW);
        assertFalse(timer.active());
    }

    @Test public void theTimerSurvivesARestartOfThePlayer() {
        timer.set(60_000, NOW);
        SleepTimer again = new SleepTimer();
        again.read(timer.toString());
        assertFalse(again.due(NOW + 59_999));
        assertTrue(again.due(NOW + 60_000));
        timer.set(SleepTimer.AFTER_SONG, NOW);
        again.read(timer.toString());
        assertTrue(again.endsWithSong());
        again.read("");
        assertFalse(again.active());
        again.read("damaged");
        assertFalse(again.active());
    }
}

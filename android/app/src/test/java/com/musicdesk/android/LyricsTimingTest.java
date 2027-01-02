package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LyricsTimingTest {
    private static final String WORDS = "[00:01.00]sample line";

    @Test public void aShiftBelongsToOneFileWithTheseLyrics() {
        String key = LyricsTiming.key("content://tree/1", "primary:Music/a.mp3", WORDS);
        assertEquals("the same file from the phone's list", key, LyricsTiming.key("content://media/7", "primary:Music/a.mp3", WORDS));
        assertNotEquals("another recording", key, LyricsTiming.key("content://tree/2", "primary:Music/a (live).mp3", WORDS));
        assertNotEquals("corrected in the file", key, LyricsTiming.key("content://tree/1", "primary:Music/a.mp3", "[00:01.50]sample line"));
        assertNotEquals("unknown paths are not one file", LyricsTiming.key("content://tree/1", "", WORDS), LyricsTiming.key("content://tree/2", "", WORDS));
    }

    @Test public void stepsStopAtTheLimit() {
        assertEquals(-500, LyricsTiming.moved(0, -LyricsTiming.STEP_MS));
        assertEquals(30_000, LyricsTiming.moved(29_800, LyricsTiming.STEP_MS));
        assertEquals(-30_000, LyricsTiming.moved(-30_000, -LyricsTiming.STEP_MS));
    }

    @Test public void backToZeroIsForgotten() {
        LyricsTiming timing = new LyricsTiming();
        assertEquals(0, timing.of("a"));
        timing.set("a", 1500);
        LyricsTiming copy = timing.copy();
        copy.set("a", 0);
        assertTrue(copy.all().isEmpty());
        assertEquals("a copy is separate", 1500, timing.of("a"));
    }
}

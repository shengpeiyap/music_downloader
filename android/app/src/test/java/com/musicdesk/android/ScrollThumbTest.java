package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ScrollThumbTest {
    @Test public void onlyALongListGetsAThumb() {
        assertFalse(ScrollThumb.worthwhile(10, 192, 1300));
        assertTrue(ScrollThumb.worthwhile(32, 192, 1300));
        assertFalse(ScrollThumb.worthwhile(32, 192, 0));
    }

    @Test public void theThumbAndTheListReachBothEndsTogether() {
        int rows = 32 * 192 - 1300, room = 1300 - 168;
        assertEquals(0, ScrollThumb.place(0, rows, room), 0);
        assertEquals(room, ScrollThumb.place(rows, rows, room), 0);
        assertEquals(rows / 2f, ScrollThumb.place(room / 2f, room, rows), 0.5);
    }

    @Test public void beyondTheEndsItStaysInside() {
        assertEquals(0, ScrollThumb.place(-50, 1000, 300), 0);
        assertEquals(300, ScrollThumb.place(1200, 1000, 300), 0);
        assertEquals(0, ScrollThumb.place(10, 0, 300), 0);
    }
}

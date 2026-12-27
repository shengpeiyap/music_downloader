package com.musicdesk.android;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class PlaybackQueueTest {
    private static PlaybackQueue queue(int count, int index, String mode) {
        List<PlaybackQueue.Track> tracks = new ArrayList<>();
        for (int i = 0; i < count; i++) tracks.add(new PlaybackQueue.Track("uri" + i, "T" + i, "A", ""));
        return new PlaybackQueue(tracks, index, mode);
    }

    @Test public void sequentialStopsAtBothEnds() {
        PlaybackQueue queue = queue(2, 0, "sequential");
        assertFalse(queue.previous());
        assertTrue(queue.next(true));
        assertFalse(queue.next(true));
        assertEquals("T1", queue.current().title);
    }

    @Test public void repeatAllWrapsAround() {
        PlaybackQueue queue = queue(2, 1, "repeat-all");
        assertTrue(queue.next(true));
        assertEquals("T0", queue.current().title);
        assertTrue(queue.previous());
        assertEquals("T1", queue.current().title);
    }

    @Test public void repeatOneOnlyAppliesWhenTheSongEnds() {
        PlaybackQueue queue = queue(2, 0, "repeat-one");
        assertTrue(queue.next(true));
        assertEquals("T0", queue.current().title);
        assertTrue(queue.next(false));
        assertEquals("T1", queue.current().title);
    }

    @Test public void shufflingKeepsTheCurrentSongAndEverySong() {
        PlaybackQueue queue = queue(20, 3, "repeat-all");
        queue.toggleMode();
        assertEquals("shuffle", queue.mode());
        assertEquals("T3", queue.current().title);
        assertEquals(20, queue.size());
        queue.toggleMode();
        assertEquals("sequential", queue.mode());
    }

    @Test public void resumesAtTheSongAndModeOfTheEarlierPlayer() {
        PlaybackQueue queue = queue(5, 0, "sequential");
        assertTrue(queue.resumeAt("uri3", "repeat-all"));
        assertEquals("T3", queue.current().title);
        assertEquals("repeat-all", queue.mode());
        assertTrue(queue.next(true));
        assertEquals("T4", queue.current().title);
    }

    @Test public void resumingKeepsAnOrderThatIsAlreadyShuffled() {
        PlaybackQueue queue = queue(50, 0, "shuffle");
        assertTrue(queue.resumeAt("uri3", "shuffle"));
        assertTrue(queue.next(true));
        assertEquals("T4", queue.current().title);
    }

    @Test public void resumingAnUnknownSongChangesNothing() {
        PlaybackQueue queue = queue(3, 1, "repeat-one");
        assertFalse(queue.resumeAt("gone", "shuffle"));
        assertEquals("T1", queue.current().title);
        assertEquals("repeat-one", queue.mode());
        assertTrue(queue.resumeAt("uri2", ""));
        assertEquals("repeat-one", queue.mode());
    }

    @Test public void rejectsAMissingSongAndAnUnknownMode() {
        assertThrows(IllegalArgumentException.class, () -> new PlaybackQueue(Collections.emptyList(), 0, "shuffle"));
        assertThrows(IllegalArgumentException.class, () -> queue(2, -1, "shuffle"));
        assertEquals("sequential", queue(1, 0, "?").mode());
    }
}

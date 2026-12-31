package com.musicdesk.android;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class PlaybackQueueTest {
    private static PlaybackQueue queue(int count, int index, String mode) {
        List<PlaybackQueue.Track> tracks = new ArrayList<>();
        for (int i = 0; i < count; i++) tracks.add(new PlaybackQueue.Track("uri" + i, "T" + i, "A", "", i));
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

    private static Set<String> round(PlaybackQueue queue) {
        Set<String> songs = new HashSet<>();
        songs.add(queue.current().title);
        for (int i = 1; i < queue.size(); i++) {
            assertTrue(queue.next(true));
            songs.add(queue.current().title);
        }
        return songs;
    }

    @Test public void shuffleStartsWithTheCurrentSongAndPlaysAllOthersOnce() {
        PlaybackQueue queue = queue(20, 13, "sequential");
        queue.toggleShuffle();
        assertEquals("shuffle", queue.mode());
        assertEquals("T13", queue.current().title);
        assertEquals(20, round(queue).size());
        assertFalse(queue.next(true));
    }

    @Test public void shuffleOffReturnsToTheListAfterTheCurrentSong() {
        PlaybackQueue queue = queue(20, 4, "sequential");
        queue.toggleShuffle();
        queue.toggleShuffle();
        assertEquals("sequential", queue.mode());
        assertEquals("T4", queue.current().title);
        assertTrue(queue.next(true));
        assertEquals("T5", queue.current().title);
        assertTrue(queue.previous());
        assertTrue(queue.previous());
        assertEquals("T3", queue.current().title);
    }

    @Test public void shuffleWithRepeatStartsANewRoundWithoutPlayingASongTwiceInARow() {
        PlaybackQueue queue = queue(5, 0, "shuffle+repeat-all");
        for (int i = 1; i <= 50; i++) {
            assertEquals(5, round(queue).size());
            String last = queue.current().title;
            assertTrue(queue.next(true));
            assertNotEquals(last, queue.current().title);
            assertEquals(i, queue.round());
        }
        PlaybackQueue single = queue(1, 0, "shuffle+repeat-all");
        assertTrue(single.next(true));
        assertEquals("T0", single.current().title);
    }

    @Test public void repeatChangesNeitherShuffleNorTheOrder() {
        PlaybackQueue queue = queue(5, 0, "shuffle");
        List<String> modes = new ArrayList<>();
        for (int i = 0; i < 3; i++) { queue.toggleRepeat(); modes.add(queue.mode()); }
        assertEquals(Arrays.asList("shuffle+repeat-all", "shuffle+repeat-one", "shuffle"), modes);
        assertTrue(queue.next(true));
        assertEquals("T1", queue.current().title);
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
        assertTrue(queue.resumeAt("uri3", "shuffle+repeat-all"));
        assertEquals("shuffle+repeat-all", queue.mode());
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

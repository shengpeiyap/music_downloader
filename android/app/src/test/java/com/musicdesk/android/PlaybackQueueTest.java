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
            assertEquals(i, queue.changes());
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

    private static String order(PlaybackQueue queue) {
        StringBuilder titles = new StringBuilder();
        for (PlaybackQueue.Track track : queue.tracks()) titles.append(track.title);
        return titles.toString();
    }

    @Test public void aMovedSongIsPlayedWhereItWasPut() {
        PlaybackQueue queue = queue(4, 1, "sequential");
        assertTrue(queue.move("uri3", "uri1"));
        assertEquals("T0T1T3T2", order(queue));
        assertEquals("T1", queue.current().title);
        assertTrue(queue.next(true));
        assertEquals("T3", queue.current().title);
        assertTrue(queue.move("uri2", ""));
        assertEquals("T2T0T1T3", order(queue));
    }

    @Test public void movingTheCurrentSongKeepsItPlaying() {
        PlaybackQueue queue = queue(4, 0, "sequential");
        assertTrue(queue.move("uri0", "uri2"));
        assertEquals("T0", queue.current().title);
        assertTrue(queue.next(true));
        assertEquals("T3", queue.current().title);
    }

    @Test public void theOrderByHandBecomesTheListUnlessShuffled() {
        PlaybackQueue queue = queue(5, 2, "sequential");
        queue.move("uri4", "");
        queue.toggleShuffle();
        queue.move(queue.tracks().get(4).uri, queue.current().uri);
        queue.toggleShuffle();
        assertEquals("T4T0T1T2T3", order(queue));
        assertEquals("T2", queue.current().title);
    }

    @Test public void aMoveThatMakesNoSenseChangesNothing() {
        PlaybackQueue queue = queue(3, 1, "sequential");
        assertFalse(queue.move("gone", "uri1"));
        assertFalse(queue.move("uri0", "gone"));
        assertFalse(queue.move("uri0", "uri0"));
        assertEquals("T0T1T2", order(queue));
        assertEquals(0, queue.changes());
    }

    @Test public void onlyAChangeOfOrderOrModeCounts() {
        PlaybackQueue queue = queue(5, 0, "sequential");
        queue.next(true);
        queue.previous();
        queue.resumeAt("uri3", "sequential");
        assertEquals(0, queue.changes());
        queue.toggleRepeat();
        queue.toggleShuffle();
        queue.move("uri0", "");
        assertTrue(queue.changes() >= 2);
        int before = queue.changes();
        queue.resumeAt("uri3", "repeat-one");
        assertTrue(queue.changes() > before);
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

    private static String songs(PlaybackQueue queue) {
        StringBuilder order = new StringBuilder();
        for (PlaybackQueue.Track track : queue.tracks()) order.append(track.title.substring(1));
        return order.toString();
    }

    private static PlaybackQueue.Track song(int number) { return new PlaybackQueue.Track("uri" + number, "T" + number, "A", "", 0); }

    @Test public void playNextAddsNewSongsAndMovesKnownOnes() {
        PlaybackQueue queue = queue(5, 2, "sequential");
        queue.playNext(Arrays.asList(song(7), song(0), song(2), song(7), song(8)));
        assertEquals("12708" + "34", songs(queue));
        assertEquals("T2", queue.current().title);
        assertEquals(1, queue.changes());
        queue.playNext(Collections.singletonList(song(2)));  // only the song that is playing
        assertEquals(1, queue.changes());
    }

    @Test public void playNextWhileShuffledAlsoHoldsInTheListItself() {
        PlaybackQueue queue = queue(6, 3, "sequential");
        queue.toggleShuffle();
        queue.playNext(Arrays.asList(song(9), song(0)));
        assertTrue(songs(queue).startsWith("390"));
        queue.toggleShuffle();
        assertEquals("1239045", songs(queue));
        assertEquals("T3", queue.current().title);
    }

    @Test public void removingSongsKeepsOrReplacesTheCurrentOne() {
        PlaybackQueue queue = queue(6, 3, "sequential");
        assertEquals(PlaybackQueue.Removal.SAME_SONG, queue.remove(Arrays.asList("uri0", "uri5", "unknown")));
        assertEquals("1234", songs(queue));
        assertEquals("T3", queue.current().title);
        assertEquals(PlaybackQueue.Removal.NEXT_SONG, queue.remove(Arrays.asList("uri2", "uri3")));
        assertEquals("T4", queue.current().title);
        assertEquals(PlaybackQueue.Removal.FROM_THE_TOP, queue.remove(Collections.singletonList("uri4")));
        assertEquals("T1", queue.current().title);
        assertEquals(PlaybackQueue.Removal.NOTHING_LEFT, queue.remove(Collections.singletonList("uri1")));
        assertEquals("1", songs(queue));
    }
}

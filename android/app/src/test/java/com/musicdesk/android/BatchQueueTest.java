package com.musicdesk.android;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class BatchQueueTest {
    private static BatchQueue.Song song(int number) {
        return new BatchQueue.Song("youtube", String.format("video-%05d", number), "T" + number, "A", 100);
    }

    private static BatchQueue queue(int count) {
        List<BatchQueue.Song> songs = new ArrayList<>();
        for (int i = 0; i < count; i++) songs.add(song(i));
        return new BatchQueue("List", "Music", songs);
    }

    @Test public void oneBadSongDoesNotStopTheRest() {
        BatchQueue batch = queue(3);
        assertEquals("A - T0", batch.next().label());
        batch.succeeded(0);
        batch.next();
        batch.failed("Video unavailable");
        batch.next();
        batch.succeeded(0);
        assertNull(batch.next());
        assertFalse(batch.startRetry());
        batch.finish(false);
        assertEquals("done", batch.state());
        assertEquals(2, batch.succeededCount());
        assertEquals(3, batch.done());
        assertEquals("T1", batch.failures().get(0).song.title);
    }

    @Test public void throttledSongsGetOneMoreTryAtTheEnd() {
        BatchQueue batch = queue(2);
        batch.next();
        batch.failed("ERROR: HTTP Error 403: Forbidden");
        assertEquals("not finished yet", 0, batch.done());
        batch.next();
        batch.succeeded(0);
        assertNull(batch.next());
        assertTrue(batch.startRetry());
        assertEquals("T0", batch.next().title);
        batch.failed("HTTP Error 429: Too Many Requests");
        assertNull(batch.next());
        assertFalse("only one retry", batch.startRetry());
        assertEquals(1, batch.failures().size());
        assertEquals(2, batch.done());
    }

    @Test public void spotifySongsHaveTheirOwnIdsAndWrongLengthsAreRemembered() {
        String id = "1pAbqGUiV6lQwofu1m31b3";
        BatchQueue.Song song = new BatchQueue.Song("spotify", id, "T", "A", 166);
        assertThrows(IllegalArgumentException.class, () -> new BatchQueue.Song("youtube", id, "T", "A", 0));
        assertThrows(IllegalArgumentException.class, () -> new BatchQueue.Song("spotify", "dQw4w9WgXcQ", "T", "A", 0));
        BatchQueue batch = new BatchQueue("List", "Music", Collections.singletonList(song));
        batch.next();
        batch.succeeded(266);
        assertEquals(1, batch.succeededCount());
        assertEquals(266, batch.doubts().get(0).actual);
        assertSame(song, batch.doubts().get(0).song);
    }

    @Test public void abortKeepsItsReason() {
        BatchQueue batch = queue(2);
        batch.next();
        batch.abort("folder gone");
        batch.finish(false);
        assertEquals("error", batch.state());
        assertEquals("folder gone", batch.error());
        assertFalse(batch.running());
    }

    @Test public void rejectsForeignIdsAndWrongSizes() {
        for (String id : Arrays.asList("", "short", "abc/../defg", "https://x.y")) {
            assertThrows(IllegalArgumentException.class, () -> new BatchQueue.Song("youtube", id, "t", "a", 0));
        }
        assertThrows(IllegalArgumentException.class, () -> new BatchQueue("", "", Collections.emptyList()));
        assertThrows(IllegalArgumentException.class, () -> queue(201));
    }

    @Test public void aListGoesOnWhereTheAppWasEnded() {
        BatchQueue batch = queue(5);
        batch.next(); batch.succeeded(0);
        batch.next(); batch.succeeded(200);
        batch.next(); batch.failed("Video unavailable");
        batch.next(); batch.failed("HTTP Error 403");
        batch.next();
        BatchQueue again = BatchQueue.fromNote(batch.toNote());
        assertTrue(again.running());
        assertTrue(again.resumed());
        assertEquals("List", again.title);
        assertEquals("Music", again.folder);
        assertEquals(5, again.total);
        assertEquals(2, again.succeededCount());
        assertEquals("Video unavailable", again.failures().get(0).error);
        assertEquals(200, again.doubts().get(0).actual);
        assertEquals("A - T4", again.next().label());  // cut off, so it starts over
        again.succeeded(0);
        assertNull(again.next());
        assertTrue(again.startRetry());
        assertEquals("T3", again.next().title);
        again.succeeded(0);
        assertEquals(5, again.done());
    }

    @Test public void aFinishedSongIsNotDownloadedAgain() {
        BatchQueue batch = queue(2);
        batch.next();
        batch.succeeded(0);
        BatchQueue again = BatchQueue.fromNote(batch.toNote());
        assertEquals("T1", again.next().title);
        assertNull(again.next());
    }

    /** The app is ended while the next song downloads, then the list is read again. */
    private static BatchQueue cutOff(BatchQueue batch) {
        batch.next();
        return BatchQueue.fromNote(batch.toNote());
    }

    @Test public void theListRestsWhenTheAppIsEndedAgainAndAgain() {
        BatchQueue batch = cutOff(cutOff(queue(3)));
        assertFalse(batch.needsRest());
        batch = cutOff(batch);
        assertTrue(batch.needsRest());
        batch = BatchQueue.fromNote(batch.toNote());  // the user opens the app: no song was lost
        assertTrue(batch.failures().isEmpty());
        assertEquals("T0", batch.next().title);
        batch.succeeded(0);
        assertFalse(batch.needsRest());
        assertFalse(cutOff(batch).needsRest());  // the next song starts counting anew
    }

    @Test public void aSongThatIsAlwaysCutOffIsSkippedInTheEnd() {
        BatchQueue batch = queue(2);
        for (int i = 0; i < 5; i++) batch = cutOff(batch);
        assertTrue(batch.failures().isEmpty());
        batch = cutOff(batch);
        assertEquals("T0", batch.failures().get(0).song.title);
        assertFalse(batch.needsRest());
        assertEquals("T1", batch.next().title);
    }

    @Test public void theResultSurvivesUntilItIsShown() {
        BatchQueue batch = queue(1);
        batch.next();
        batch.failed("Video unavailable");
        batch.finish(false);
        BatchQueue again = BatchQueue.fromNote(batch.toNote());
        assertEquals("done", again.state());
        assertFalse(again.needsRest());
        assertEquals("Video unavailable", again.failures().get(0).error);
        batch = queue(1);
        batch.abort("folder is gone");
        again = BatchQueue.fromNote(batch.toNote());
        assertEquals("error", again.state());
        assertEquals("folder is gone", again.error());
    }

    @Test public void theSecondTryIsRememberedToo() {
        BatchQueue batch = queue(1);
        batch.next();
        batch.failed("HTTP Error 429");
        assertTrue(batch.startRetry());
        batch.next();
        BatchQueue again = BatchQueue.fromNote(batch.toNote());
        assertTrue(again.retrying());
        again.next();
        again.failed("HTTP Error 429");
        assertFalse(again.startRetry());
        assertEquals(1, again.done());
    }

    @Test(expected = IllegalArgumentException.class) public void aDamagedNoteIsRefused() {
        BatchQueue.fromNote(new java.util.Properties());
    }
}

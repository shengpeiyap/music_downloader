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
}

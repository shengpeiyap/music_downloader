package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;

public class LibraryIndexTest {
    private static final String MUSIC = "content://files/tree/Music/document/", OTHER = "content://files/tree/Music2/document/";
    private final LibraryIndex index = new LibraryIndex();

    private static LibraryIndex.Song song(String uri) { return new LibraryIndex.Song(uri, uri, "", 1, uri, "", ""); }

    private static List<String> uris(List<LibraryIndex.Song> songs) {
        List<String> uris = new ArrayList<>();
        for (LibraryIndex.Song song : songs) uris.add(song.uri);
        return uris;
    }

    @Before public void fill() { index.add(Arrays.asList(song(MUSIC + "a"), song(MUSIC + "b"), song(OTHER + "c"))); }

    @Test public void songsOfARemovedFolderDoNotComeBack() {
        index.keepFolders(Collections.singletonList(MUSIC));
        assertEquals(Arrays.asList(MUSIC + "a", MUSIC + "b"), uris(index.all()));
        index.removeFolder(MUSIC);
        assertEquals(Collections.emptyList(), index.all());
    }

    @Test public void aFolderDoesNotOwnTheSongsOfOneWithALongerName() {
        assertEquals(2, index.inFolder(MUSIC).size());
        index.removeFolder(MUSIC);
        assertEquals(Collections.singletonList(OTHER + "c"), uris(index.all()));
    }

    @Test public void onlySongsKnownToBeShortAreLeftOut() {
        index.add(Arrays.asList(song(MUSIC + "a").lasting(29_999), song(MUSIC + "b").lasting(30_000), song(OTHER + "c").lasting(0), song(OTHER + "d")));
        assertEquals(0, index.tooShort());
        index.hideShorter(30_000);
        assertEquals("unknown lengths stay", Arrays.asList(MUSIC + "b", OTHER + "c", OTHER + "d"), uris(index.visible()));
        assertEquals(1, index.tooShort());
        index.hide(MUSIC + "a");
        assertEquals("hidden by hand anyway", 0, index.tooShort());
        index.unhide(Collections.singletonList(MUSIC + "a"));
        index.hideShorter(0);
        assertEquals("nothing was forgotten", 4, index.visible().size());
        assertEquals("kept with other changes", 29_999, song("x").lasting(29_999).onTrack(2).addedAt(5).length);
    }

    @Test public void hiddenSongsStayHiddenWhenTheFolderIsReadAgain() {
        assertTrue(index.hide(MUSIC + "a"));
        assertFalse(index.hide(MUSIC + "unknown"));
        index.remove(Collections.singletonList(MUSIC + "a"));
        index.add(Collections.singletonList(song(MUSIC + "a")));
        assertEquals(Arrays.asList(MUSIC + "b", OTHER + "c"), uris(index.visible()));
        assertEquals(Collections.emptyList(), index.visible(Collections.singletonList(song(MUSIC + "a"))));
        assertEquals(3, index.all().size());
    }

    private static LibraryIndex.Song file(String uri, long modified, String path) { return new LibraryIndex.Song(uri, uri, "", modified, uri, "", "", path); }

    private long added(String uri) {
        for (LibraryIndex.Song song : index.visible()) if (song.uri.equals(uri)) return song.added;
        return -1;
    }

    @Test public void aSongKeepsTheDateItCameIn() {
        index.add(Collections.singletonList(file("new", 5, "")), song -> 100);
        // Its tags were edited, so the file has changed.
        index.add(Collections.singletonList(file("new", 9, "")), song -> 200);
        assertEquals(100, added("new"));
        assertEquals(9, index.inFolder("new").get("new").modified);
    }

    @Test public void trackNumbersAreReadFromTagsAndKept() {
        assertEquals(3, LibraryIndex.Song.place("3/12", null));
        assertEquals(2011, LibraryIndex.Song.place(" 11 ", "2/2"));
        for (String none : new String[]{null, "", "A1", "0", "20260612"}) assertEquals(0, LibraryIndex.Song.place(none, "1"));
        assertEquals(-1, song("a").track);
        index.add(Collections.singletonList(song("numbered").onTrack(5)), song -> 100);
        assertEquals(5, index.inFolder("numbered").get("numbered").track);
    }

    @Test public void theSameFileUnderAnotherAddressIsNotNew() {
        index.add(Collections.singletonList(file("picked", 5, "phone:Music/a.mp3")), song -> 100);
        index.add(Collections.singletonList(file("listed", 5, "phone:music/A.mp3")), song -> 200);
        index.remove(Collections.singletonList("picked"));
        assertEquals(100, added("listed"));
    }

    @Test public void whatAScanFoundIsShownWithItsDate() {
        List<LibraryIndex.Song> found = Collections.singletonList(file("new", 5, ""));
        index.add(found, song -> 100);
        assertEquals(100, index.visible(found).get(0).added);
    }

    @Test public void fileDatesComeInSecondsOrMilliseconds() {
        long now = 1_800_000_000_000L;
        assertEquals(1_700_000_000_000L, file("a", 1_700_000_000L, "").fileDate(now));
        assertEquals(1_700_000_000_000L, file("a", 1_700_000_000_000L, "").fileDate(now));
        assertEquals("a wrong clock must not keep a song on top for ever", now, file("a", now + 1, "").fileDate(now));
        assertEquals("unknown", 0, file("a", -1, "").fileDate(now));
    }

    @Test public void restoringShowsOnlySongsThatAreStillThere() {
        index.hide(MUSIC + "a");
        index.hide(MUSIC + "b");
        index.remove(Collections.singletonList(MUSIC + "b"));
        assertEquals(Collections.singletonList(MUSIC + "a"), uris(index.unhide(Arrays.asList(MUSIC + "a", MUSIC + "b", "x"))));
        assertEquals(Collections.emptyList(), index.hidden());
    }

    @Test public void aDeletedFileLeavesUnderBothItsAddresses() {
        LibraryIndex index = new LibraryIndex();
        LibraryIndex.Song picked = new LibraryIndex.Song("content://tree/1", "a.mp3", "", 0, "a", "", "", "primary:Music/a.mp3");
        LibraryIndex.Song noPath = new LibraryIndex.Song("content://other/2", "b.mp3", "", 0, "b", "", "", "");
        LibraryIndex.Song alsoNoPath = new LibraryIndex.Song("content://other/3", "c.mp3", "", 0, "c", "", "", "");
        index.add(java.util.Arrays.asList(picked, new LibraryIndex.Song("content://media/1", "a.mp3", "", 0, "a", "", "", "primary:music/A.mp3"), noPath, alsoNoPath));
        index.removeFile(picked);
        org.junit.Assert.assertEquals(2, index.all().size());
        index.removeFile(noPath);
        org.junit.Assert.assertEquals("c", index.all().get(0).title);
    }
}

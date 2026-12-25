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

    @Test public void hiddenSongsStayHiddenWhenTheFolderIsReadAgain() {
        assertTrue(index.hide(MUSIC + "a"));
        assertFalse(index.hide(MUSIC + "unknown"));
        index.remove(Collections.singletonList(MUSIC + "a"));
        index.add(Collections.singletonList(song(MUSIC + "a")));
        assertEquals(Arrays.asList(MUSIC + "b", OTHER + "c"), uris(index.visible()));
        assertEquals(Collections.emptyList(), index.visible(Collections.singletonList(song(MUSIC + "a"))));
        assertEquals(3, index.all().size());
    }

    @Test public void restoringShowsOnlySongsThatAreStillThere() {
        index.hide(MUSIC + "a");
        index.hide(MUSIC + "b");
        index.remove(Collections.singletonList(MUSIC + "b"));
        assertEquals(Collections.singletonList(MUSIC + "a"), uris(index.unhide(Arrays.asList(MUSIC + "a", MUSIC + "b", "x"))));
        assertEquals(Collections.emptyList(), index.hidden());
    }
}

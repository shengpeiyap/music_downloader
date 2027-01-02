package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.Test;

public class PlaylistsTest {
    private static LibraryIndex.Song song(String uri, String path) { return new LibraryIndex.Song(uri, uri, "", 1, "Title " + uri, "", "", path); }

    private static final LibraryIndex.Song A = song("a", "phone:Music/a.mp3"), B = song("b", "phone:Music/b.mp3"), C = song("c", ""), D = song("d", "");

    private final Playlists playlists = new Playlists();
    private final String id = playlists.create("  Night   drive ");

    private String shown(LibraryIndex.Song... library) {
        Map<String, LibraryIndex.Song> byUri = new HashMap<>(), byPath = new HashMap<>();
        for (LibraryIndex.Song song : library) {
            byUri.put(song.uri, song);
            if (!song.path.isEmpty()) byPath.put(PhoneFolders.key(song.path), song);
        }
        return playlists.find(id).songs(byUri, byPath).stream().map(song -> song.uri).collect(Collectors.joining());
    }

    @Test public void songsKeepTheirOrderAndComeInOnce() {
        assertEquals(3, playlists.add(id, Arrays.asList(C, A, B, C)));
        assertEquals(1, playlists.add(id, Arrays.asList(A, D)));
        assertEquals("cabd", shown(A, B, C, D));
    }

    @Test public void aFileUnderAnotherAddressIsTheSameSong() {
        LibraryIndex.Song listed = song("listed", "phone:music/A.mp3");
        playlists.add(id, Arrays.asList(A, B));
        assertEquals("listedb", shown(listed, B));
        assertEquals(0, playlists.add(id, Collections.singletonList(listed)));
        playlists.remove(id, Collections.singletonList(listed));
        assertEquals("b", shown(A, B));
    }

    @Test public void songsWithoutAPathAreNotTakenForEachOther() {
        playlists.add(id, Arrays.asList(C, D));
        playlists.remove(id, Collections.singletonList(C));
        assertEquals("d", shown(C, D));
    }

    @Test public void hiddenSongsKeepTheirPlace() {
        playlists.add(id, Arrays.asList(A, B, C));
        assertEquals("ac", shown(A, C));
        playlists.move(id, C, A);
        assertEquals("ac", shown(A, C));
        assertEquals("acb", shown(A, B, C));
    }

    @Test public void songsCanBeMoved() {
        playlists.add(id, Arrays.asList(A, B, C, D));
        playlists.move(id, D, null);
        assertEquals("dabc", shown(A, B, C, D));
        playlists.move(id, D, B);
        assertEquals("abdc", shown(A, B, C, D));
        playlists.move(id, A, song("gone", ""));
        assertEquals("abdc", shown(A, B, C, D));
    }

    @Test public void aDeletedFileLeavesEveryPlaylist() {
        String other = playlists.create("Other");
        playlists.add(id, Arrays.asList(A, B));
        playlists.add(other, Collections.singletonList(A));
        assertTrue(playlists.contain(A));
        playlists.forget(A);
        assertFalse(playlists.contain(A));
        assertEquals("b", shown(A, B));
    }

    @Test public void namesAreTidyAndOnlyUsedOnce() {
        assertEquals("Night drive", playlists.find(id).name());
        assertTrue(playlists.taken(" night DRIVE", ""));
        assertFalse("its own name", playlists.taken("Night Drive", id));
        playlists.rename(id, "Morning");
        assertFalse(playlists.taken("Night drive", ""));
        assertEquals(Playlists.MAX_NAME, Playlists.clean(String.join("", Collections.nCopies(99, "x"))).length());
        assertEquals("", Playlists.clean(" \n "));
    }

    @Test public void aChangeThatCouldNotBeSavedChangesNothing() {
        playlists.add(id, Collections.singletonList(A));
        Playlists copy = playlists.copy();
        copy.add(id, Collections.singletonList(B));
        copy.rename(id, "Else");
        copy.delete(copy.create("New"));
        assertEquals("a", shown(A, B));
        assertEquals("Night drive", playlists.find(id).name());
        copy.delete(id);
        assertNull(copy.find(id));
        assertEquals(1, playlists.all().size());
    }

    @Test public void listsAreShownByNameAndFoundBySong() {
        playlists.add(id, Arrays.asList(B, A, C));
        playlists.create("Empty");
        Map<String, LibraryIndex.Song> byUri = new HashMap<>();
        byUri.put("a", A);
        byUri.put("b", B);
        List<LibraryView.Group> all = LibraryView.playlists(playlists, byUri, Collections.emptyMap(), "", String::compareTo);
        assertEquals("Empty", all.get(0).name);
        assertEquals(Arrays.asList(B, A), all.get(1).songs);
        assertEquals(1, all.get(1).missing);
        for (String search : new String[]{"night", "title a"}) {
            List<LibraryView.Group> found = LibraryView.playlists(playlists, byUri, Collections.emptyMap(), search, String::compareTo);
            assertEquals(1, found.size());
            assertEquals(id, found.get(0).key);
        }
    }
}

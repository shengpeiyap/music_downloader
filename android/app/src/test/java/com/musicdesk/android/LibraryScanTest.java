package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class LibraryScanTest {
    /** Files and folders by path; a folder ends with "/". */
    private static class FakeFolder implements LibraryScan.Folder {
        final Map<String, Long> files = new LinkedHashMap<>();
        final Set<String> denied = new HashSet<>();
        final Set<String> loading = new HashSet<>();
        final Set<String> listedAsEmpty = new HashSet<>();
        final List<String> readTags = new ArrayList<>();
        boolean accessLost;
        int cancelAfter = Integer.MAX_VALUE;

        FakeFolder with(String... paths) {
            for (String path : paths) files.put(path, 1L);
            return this;
        }

        @Override public String rootId() { return "/"; }
        @Override public String uri(String id) { return "tree/document/" + id; }
        @Override public boolean cancelled() { return readTags.size() >= cancelAfter; }

        @Override public boolean exists(String uri) {
            String id = uri.substring("tree/document/".length());
            return !accessLost && (id.equals("/") || files.containsKey(id));
        }

        @Override public LibraryScan.Listing children(String id) throws IOException {
            if (accessLost) throw new SecurityException("no access");
            if (denied.contains(id)) throw new IOException("denied");
            List<LibraryScan.Entry> entries = new ArrayList<>();
            Set<String> folders = new HashSet<>();
            if (!listedAsEmpty.contains(id)) for (String path : files.keySet()) {
                String full = "/" + path;
                if (!full.startsWith(id)) continue;
                String rest = full.substring(id.length());
                int slash = rest.indexOf('/');
                if (slash < 0) entries.add(new LibraryScan.Entry(path, rest, "", false, files.get(path)));
                else if (folders.add(rest.substring(0, slash))) {
                    entries.add(new LibraryScan.Entry(id + rest.substring(0, slash + 1), rest.substring(0, slash), "", true, 0));
                }
            }
            return new LibraryScan.Listing(entries, !loading.contains(id));
        }

        @Override public LibraryIndex.Song read(LibraryScan.Entry entry, String uri, String folderPath) {
            readTags.add(entry.name);
            return new LibraryIndex.Song(uri, entry.name, folderPath, entry.modified, entry.name, "", "").onTrack(7).lasting(5000);
        }
    }

    private static Map<String, LibraryIndex.Song> known(String... paths) {
        Map<String, LibraryIndex.Song> songs = new LinkedHashMap<>();
        for (String path : paths) {
            String uri = "tree/document/" + path, name = path.substring(path.lastIndexOf('/') + 1);
            songs.put(uri, new LibraryIndex.Song(uri, name, "", 1, name, "", "").onTrack(0).lasting(0));
        }
        return songs;
    }

    private static List<String> names(LibraryScan.Result result) {
        List<String> names = new ArrayList<>();
        for (LibraryIndex.Song song : result.songs) names.add(song.name);
        return names;
    }

    private static final List<String> NONE = Collections.emptyList();

    @Test public void findsAudioInSubfoldersAndSkipsOtherFiles() {
        LibraryScan.Result result = LibraryScan.run(new FakeFolder().with("a.mp3", "cover.jpg", "Band/Live/b.FLAC"), known());
        assertEquals(Arrays.asList("a.mp3", "b.FLAC"), names(result));
        assertEquals("Band/Live", result.songs.get(1).folderPath);
    }

    @Test public void readsTagsOnlyOfNewAndChangedFiles() {
        FakeFolder folder = new FakeFolder().with("a.mp3", "b.mp3", "c.mp3");
        folder.files.put("b.mp3", 2L);
        Map<String, LibraryIndex.Song> before = known("a.mp3", "b.mp3");
        LibraryScan.Result result = LibraryScan.run(folder, before);
        assertEquals(Arrays.asList("b.mp3", "c.mp3"), folder.readTags);
        assertSame(before.get("tree/document/a.mp3"), result.songs.get(0));
    }

    @Test public void songsFromOlderVersionsOnlyGetTheirTrackNumber() {
        LibraryIndex.Song old = new LibraryIndex.Song("tree/document/a.mp3", "a.mp3", "", 1, "Good title", "Artist", "Album");
        LibraryScan.Result result = LibraryScan.run(new FakeFolder().with("a.mp3"), Collections.singletonMap(old.uri, old));
        assertEquals(7, result.songs.get(0).track);
        assertEquals(5000, result.songs.get(0).length);
        assertEquals("Good title", result.songs.get(0).title);
    }

    @Test public void reportsDeletedFilesAlsoWhenNothingIsLeft() {
        assertEquals(Collections.singletonList("tree/document/b.mp3"),
                LibraryScan.run(new FakeFolder().with("a.mp3"), known("a.mp3", "b.mp3")).gone);
        assertEquals(Collections.singletonList("tree/document/a.mp3"), LibraryScan.run(new FakeFolder(), known("a.mp3")).gone);
    }

    @Test public void lostAccessIsNoDeletion() {
        FakeFolder folder = new FakeFolder().with("a.mp3");
        folder.accessLost = true;
        assertEquals(NONE, LibraryScan.run(folder, known("a.mp3")).gone);
    }

    @Test public void accessLostWhileCheckingIsNoDeletion() {
        FakeFolder folder = new FakeFolder() {
            @Override public boolean exists(String uri) { accessLost = true; return super.exists(uri); }
        };
        assertEquals(NONE, LibraryScan.run(folder.with("a.mp3"), known("a.mp3", "b.mp3")).gone);
    }

    @Test public void oneUnreadableSubfolderKeepsAllSongsAndTheOthersAreStillRead() {
        FakeFolder folder = new FakeFolder().with("x/a.mp3", "y/b.mp3");
        folder.denied.add("/x/");
        LibraryScan.Result result = LibraryScan.run(folder, known("x/a.mp3", "y/deleted.mp3"));
        assertEquals(Collections.singletonList("b.mp3"), names(result));
        assertEquals(NONE, result.gone);
    }

    @Test public void aFolderThatIsStillLoadingShowsWhatItHasAndDeletesNothing() {
        FakeFolder folder = new FakeFolder().with("a.mp3");
        folder.loading.add("/");
        LibraryScan.Result result = LibraryScan.run(folder, known("b.mp3"));
        assertEquals(Collections.singletonList("a.mp3"), names(result));
        assertEquals(NONE, result.gone);
    }

    @Test public void filesMissingFromAWronglyEmptyListAreKept() {
        FakeFolder folder = new FakeFolder().with("x/a.mp3");
        folder.listedAsEmpty.add("/x/");
        assertEquals(Collections.singletonList("tree/document/x/deleted.mp3"),
                LibraryScan.run(folder, known("x/a.mp3", "x/deleted.mp3")).gone);
    }

    @Test public void anInterruptedScanKeepsAllSongsAndNoHalfReadOne() {
        FakeFolder folder = new FakeFolder().with("a.mp3", "b.mp3", "c.mp3");
        folder.cancelAfter = 2;
        LibraryScan.Result result = LibraryScan.run(folder, known("deleted.mp3"));
        assertEquals(Collections.singletonList("a.mp3"), names(result));
        assertEquals(NONE, result.gone);
    }

    @Test public void aFolderAboveTheLimitDeletesNothing() {
        FakeFolder folder = new FakeFolder();
        for (int i = 0; i <= LibraryScan.MAX_SONGS; i++) folder.with(i + ".mp3");
        LibraryScan.Result result = LibraryScan.run(folder, known("deleted.mp3"));
        assertEquals(LibraryScan.MAX_SONGS, result.songs.size());
        assertEquals(NONE, result.gone);
    }

    @Test public void onlyAScanThatSawEverythingCountsAsComplete() {
        assertEquals(true, LibraryScan.run(new FakeFolder().with("a.mp3", "b/c.mp3"), known()).complete);
        FakeFolder denied = new FakeFolder().with("a.mp3", "b/c.mp3");
        denied.denied.add("/b/");
        assertEquals(false, LibraryScan.run(denied, known()).complete);
        FakeFolder closed = new FakeFolder().with("a.mp3", "b.mp3");
        closed.cancelAfter = 1;
        assertEquals(false, LibraryScan.run(closed, known()).complete);
    }
}

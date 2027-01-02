package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The playlists the user made. They only point to songs: a song that is hidden or cannot be read for a while
 * keeps its place, and only deleting its file takes it out. Free of Android classes, for JUnit.
 */
final class Playlists {
    static final int MAX_NAME = 60;

    /** The same file has another address when it comes from the phone's list instead of a chosen folder, but the same path. */
    static final class Entry {
        final String uri;
        /** As in PhoneFolders; empty when unknown. */
        final String path;
        Entry(String uri, String path) { this.uri = uri; this.path = path; }

        private boolean is(LibraryIndex.Song song) {
            return uri.equals(song.uri) || !path.isEmpty() && PhoneFolders.key(path).equals(PhoneFolders.key(song.path));
        }
    }

    static final class Playlist {
        final String id;
        private String name;
        private final List<Entry> entries = new ArrayList<>();
        private Playlist(String id, String name) { this.id = id; this.name = name; }
        String name() { return name; }
        List<Entry> entries() { return Collections.unmodifiableList(entries); }

        /** Its songs that are in the library now, in its own order. */
        List<LibraryIndex.Song> songs(Map<String, LibraryIndex.Song> byUri, Map<String, LibraryIndex.Song> byPath) {
            Set<LibraryIndex.Song> found = new LinkedHashSet<>();
            for (Entry entry : entries) {
                LibraryIndex.Song song = byUri.get(entry.uri);
                if (song == null && !entry.path.isEmpty()) song = byPath.get(PhoneFolders.key(entry.path));
                if (song != null) found.add(song);
            }
            return new ArrayList<>(found);
        }
    }

    private final List<Playlist> lists = new ArrayList<>();

    List<Playlist> all() { return Collections.unmodifiableList(lists); }

    /** A change is made to a copy, which only counts once it has been saved. */
    Playlists copy() {
        Playlists copy = new Playlists();
        for (Playlist each : lists) copy.restore(each.id, each.name, each.entries);
        return copy;
    }

    void restore(String id, String name, Collection<Entry> entries) {
        Playlist list = new Playlist(id, name);
        list.entries.addAll(entries);
        lists.add(list);
    }

    Playlist find(String id) {
        for (Playlist each : lists) if (each.id.equals(id)) return each;
        return null;
    }

    static String clean(String name) {
        String one = name.trim().replaceAll("\\s+", " ");
        return one.length() > MAX_NAME ? one.substring(0, MAX_NAME).trim() : one;
    }

    /** Two lists of the same name could not be told apart when adding songs. */
    boolean taken(String name, String exceptId) {
        for (Playlist each : lists) {
            if (!each.id.equals(exceptId) && each.name.toLowerCase(Locale.ROOT).equals(clean(name).toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** Returns the id of the new playlist. */
    String create(String name) {
        String id = UUID.randomUUID().toString();
        lists.add(new Playlist(id, clean(name)));
        return id;
    }

    void rename(String id, String name) {
        Playlist list = find(id);
        if (list != null) list.name = clean(name);
    }

    void delete(String id) { lists.removeIf(each -> each.id.equals(id)); }

    /** At the end, in the given order. Returns how many were not in the playlist yet. */
    int add(String id, Collection<LibraryIndex.Song> songs) {
        Playlist list = find(id);
        if (list == null) return 0;
        Set<String> uris = new HashSet<>(), paths = new HashSet<>();
        for (Entry entry : list.entries) {
            uris.add(entry.uri);
            paths.add(PhoneFolders.key(entry.path));
        }
        int added = 0;
        for (LibraryIndex.Song song : songs) {
            if (uris.contains(song.uri) || !song.path.isEmpty() && paths.contains(PhoneFolders.key(song.path))) continue;
            uris.add(song.uri);
            paths.add(PhoneFolders.key(song.path));
            list.entries.add(new Entry(song.uri, song.path));
            added++;
        }
        return added;
    }

    void remove(String id, Collection<LibraryIndex.Song> songs) {
        Playlist list = find(id);
        if (list != null) for (LibraryIndex.Song song : songs) list.entries.removeIf(entry -> entry.is(song));
    }

    /** @param after the song it comes after, or null for the first place. Songs that are not shown keep theirs. */
    void move(String id, LibraryIndex.Song song, LibraryIndex.Song after) {
        Playlist list = find(id);
        int from = list == null ? -1 : place(list, song);
        if (from < 0) return;
        Entry moving = list.entries.remove(from);
        int to = after == null ? 0 : place(list, after) + 1;
        list.entries.add(after != null && to == 0 ? from : to, moving);
    }

    private static int place(Playlist list, LibraryIndex.Song song) {
        for (int i = 0; i < list.entries.size(); i++) if (list.entries.get(i).is(song)) return i;
        return -1;
    }

    /** Its file was deleted. */
    void forget(LibraryIndex.Song song) { for (Playlist each : lists) each.entries.removeIf(entry -> entry.is(song)); }

    boolean contain(LibraryIndex.Song song) {
        for (Playlist each : lists) if (place(each, song) >= 0) return true;
        return false;
    }
}

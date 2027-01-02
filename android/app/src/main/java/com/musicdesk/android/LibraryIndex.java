package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The songs of the library and the ones the user has hidden. A song belongs to the folder whose
 * prefix its address starts with, so the records need no field for it and older index files stay
 * valid. No Android APIs, so JUnit can test it.
 */
final class LibraryIndex {
    static final class Song {
        final String uri;
        final String name;
        final String folderPath;
        final long modified;
        final String title;
        final String artist;
        final String album;
        /** Where the file is, as in PhoneFolders; empty when unknown. */
        final String path;
        /** When it came into the library, in milliseconds; 0 when nobody knows. */
        final long added;
        /** Its place on the album, as Android counts: disc * 1000 + track. 0 without one, -1 when nobody has looked yet. */
        final int track;

        Song(String uri, String name, String folderPath, long modified, String title, String artist, String album) {
            this(uri, name, folderPath, modified, title, artist, album, PhoneFolders.pathOfDocument(uri));
        }

        Song(String uri, String name, String folderPath, long modified, String title, String artist, String album, String path) {
            this(uri, name, folderPath, modified, title, artist, album, path, 0);
        }

        Song(String uri, String name, String folderPath, long modified, String title, String artist, String album, String path, long added) {
            this(uri, name, folderPath, modified, title, artist, album, path, added, -1);
        }

        private Song(String uri, String name, String folderPath, long modified, String title, String artist, String album, String path, long added, int track) {
            this.uri = uri;
            this.name = name;
            this.folderPath = folderPath;
            this.modified = modified;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.path = path;
            this.added = added;
            this.track = track;
        }

        Song addedAt(long time) { return new Song(uri, name, folderPath, modified, title, artist, album, path, time, track); }

        Song onTrack(int place) { return new Song(uri, name, folderPath, modified, title, artist, album, path, added, place); }

        /** From tags such as "3/12" and "1/2". */
        static int place(String track, String disc) {
            int number = number(track);
            return number == 0 ? 0 : number(disc) * 1000 + number;
        }

        private static int number(String tag) {
            String digits = tag == null ? "" : tag.trim().replaceFirst("\\D.*", "");
            return digits.isEmpty() || digits.length() > 3 ? 0 : Integer.parseInt(digits);
        }

        /** The date of the file, for songs that were there before. The phone's list counts in seconds, folders in milliseconds. */
        long fileDate(long now) {
            long time = modified < 100_000_000_000L ? modified * 1000 : modified;
            return time <= 0 ? 0 : Math.min(time, now);
        }
    }

    private final Map<String, Song> songs = new LinkedHashMap<>();
    private final Map<String, Song> hidden = new LinkedHashMap<>();
    /** Null while the phone's own list is not in use; its folder choices then do not apply. */
    private PhoneFolders folders;

    void useFolders(PhoneFolders chosen) { folders = chosen; }

    void add(Collection<Song> found) {
        for (Song song : found) songs.put(song.uri, song);
    }

    interface Arrival {
        /** When a song that is not in the library yet came into it. */
        long of(Song song);
    }

    /** A song read again keeps its date, and so does a file that is already known under its other address. */
    void add(Collection<Song> found, Arrival arrival) {
        Map<String, Long> dates = new HashMap<>();
        for (Song song : songs.values()) if (!song.path.isEmpty() && song.added > 0) dates.putIfAbsent(PhoneFolders.key(song.path), song.added);
        for (Song song : found) {
            Song before = songs.get(song.uri);
            Long date = before != null && before.added > 0 ? Long.valueOf(before.added)
                    : song.path.isEmpty() ? null : dates.get(PhoneFolders.key(song.path));
            songs.put(song.uri, song.addedAt(date != null ? date : arrival.of(song)));
        }
    }

    void remove(Collection<String> uris) { songs.keySet().removeAll(uris); }

    void removeFile(Song gone) {
        songs.values().removeIf(song -> song.uri.equals(gone.uri)
                || !gone.path.isEmpty() && PhoneFolders.key(song.path).equals(PhoneFolders.key(gone.path)));
    }

    Map<String, Song> inFolder(String prefix) {
        Map<String, Song> found = new LinkedHashMap<>();
        for (Song song : songs.values()) if (song.uri.startsWith(prefix)) found.put(song.uri, song);
        return found;
    }

    void removeFolder(String prefix) { songs.keySet().removeIf(uri -> uri.startsWith(prefix)); }

    /** Songs of folders the user has removed must not come back from an older index file. */
    void keepFolders(Collection<String> prefixes) {
        songs.keySet().removeIf(uri -> {
            for (String prefix : prefixes) if (uri.startsWith(prefix)) return false;
            return true;
        });
    }

    List<Song> all() { return new ArrayList<>(songs.values()); }

    List<Song> visible() { return visible(songs.values()); }

    List<Song> visible(Collection<Song> among) {
        Set<String> addresses = visibleAddresses();
        List<Song> shown = new ArrayList<>();
        for (Song song : among) if (addresses.contains(song.uri)) shown.add(songs.get(song.uri));  // with its date
        return shown;
    }

    /**
     * A file can be known twice: from a folder picked by hand and from the phone's own list. The one
     * known first stays, because favourites and the queue remember its address.
     */
    Set<String> visibleAddresses() {
        Set<String> seen = new HashSet<>(), addresses = new HashSet<>();
        for (Song song : hidden.values()) if (!song.path.isEmpty()) seen.add(PhoneFolders.key(song.path));
        for (Song song : songs.values()) {
            if (hidden.containsKey(song.uri)) continue;
            if (!song.path.isEmpty()) {
                if (folders != null && folders.hides(PhoneFolders.folderOf(song.path))) continue;
                if (!seen.add(PhoneFolders.key(song.path))) continue;
            }
            addresses.add(song.uri);
        }
        return addresses;
    }

    /**
     * Stays in force when the file is gone for a while, or its folder is removed and added again.
     * Returns false for a song that is not in the library.
     */
    boolean hide(String uri) {
        Song song = songs.get(uri);
        if (song == null) return false;
        hidden.put(uri, song);
        return true;
    }

    void hideAll(Collection<Song> remembered) {
        for (Song song : remembered) hidden.put(song.uri, song);
    }

    /** Returns the songs that can be shown again now. */
    List<Song> unhide(Collection<String> uris) {
        Set<String> before = visibleAddresses();
        hidden.keySet().removeAll(uris);
        List<Song> back = visible();
        back.removeIf(song -> before.contains(song.uri));
        return back;
    }

    List<Song> hidden() { return new ArrayList<>(hidden.values()); }
}

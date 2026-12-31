package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Collection;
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

        Song(String uri, String name, String folderPath, long modified, String title, String artist, String album) {
            this(uri, name, folderPath, modified, title, artist, album, PhoneFolders.pathOfDocument(uri));
        }

        Song(String uri, String name, String folderPath, long modified, String title, String artist, String album, String path) {
            this.uri = uri;
            this.name = name;
            this.folderPath = folderPath;
            this.modified = modified;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.path = path;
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

    void remove(Collection<String> uris) { songs.keySet().removeAll(uris); }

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
        for (Song song : among) if (addresses.contains(song.uri)) shown.add(song);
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

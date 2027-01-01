package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Which songs of the library a list shows. The page has the same rules in web/player.js. Free of Android classes, for JUnit. */
final class LibraryView {
    enum Category {
        SONGS, ARTISTS, ALBUMS, FOLDERS, FAVORITES, RECENT;
        boolean grouped() { return this == ARTISTS || this == ALBUMS || this == FOLDERS; }
    }

    static final class Group {
        /** Stays the same while songs come and go, unlike the place in the list. */
        final String key;
        /** Empty for songs that have no artist or album. */
        final String name;
        final List<LibraryIndex.Song> songs = new ArrayList<>();
        Group(String key, String name) { this.key = key; this.name = name; }
    }

    private static final long DAY_MS = 86_400_000L;

    private LibraryView() { }

    /** @param sorted the whole library in the order of its titles */
    static List<LibraryIndex.Song> pick(List<LibraryIndex.Song> sorted, Category category, Set<String> favorites, int days, long now, String search) {
        String words = search.trim().toLowerCase(Locale.ROOT);
        List<LibraryIndex.Song> shown = new ArrayList<>();
        for (LibraryIndex.Song song : sorted) {
            if (category == Category.FAVORITES && !favorites.contains(song.uri)) continue;
            if (category == Category.RECENT && (song.added <= 0 || song.added < now - days * DAY_MS)) continue;
            if (words.isEmpty() || matches(song, words)) shown.add(song);
        }
        if (category == Category.RECENT) shown.sort((a, b) -> Long.compare(b.added, a.added));
        return shown;
    }

    /**
     * The songs by artist, album or folder; those without one come last.
     * @param search finds groups by their own name as well as by their songs
     */
    static List<Group> groups(List<LibraryIndex.Song> sorted, Category by, String search, Comparator<String> order) {
        String words = search.trim().toLowerCase(Locale.ROOT);
        Map<String, Group> groups = new LinkedHashMap<>();
        for (LibraryIndex.Song song : sorted) {
            String full = by == Category.ARTISTS ? known(song.artist) : by == Category.ALBUMS ? known(song.album) : folder(song);
            String key = full.trim().toLowerCase(Locale.ROOT);
            groups.computeIfAbsent(key, missing -> new Group(key, by == Category.FOLDERS ? lastPart(full) : full.trim())).songs.add(song);
        }
        List<Group> shown = new ArrayList<>();
        for (Group group : groups.values()) {
            boolean found = words.isEmpty() || contains(group.name, words);
            for (int i = 0; i < group.songs.size() && !found; i++) found = matches(group.songs.get(i), words);
            if (found) shown.add(group);
        }
        shown.sort((a, b) -> a.name.isEmpty() != b.name.isEmpty() ? (a.name.isEmpty() ? 1 : -1) : order.compare(a.name, b.name));
        return shown;
    }

    private static String known(String tag) { return tag.equals("未知歌手") || tag.equals("未知专辑") ? "" : tag; }

    private static String folder(LibraryIndex.Song song) { return song.path.isEmpty() ? song.folderPath : PhoneFolders.folderOf(song.path); }

    private static String lastPart(String folder) {
        String inside = folder.substring(folder.indexOf(':') + 1);
        return inside.substring(inside.lastIndexOf('/') + 1);
    }

    /** What stands below a title. The library stores these words for missing tags, in any language of the app. */
    static String credits(String artist, String album, String noArtist) {
        String by = artist.isEmpty() || artist.equals("未知歌手") ? noArtist : artist;
        return album.isEmpty() || album.equals("未知专辑") ? by : by.isEmpty() ? album : by + " · " + album;
    }

    private static boolean matches(LibraryIndex.Song song, String words) {
        return contains(song.title, words) || contains(song.artist, words) || contains(song.album, words);
    }

    private static boolean contains(String text, String words) { return text.toLowerCase(Locale.ROOT).contains(words); }
}

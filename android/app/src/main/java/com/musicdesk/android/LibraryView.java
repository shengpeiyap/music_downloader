package com.musicdesk.android;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Which songs of the library a list shows. The page has the same rules in web/player.js. Free of Android classes, for JUnit. */
final class LibraryView {
    enum Category { SONGS, FAVORITES, RECENT }

    private static final long DAY_MS = 86_400_000L;

    private LibraryView() { }

    /** @param sorted the whole library in the order of its titles */
    static List<LibraryIndex.Song> pick(List<LibraryIndex.Song> sorted, Category category, Set<String> favorites, int days, long now, String search) {
        String words = search.trim().toLowerCase(Locale.ROOT);
        List<LibraryIndex.Song> shown = new ArrayList<>();
        for (LibraryIndex.Song song : sorted) {
            if (category == Category.FAVORITES && !favorites.contains(song.uri)) continue;
            if (category == Category.RECENT && (song.added <= 0 || song.added < now - days * DAY_MS)) continue;
            if (words.isEmpty() || contains(song.title, words) || contains(song.artist, words) || contains(song.album, words)) shown.add(song);
        }
        if (category == Category.RECENT) shown.sort((a, b) -> Long.compare(b.added, a.added));
        return shown;
    }

    /** What stands below a title. The library stores these words for missing tags, in any language of the app. */
    static String credits(String artist, String album, String noArtist) {
        String by = artist.isEmpty() || artist.equals("未知歌手") ? noArtist : artist;
        return album.isEmpty() || album.equals("未知专辑") ? by : by.isEmpty() ? album : by + " · " + album;
    }

    private static boolean contains(String text, String words) { return text.toLowerCase(Locale.ROOT).contains(words); }
}

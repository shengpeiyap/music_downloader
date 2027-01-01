package com.musicdesk.android;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.Test;

public class LibraryViewTest {
    private static final long NOW = 1_800_000_000_000L, DAY = 86_400_000L;
    private static final Set<String> FAVORITES = new HashSet<>(Collections.singletonList("b"));
    private static final List<LibraryIndex.Song> SONGS = Arrays.asList(
            song("a", "Arrival", "Someone", 40), song("b", "Cozy", "Kirara Magic", 20), song("c", "夜航 2", "北窗", 1), song("d", "Zero", "x", -1));

    private static LibraryIndex.Song song(String uri, String title, String artist, int daysAgo) {
        return new LibraryIndex.Song(uri, title + ".mp3", "", 0, title, artist, "Album " + uri, "", daysAgo < 0 ? 0 : NOW - daysAgo * DAY);
    }

    private static String pick(LibraryView.Category category, int days, String search) {
        return LibraryView.pick(SONGS, category, FAVORITES, days, NOW, search).stream().map(song -> song.uri).collect(Collectors.joining());
    }

    @Test public void searchesTitleArtistAndAlbum() {
        assertEquals("abcd", pick(LibraryView.Category.SONGS, 30, " "));
        assertEquals("b", pick(LibraryView.Category.SONGS, 30, "KIRARA "));
        assertEquals("c", pick(LibraryView.Category.SONGS, 30, "夜航"));
        assertEquals("d", pick(LibraryView.Category.SONGS, 30, "album d"));
    }

    @Test public void favoritesCanBeSearchedToo() {
        assertEquals("b", pick(LibraryView.Category.FAVORITES, 30, ""));
        assertEquals("", pick(LibraryView.Category.FAVORITES, 30, "zero"));
    }

    @Test public void missingTagsAreNotShownAsIfTheyWereNames() {
        assertEquals("Someone · Arrival", LibraryView.credits("Someone", "Arrival", "Unknown artist"));
        assertEquals("Someone", LibraryView.credits("Someone", "未知专辑", "Unknown artist"));
        assertEquals("Unknown artist", LibraryView.credits("未知歌手", "", "Unknown artist"));
        assertEquals("Arrival", LibraryView.credits("", "Arrival", ""));
    }

    @Test public void recentSongsAreNewestFirstAndNeedADate() {
        assertEquals("cb", pick(LibraryView.Category.RECENT, 30, ""));
        assertEquals("c", pick(LibraryView.Category.RECENT, 7, ""));
        assertEquals("cba", pick(LibraryView.Category.RECENT, 90, ""));
    }
}

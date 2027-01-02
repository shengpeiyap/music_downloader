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

    private static String arranged(LibraryView.Order by, boolean reversed, List<LibraryIndex.Song> songs) {
        return LibraryView.arrange(songs, by, reversed, String.CASE_INSENSITIVE_ORDER).stream().map(song -> song.uri.substring(song.uri.length() - 1))
                .collect(Collectors.joining());
    }

    @Test public void songsCanBeSortedByTitleArtistAndDate() {
        assertEquals("abcd", arranged(LibraryView.Order.TITLE, false, SONGS));
        assertEquals("dcba", arranged(LibraryView.Order.TITLE, true, SONGS));
        assertEquals("cbad", arranged(LibraryView.Order.ADDED, false, SONGS));
        assertEquals("abcd", arranged(LibraryView.Order.ADDED, true, SONGS));  // the one without a date stays last
    }

    @Test public void oneArtistStaysInTheOrderOfTitles() {
        assertEquals("acdb", arranged(LibraryView.Order.ARTIST, false, TAGGED));
        assertEquals("dacb", arranged(LibraryView.Order.ARTIST, true, TAGGED));
    }

    @Test public void theChosenOrderIsReadBack() {
        for (LibraryView.Order each : LibraryView.Order.values()) for (boolean reversed : new boolean[]{false, true}) {
            assertEquals(each, LibraryView.Order.of(each.saved(reversed)));
            assertEquals(reversed, LibraryView.Order.reversed(each.saved(reversed)));
        }
        assertEquals(LibraryView.Order.TITLE, LibraryView.Order.of(""));
    }

    @Test public void albumsPlayInTheOrderOfTheirTracks() {
        List<LibraryIndex.Song> album = Arrays.asList(SONGS.get(0).onTrack(2001), SONGS.get(1).onTrack(0), SONGS.get(2).onTrack(1002), SONGS.get(3).onTrack(1));
        assertEquals("dcab", LibraryView.byTrack(album).stream().map(song -> song.uri).collect(Collectors.joining()));
    }

    private static LibraryIndex.Song tagged(String title, String artist, String album, String path) {
        return new LibraryIndex.Song("content://x/" + title, title + ".mp3", "", 0, title, artist, album, path, 0);
    }

    private static final List<LibraryIndex.Song> TAGGED = Arrays.asList(tagged("a", "ABBA", "Arrival", "primary:Music/Pop/a.mp3"),
            tagged("b", "未知歌手", "未知专辑", "primary:b.mp3"), tagged("c", "abba ", "Waterloo", "primary:music/pop/c.mp3"),
            tagged("d", "Zedd", "arrival", "primary:Download/Pop/d.mp3"));

    private static String groups(LibraryView.Category by, String search) {
        return LibraryView.groups(TAGGED, by, search, String.CASE_INSENSITIVE_ORDER).stream()
                .map(group -> group.name + ":" + group.songs.stream().map(song -> song.title).collect(Collectors.joining())).collect(Collectors.joining(" "));
    }

    @Test public void groupsIgnoreCapitalsAndPutSongsWithoutATagLast() {
        assertEquals("ABBA:ac Zedd:d :b", groups(LibraryView.Category.ARTISTS, ""));
        assertEquals("Arrival:ad Waterloo:c :b", groups(LibraryView.Category.ALBUMS, ""));
    }

    private static String swept(String before, int from, int to, boolean on) {
        java.util.Set<String> chosen = new java.util.LinkedHashSet<>();
        for (char each : before.toCharArray()) chosen.add("content://x/" + each);
        return LibraryView.sweep(chosen, TAGGED, from, to, on).stream().map(uri -> uri.substring(uri.length() - 1)).collect(Collectors.joining());
    }

    @Test public void aFingerThatSlidesOnChoosesEverySongItPasses() {
        assertEquals("bcd", swept("", 1, 3, true));
        assertEquals("cba", swept("", 2, 0, true));  // in the order of the finger
        assertEquals("b", swept("", 1, 1, true));
        assertEquals("dbc", swept("d", 1, 2, true));
    }

    @Test public void startingOnAChosenSongTakesSongsOutAgain() {
        assertEquals("ad", swept("abcd", 1, 2, false));
        // The finger went back: the songs it has left are as they were before.
        assertEquals("acd", swept("abcd", 1, 1, false));
    }

    @Test public void foldersWithTheSameNameStayApart() {
        assertEquals("Pop:ac Pop:d :b", groups(LibraryView.Category.FOLDERS, ""));
    }

    @Test public void groupsAreFoundByTheirNameOrTheirSongs() {
        assertEquals("ABBA:ac Zedd:d", groups(LibraryView.Category.ARTISTS, "arrival"));
        assertEquals("Pop:ac Pop:d", groups(LibraryView.Category.FOLDERS, "POP"));
        assertEquals("", groups(LibraryView.Category.ALBUMS, "nothing"));
    }
}

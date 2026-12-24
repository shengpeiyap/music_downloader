package com.musicdesk.android;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class SavedSongsTest {
    private static final Map<String, String> NOTHING = Collections.emptyMap();

    private static BatchQueue.Song song(String id, String title, String artist) {
        return new BatchQueue.Song("youtube", id, title, artist, 100);
    }

    private static final List<BatchQueue.Song> LIST = Arrays.asList(
            song("aaaaaaaaaaa", "アイドル", "YOASOBI"), song("bbbbbbbbbbb", "What? / Why", "AC/DC"), song("ccccccccccc", "New", "Band"));

    @Test public void findsFilesByNameAlsoWhenCharactersWereReplacedOrItIsACopy() {
        assertEquals(Arrays.asList(0, 1), SavedSongs.find(LIST, NOTHING,
                Arrays.asList("YOASOBI - アイドル (1).mp3", "AC_DC - What_ _ Why.mp3", "Band - Newer.mp3")));
    }

    @Test public void findsRenamedTagsThroughTheRememberedFileButNotDeletedOnes() {
        Map<String, String> remembered = Collections.singletonMap("youtube:ccccccccccc", "Band - New (Official).mp3");
        assertEquals(Collections.singletonList(2), SavedSongs.find(LIST, remembered, Collections.singletonList("Band - New (Official).mp3")));
        assertEquals(Collections.emptyList(), SavedSongs.find(LIST, remembered, Collections.emptyList()));
    }

    @Test public void songsWithoutLettersNeverMatchByName() {
        List<BatchQueue.Song> odd = Collections.singletonList(song("ddddddddddd", "???", ""));
        assertEquals(Collections.emptyList(), SavedSongs.find(odd, NOTHING, Arrays.asList("___.mp3", "!!!.mp3")));
    }

    @Test public void aNumberInTheTitleIsNoCopy() {
        List<BatchQueue.Song> numbered = Collections.singletonList(song("eeeeeeeeeee", "Intro (2)", "Band"));
        assertEquals(Collections.singletonList(0), SavedSongs.find(numbered, NOTHING, Collections.singletonList("Band - Intro (2).mp3")));
        assertEquals(Collections.emptyList(), SavedSongs.find(numbered, NOTHING, Collections.singletonList("Band - Intro.mp3")));
    }
}

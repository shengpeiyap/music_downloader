package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Finds the songs of a playlist that are in the folder already. No Android APIs, so JUnit can test it. */
final class SavedSongs {
    private SavedSongs() { }

    static String key(BatchQueue.Song song) { return (song.spotify ? "spotify:" : "youtube:") + song.id; }

    /**
     * @param remembered file names of earlier downloads by {@link #key}; the tags of a download may
     *                   differ from the list, so the name alone would miss some
     * @param files names of the files that are in the folder now; what was deleted counts as missing
     */
    static List<Integer> find(List<BatchQueue.Song> songs, Map<String, ?> remembered, Collection<String> files) {
        Set<String> present = new HashSet<>(files);
        Set<String> titles = new HashSet<>();
        for (String file : files) {
            String name = file.replaceFirst("\\.[^.]+$", "");
            titles.add(simple(name));
            titles.add(simple(name.replaceFirst("\\s*\\(\\d+\\)$", "")));  // a copy: "Song (1).mp3"
        }
        titles.remove("");
        List<Integer> found = new ArrayList<>();
        for (int i = 0; i < songs.size(); i++) {
            Object file = remembered.get(key(songs.get(i)));
            if (file != null && present.contains(file.toString()) || titles.contains(simple(songs.get(i).label()))) found.add(i);
        }
        return found;
    }

    /** File names cannot hold every character of a title, so compare only letters and digits. */
    private static String simple(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }
}

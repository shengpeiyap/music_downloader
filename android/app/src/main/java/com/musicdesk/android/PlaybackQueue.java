package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Songs in playing order, following the same rules as the page. Free of Android classes, for JUnit. */
final class PlaybackQueue {
    private static final List<String> MODES = Arrays.asList("sequential", "repeat-one", "repeat-all", "shuffle");

    static final class Track {
        final String uri;
        final String title;
        final String artist;
        final String album;

        Track(String uri, String title, String artist, String album) {
            this.uri = uri;
            this.title = title;
            this.artist = artist;
            this.album = album;
        }
    }

    private final List<Track> tracks;
    private int index;
    private String mode;

    PlaybackQueue(List<Track> tracks, int index, String mode) {
        if (index < 0 || index >= tracks.size()) throw new IllegalArgumentException("current song is not in the queue");
        this.tracks = new ArrayList<>(tracks);
        this.index = index;
        this.mode = MODES.contains(mode) ? mode : "sequential";
    }

    Track current() { return tracks.get(index); }
    int size() { return tracks.size(); }
    String mode() { return mode; }

    /** @param ended the song played to its end, as opposed to the user skipping it */
    boolean next(boolean ended) {
        if (ended && mode.equals("repeat-one")) return true;
        if (index + 1 < tracks.size()) index++;
        else if (mode.equals("repeat-all")) index = 0;
        else return false;
        return true;
    }

    boolean previous() {
        if (index > 0) index--;
        else if (mode.equals("repeat-all")) index = tracks.size() - 1;
        else return false;
        return true;
    }

    void toggleMode() { changeMode(MODES.get((MODES.indexOf(mode) + 1) % MODES.size())); }

    private void changeMode(String changed) {
        mode = changed;
        if (mode.equals("shuffle")) Collections.shuffle(tracks.subList(index + 1, tracks.size()));
    }

    /** Go to the song and mode of an earlier player. Returns false when the song is not in the queue. */
    boolean resumeAt(String uri, String lastMode) {
        for (int i = 0; i < tracks.size(); i++) {
            if (!tracks.get(i).uri.equals(uri)) continue;
            index = i;
            if (MODES.contains(lastMode) && !lastMode.equals(mode)) changeMode(lastMode);
            return true;
        }
        return false;
    }
}

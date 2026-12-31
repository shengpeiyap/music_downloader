package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Songs in playing order, following the same rules as the page. Free of Android classes, for JUnit. */
final class PlaybackQueue {
    private static final String NO_REPEAT = "", REPEAT_ALL = "repeat-all", REPEAT_ONE = "repeat-one";
    private static final List<String> REPEATS = Arrays.asList(NO_REPEAT, REPEAT_ALL, REPEAT_ONE);

    static final class Track {
        final String uri;
        final String title;
        final String artist;
        final String album;
        /** Where the song is in the list itself, whatever order it is played in. */
        final int place;

        Track(String uri, String title, String artist, String album, int place) {
            this.uri = uri;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.place = place;
        }
    }

    private final List<Track> tracks;
    private int index;
    private boolean shuffle;
    private String repeat = NO_REPEAT;
    private int round;

    /** @param tracks in playing order, so already shuffled when the mode says so */
    PlaybackQueue(List<Track> tracks, int index, String mode) {
        if (index < 0 || index >= tracks.size()) throw new IllegalArgumentException("current song is not in the queue");
        this.tracks = new ArrayList<>(tracks);
        this.index = index;
        readMode(mode);
    }

    Track current() { return tracks.get(index); }
    int size() { return tracks.size(); }
    boolean shuffle() { return shuffle; }
    String repeat() { return repeat; }
    /** How often this queue was shuffled again after its last song. The page then needs a new order too. */
    int round() { return round; }

    /** "sequential", "repeat-all", "repeat-one", "shuffle", "shuffle+repeat-all" or "shuffle+repeat-one". */
    String mode() {
        if (repeat.isEmpty()) return shuffle ? "shuffle" : "sequential";
        return shuffle ? "shuffle+" + repeat : repeat;
    }

    private void readMode(String mode) {
        shuffle = mode.startsWith("shuffle");
        repeat = mode.endsWith(REPEAT_ALL) ? REPEAT_ALL : mode.endsWith(REPEAT_ONE) ? REPEAT_ONE : NO_REPEAT;
    }

    /** @param ended the song played to its end, as opposed to the user skipping it */
    boolean next(boolean ended) {
        if (ended && repeat.equals(REPEAT_ONE)) return true;
        if (index + 1 < tracks.size()) index++;
        else if (repeat.equals(REPEAT_ALL)) startAgain();
        else return false;
        return true;
    }

    boolean previous() {
        if (index > 0) index--;
        else if (repeat.equals(REPEAT_ALL)) index = tracks.size() - 1;
        else return false;
        return true;
    }

    private void startAgain() {
        if (shuffle && tracks.size() > 1) {
            Track last = current();
            Collections.shuffle(tracks);
            if (tracks.get(0) == last) Collections.swap(tracks, 0, 1 + (int) (Math.random() * (tracks.size() - 1)));
            round++;
        }
        index = 0;
    }

    void toggleRepeat() { repeat = REPEATS.get((REPEATS.indexOf(repeat) + 1) % REPEATS.size()); }

    /** On: the current song first and then all others. Off: back to the list, going on after the current song. */
    void toggleShuffle() {
        shuffle = !shuffle;
        Track playing = current();
        if (shuffle) {
            Collections.shuffle(tracks);
            Collections.swap(tracks, 0, tracks.indexOf(playing));
        } else {
            tracks.sort((a, b) -> Integer.compare(a.place, b.place));
        }
        index = tracks.indexOf(playing);
    }

    /** Go to the song and mode of an earlier player. Returns false when the song is not in the queue. */
    boolean resumeAt(String uri, String lastMode) {
        for (int i = 0; i < tracks.size(); i++) {
            if (!tracks.get(i).uri.equals(uri)) continue;
            index = i;
            if (lastMode.isEmpty()) return true;
            if (lastMode.startsWith("shuffle") != shuffle) toggleShuffle();
            readMode(lastMode);
            return true;
        }
        return false;
    }
}

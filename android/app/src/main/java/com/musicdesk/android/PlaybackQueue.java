package com.musicdesk.android;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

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
        private int place;

        Track(String uri, String title, String artist, String album, int place) {
            this.uri = uri;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.place = place;
        }

        int place() { return place; }
    }

    private final List<Track> tracks;
    private int index;
    private boolean shuffle;
    private String repeat = NO_REPEAT;
    private int changes;

    /** @param tracks in playing order, so already shuffled when the mode says so */
    PlaybackQueue(List<Track> tracks, int index, String mode) {
        if (index < 0 || index >= tracks.size()) throw new IllegalArgumentException("current song is not in the queue");
        this.tracks = new ArrayList<>(tracks);
        this.index = index;
        readMode(mode);
    }

    Track current() { return tracks.get(index); }
    int index() { return index; }
    int size() { return tracks.size(); }
    List<Track> tracks() { return Collections.unmodifiableList(tracks); }
    boolean shuffle() { return shuffle; }
    String repeat() { return repeat; }
    /** Counts every change of order or mode; going to another song is none. */
    int changes() { return changes; }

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
            changes++;
        }
        index = 0;
    }

    void toggleRepeat() {
        repeat = REPEATS.get((REPEATS.indexOf(repeat) + 1) % REPEATS.size());
        changes++;
    }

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
        changes++;
    }

    /**
     * Puts a song right after another one, or first when {@code after} is empty. The current song goes on.
     * Shuffled, only this round changes; switching shuffle off still goes back to the list as it was.
     */
    boolean move(String uri, String after) {
        Track song = find(uri), before = find(after);
        if (song == null || song == before || before == null && !after.isEmpty()) return false;
        Track playing = current();
        tracks.remove(song);
        tracks.add(before == null ? 0 : tracks.indexOf(before) + 1, song);
        index = tracks.indexOf(playing);
        if (!shuffle) for (int i = 0; i < tracks.size(); i++) tracks.get(i).place = i;
        changes++;
        return true;
    }

    /** Puts songs right after the current one, also in the list itself. Songs that are in the queue already move there. */
    void playNext(List<Track> songs) {
        Track playing = current();
        Set<String> seen = new LinkedHashSet<>(Collections.singleton(playing.uri));
        List<Track> coming = new ArrayList<>();
        for (Track song : songs) {
            if (!seen.add(song.uri)) continue;
            Track known = find(song.uri);
            coming.add(known != null ? known : song);
        }
        if (coming.isEmpty()) return;
        tracks.removeAll(coming);
        List<Track> list = new ArrayList<>(tracks);
        list.sort((a, b) -> Integer.compare(a.place, b.place));
        list.addAll(list.indexOf(playing) + 1, coming);
        for (int i = 0; i < list.size(); i++) list.get(i).place = i;
        index = tracks.indexOf(playing);
        tracks.addAll(index + 1, coming);
        changes++;
    }

    enum Removal { NOTHING_LEFT, SAME_SONG, NEXT_SONG, FROM_THE_TOP }

    /** When the current song goes too, the next one that stays becomes current. An emptied queue is left as it was. */
    Removal remove(Collection<String> uris) {
        int before = 0, after = 0;
        for (int i = 0; i < tracks.size(); i++) {
            if (uris.contains(tracks.get(i).uri)) continue;
            if (i < index) before++;
            else after++;
        }
        if (before + after == 0) return Removal.NOTHING_LEFT;
        if (before + after == tracks.size()) return Removal.SAME_SONG;
        boolean stays = !uris.contains(current().uri);
        tracks.removeIf(track -> uris.contains(track.uri));
        index = after > 0 ? before : 0;
        changes++;
        return stays ? Removal.SAME_SONG : after > 0 ? Removal.NEXT_SONG : Removal.FROM_THE_TOP;
    }

    private Track find(String uri) {
        for (Track track : tracks) if (track.uri.equals(uri)) return track;
        return null;
    }

    /** Go to the song and mode of an earlier player. Returns false when the song is not in the queue. */
    boolean resumeAt(String uri, String lastMode) {
        Track song = find(uri);
        if (song == null) return false;
        index = tracks.indexOf(song);
        if (lastMode.isEmpty() || lastMode.equals(mode())) return true;
        if (lastMode.startsWith("shuffle") != shuffle) toggleShuffle();
        readMode(lastMode);
        changes++;
        return true;
    }
}

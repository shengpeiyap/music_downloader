package com.musicdesk.android;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Progress of one playlist download. Songs run one at a time; those YouTube throttled (HTTP 403/429)
 * wait for a single second try at the end. No Android APIs, so JUnit can test it.
 */
final class BatchQueue {
    static final int MAX_SONGS = 200;
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern SPOTIFY_ID = Pattern.compile("[A-Za-z0-9]{22}");
    private static final Pattern THROTTLED = Pattern.compile("HTTP Error (403|429)", Pattern.CASE_INSENSITIVE);

    static final class Song {
        final String id;
        final String title;
        final String artist;
        final boolean spotify;
        final int duration;

        Song(String source, String id, String title, String artist, int duration) {
            spotify = "spotify".equals(source);
            this.duration = duration;
            // The id becomes part of a web address, so take nothing but a real id.
            if (id == null || !(spotify ? SPOTIFY_ID : VIDEO_ID).matcher(id).matches()) throw new IllegalArgumentException("播放列表里有无效的曲目。");
            this.id = id;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
        }

        /** Only for songs of a YouTube list; a Spotify song has to be found first. */
        String url() { return "https://www.youtube.com/watch?v=" + id; }
        String label() { return artist.isEmpty() ? title : artist + " - " + title; }
    }

    static final class Failure {
        final Song song;
        final String error;
        Failure(Song song, String error) { this.song = song; this.error = error; }
    }

    /** A saved song whose length suggests that it is another version. */
    static final class Doubt {
        final Song song;
        final int actual;
        Doubt(Song song, int actual) { this.song = song; this.actual = actual; }
    }

    final String title;
    final String folder;
    final int total;
    private final ArrayDeque<Song> waiting;
    private final List<Song> retry = new ArrayList<>();
    private final List<Failure> failed = new ArrayList<>();
    private final List<Doubt> doubtful = new ArrayList<>();
    private Song current;
    private int succeeded;
    private boolean retrying;
    private String state = "running";      // running | done | cancelled | error, as on the desktop
    private String error = "";

    BatchQueue(String title, String folder, List<Song> songs) {
        if (songs.isEmpty() || songs.size() > MAX_SONGS) throw new IllegalArgumentException("一次可以下载 1 到 " + MAX_SONGS + " 首。");
        this.title = title == null ? "" : title;
        this.folder = folder == null ? "" : folder;
        this.total = songs.size();
        this.waiting = new ArrayDeque<>(songs);
    }

    /** The next song, or null when this round is over. */
    synchronized Song next() { return current = waiting.poll(); }

    /** @param suspiciousDuration the length when it does not fit the song, else 0 */
    synchronized void succeeded(int suspiciousDuration) {
        succeeded++;
        if (suspiciousDuration > 0) doubtful.add(new Doubt(current, suspiciousDuration));
        current = null;
    }

    synchronized void failed(String message) {
        String text = message == null || message.trim().isEmpty() ? "下载失败" : message.trim();
        if (!retrying && THROTTLED.matcher(text).find()) retry.add(current);
        else failed.add(new Failure(current, text));
        current = null;
    }

    /** Queues the throttled songs once more; false when there is nothing to retry. */
    synchronized boolean startRetry() {
        if (retrying || retry.isEmpty()) return false;
        retrying = true;
        waiting.addAll(retry);
        return true;
    }

    synchronized void finish(boolean cancelled) {
        current = null;
        if ("running".equals(state)) state = cancelled ? "cancelled" : "done";
    }

    /** Stops for a problem every other song would have too, such as a folder that is gone. */
    synchronized void abort(String message) { state = "error"; error = message; current = null; }

    synchronized boolean running() { return "running".equals(state); }
    synchronized String state() { return state; }
    synchronized String error() { return error; }
    synchronized boolean retrying() { return retrying; }
    synchronized int succeededCount() { return succeeded; }
    synchronized int done() { return succeeded + failed.size(); }
    synchronized String currentLabel() { return current == null ? "" : current.label(); }
    synchronized List<Doubt> doubts() { return Collections.unmodifiableList(new ArrayList<>(doubtful)); }
    synchronized List<Failure> failures() { return Collections.unmodifiableList(new ArrayList<>(failed)); }
}

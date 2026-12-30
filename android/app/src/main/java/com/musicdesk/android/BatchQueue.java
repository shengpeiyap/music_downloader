package com.musicdesk.android;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Progress of one playlist download. Songs run one at a time; those YouTube throttled (HTTP 403/429)
 * wait for a single second try at the end. The queue can be written down and read again, because
 * Android may end the app in the middle of a list. No Android APIs, so JUnit can test it.
 */
final class BatchQueue {
    static final int MAX_SONGS = 200;
    /** So often in a row means that the phone has no memory to spare; trying on only makes that worse. */
    private static final int REST_AFTER = 3;
    /** A song that brings the app down each time must not hold up the list for ever. */
    private static final int MAX_CUT_OFFS = 6;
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
    private int cutOffs;                   // how often the app was ended during the current song
    private boolean resumed;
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

    private BatchQueue(Properties note) {
        title = note.getProperty("title", "");
        folder = note.getProperty("folder", "");
        total = Integer.parseInt(note.getProperty("total", ""));
        succeeded = Integer.parseInt(note.getProperty("succeeded", ""));
        retrying = Boolean.parseBoolean(note.getProperty("retrying"));
        cutOffs = Integer.parseInt(note.getProperty("cutOffs", "0"));
        state = note.getProperty("state", "running");
        error = note.getProperty("error", "");
        resumed = true;
        waiting = new ArrayDeque<>();
        for (int i = 0; note.containsKey("waiting." + i + ".id"); i++) waiting.add(readSong(note, "waiting." + i));
        for (int i = 0; note.containsKey("retry." + i + ".id"); i++) retry.add(readSong(note, "retry." + i));
        for (int i = 0; note.containsKey("failed." + i + ".id"); i++) {
            failed.add(new Failure(readSong(note, "failed." + i), note.getProperty("failed." + i + ".error", "")));
        }
        for (int i = 0; note.containsKey("doubtful." + i + ".id"); i++) {
            doubtful.add(new Doubt(readSong(note, "doubtful." + i), Integer.parseInt(note.getProperty("doubtful." + i + ".actual", ""))));
        }
        if (!note.containsKey("current.id")) return;
        Song cutOff = readSong(note, "current");
        if (++cutOffs < MAX_CUT_OFFS) waiting.addFirst(cutOff);
        else {
            failed.add(new Failure(cutOff, "下载这首歌时 App 多次被系统结束，已跳过。"));
            cutOffs = 0;
        }
    }

    /** The queue as {@link #toNote} wrote it, with the song that was cut off first in line. */
    static BatchQueue fromNote(Properties note) { return new BatchQueue(note); }

    synchronized Properties toNote() {
        Properties note = new Properties();
        note.setProperty("title", title);
        note.setProperty("folder", folder);
        note.setProperty("total", String.valueOf(total));
        note.setProperty("succeeded", String.valueOf(succeeded));
        note.setProperty("retrying", String.valueOf(retrying));
        note.setProperty("state", state);
        note.setProperty("error", error);
        note.setProperty("cutOffs", String.valueOf(cutOffs));
        if (current != null) writeSong(note, "current", current);
        int i = 0;
        for (Song song : waiting) writeSong(note, "waiting." + i++, song);
        i = 0;
        for (Song song : retry) writeSong(note, "retry." + i++, song);
        i = 0;
        for (Failure failure : failed) {
            writeSong(note, "failed." + i, failure.song);
            note.setProperty("failed." + i++ + ".error", failure.error);
        }
        i = 0;
        for (Doubt doubt : doubtful) {
            writeSong(note, "doubtful." + i, doubt.song);
            note.setProperty("doubtful." + i++ + ".actual", String.valueOf(doubt.actual));
        }
        return note;
    }

    private static void writeSong(Properties note, String key, Song song) {
        note.setProperty(key + ".source", song.spotify ? "spotify" : "youtube");
        note.setProperty(key + ".id", song.id);
        note.setProperty(key + ".title", song.title);
        note.setProperty(key + ".artist", song.artist);
        note.setProperty(key + ".duration", String.valueOf(song.duration));
    }

    private static Song readSong(Properties note, String key) {
        return new Song(note.getProperty(key + ".source"), note.getProperty(key + ".id"), note.getProperty(key + ".title"),
                note.getProperty(key + ".artist"), Integer.parseInt(note.getProperty(key + ".duration", "0")));
    }

    /** The next song, or null when this round is over. */
    synchronized Song next() { return current = waiting.poll(); }

    /** @param suspiciousDuration the length when it does not fit the song, else 0 */
    synchronized void succeeded(int suspiciousDuration) {
        succeeded++;
        if (suspiciousDuration > 0) doubtful.add(new Doubt(current, suspiciousDuration));
        current = null;
        cutOffs = 0;
    }

    synchronized void failed(String message) {
        String text = message == null || message.trim().isEmpty() ? "下载失败" : message.trim();
        if (!retrying && THROTTLED.matcher(text).find()) retry.add(current);
        else failed.add(new Failure(current, text));
        current = null;
        cutOffs = 0;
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
    synchronized void abort(String message) { state = "error"; error = message == null ? "" : message; current = null; }

    synchronized boolean running() { return "running".equals(state); }
    synchronized String state() { return state; }
    synchronized String error() { return error; }
    synchronized boolean retrying() { return retrying; }
    /** Whether to wait for the user instead of going on in the background. */
    synchronized boolean needsRest() { return running() && cutOffs > 0 && cutOffs % REST_AFTER == 0; }
    /** Whether the app was ended meanwhile and this queue was read from its note. */
    synchronized boolean resumed() { return resumed; }
    synchronized int succeededCount() { return succeeded; }
    synchronized int done() { return succeeded + failed.size(); }
    synchronized String currentLabel() { return current == null ? "" : current.label(); }
    synchronized List<Doubt> doubts() { return Collections.unmodifiableList(new ArrayList<>(doubtful)); }
    synchronized List<Failure> failures() { return Collections.unmodifiableList(new ArrayList<>(failed)); }
}

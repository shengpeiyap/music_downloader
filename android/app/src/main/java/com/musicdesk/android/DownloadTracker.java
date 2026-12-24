package com.musicdesk.android;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

/**
 * State of the one on-device download. It belongs to the process, not to the Activity, so a download
 * outlives the screen. A finished song waits here until the user picks where to save it, and is also
 * noted on disk, because Android may kill the process while it waits. No Android APIs, so JUnit can
 * test it.
 */
final class DownloadTracker {
    enum Phase { IDLE, RUNNING, FINISHED, SAVING }

    static final class Result {
        final File file;
        final String error;
        final String warning;
        final String lyricsStatus;
        /** Length in seconds when it does not fit the wanted song, else 0. */
        int suspiciousDuration;

        Result(File file, String error, String warning, String lyricsStatus) {
            this.file = file;
            this.error = error == null ? "" : error;
            this.warning = warning == null ? "" : warning;
            this.lyricsStatus = lyricsStatus == null ? "" : lyricsStatus;
        }
    }

    private final File readyDir;
    private Phase phase = Phase.IDLE;
    private String title = "";
    private int percent = -1;
    private boolean converting;
    private boolean cancelled;
    private Result result;

    DownloadTracker(File readyDir) {
        this.readyDir = readyDir;
        restore();
    }

    synchronized Phase phase() { return phase; }
    synchronized String title() { return title; }
    synchronized int percent() { return percent; }
    synchronized boolean converting() { return converting; }
    synchronized boolean cancelled() { return cancelled; }
    synchronized boolean hasSong() { return result != null && result.file != null; }

    /** Returns false while another download runs or a finished one still has to be saved. */
    synchronized boolean begin(String newTitle) {
        if (phase == Phase.RUNNING || hasSong()) return false;
        phase = Phase.RUNNING;
        title = newTitle == null ? "" : newTitle;
        percent = -1;
        converting = false;
        cancelled = false;
        result = null;
        return true;
    }

    synchronized boolean report(int newPercent) {
        percent = Math.max(-1, Math.min(100, newPercent));
        return !cancelled;
    }

    /** A playlist download goes on with its next song. */
    synchronized void nextSong(String newTitle) {
        title = newTitle;
        percent = -1;
        converting = false;
    }

    /** A playlist download is over; its songs are saved already, so nothing waits here. */
    synchronized void endBatch() { if (phase == Phase.RUNNING) reset(); }

    synchronized void startConverting() { converting = true; }

    synchronized void cancel() { if (phase == Phase.RUNNING) cancelled = true; }

    synchronized void fail(String message) {
        if (phase != Phase.RUNNING) return;
        phase = Phase.FINISHED;
        result = new Result(null, message, "", "");
    }

    /** Moves the finished song out of the cache, which Android may clear, and remembers it. */
    synchronized void finish(File song, String warning, String lyricsStatus) throws IOException {
        if (phase != Phase.RUNNING) return;
        clearReadyDir();
        if (!readyDir.isDirectory() && !readyDir.mkdirs()) throw new IOException("无法创建下载目录");
        File ready = new File(readyDir, song.getName());
        if (!song.renameTo(ready)) throw new IOException("无法保留下载好的文件");
        result = new Result(ready, "", warning, lyricsStatus);
        phase = Phase.FINISHED;
        Properties note = new Properties();
        note.setProperty("file", ready.getName());
        note.setProperty("title", title);
        note.setProperty("warning", result.warning);
        note.setProperty("lyrics", result.lyricsStatus);
        try (OutputStream output = new FileOutputStream(noteFile())) { note.store(output, null); }
    }

    /** Hands a finished download to the visible screen once; null when there is nothing new. */
    synchronized Result take() {
        if (phase != Phase.FINISHED) return null;
        Result taken = result;
        if (taken.file == null) reset(); else phase = Phase.SAVING;
        return taken;
    }

    /** The song the save dialog was opened for, also after the process was restarted meanwhile. */
    synchronized Result resumeSaving() {
        if (result == null || result.file == null) return null;
        phase = Phase.SAVING;
        return result;
    }

    /** A new screen replaced the one whose save dialog was open, so offer the song again. */
    synchronized void offerAgain() { if (phase == Phase.SAVING) phase = Phase.FINISHED; }

    /** The song was saved, or the user declined to save it. */
    synchronized void done() {
        if (phase == Phase.RUNNING) return;
        clearReadyDir();
        reset();
    }

    private void reset() {
        phase = Phase.IDLE;
        result = null;
    }

    private File noteFile() { return new File(readyDir, "result.properties"); }

    private void clearReadyDir() {
        File[] files = readyDir.listFiles();
        if (files != null) for (File file : files) file.delete();
    }

    private void restore() {
        if (!noteFile().isFile()) return;
        Properties note = new Properties();
        try (InputStream input = new FileInputStream(noteFile())) { note.load(input); }
        catch (IOException | IllegalArgumentException ignored) { return; }
        File song = new File(readyDir, note.getProperty("file", ""));
        if (!song.isFile()) return;
        title = note.getProperty("title", "");
        result = new Result(song, "", note.getProperty("warning"), note.getProperty("lyrics"));
        phase = Phase.FINISHED;
    }
}

package com.musicdesk.android;

/**
 * What a screen knows about the player. Between two reports it works out the position by itself, and
 * right after a tap it shows what the player is about to do. Free of Android classes, for JUnit.
 * Times are in milliseconds of the wall clock, positions in seconds.
 */
final class ShownPlayback {
    /** A report about the previous song may still be on its way after another one was chosen. */
    static final long SETTLE_MS = 1000;

    private String uri = "";
    private String mode = "sequential";
    private String sleep = "";
    private boolean playing;
    private double position;
    private double duration;
    private long since;
    private long settled;

    /** The player reports every five seconds while it plays. Silence for longer may mean that it is gone. */
    private static final long SILENT_MS = 15_000;

    String uri() { return uri; }
    boolean playing() { return playing; }
    double duration() { return duration; }
    String mode() { return mode; }
    boolean shuffle() { return mode.startsWith("shuffle"); }
    boolean repeatsAll() { return mode.endsWith("repeat-all"); }
    boolean repeatsOne() { return mode.endsWith("repeat-one"); }

    /** For the songs that start now; how they repeat stays. The player says the same in its next report. */
    void setShuffle(boolean on) {
        String repeat = repeatsAll() ? "repeat-all" : repeatsOne() ? "repeat-one" : "";
        mode = !on ? (repeat.isEmpty() ? "sequential" : repeat) : repeat.isEmpty() ? "shuffle" : "shuffle+" + repeat;
    }

    double position(long now) {
        double seconds = playing ? position + Math.max(0, now - since) / 1000.0 : position;
        return duration > 0 ? Math.min(seconds, duration) : seconds;
    }

    /** Returns false for a late report about the previous song, which changes nothing. */
    boolean report(String song, double seconds, double length, boolean plays, String newMode, String timer, long time, long now) {
        if (!song.equals(uri) && now < settled) return false;
        uri = song;
        position = seconds;
        duration = length;
        playing = plays;
        mode = newMode;
        sleep = timer;
        since = time;
        settled = 0;
        return true;
    }

    void start(String song, long now) {
        uri = song;
        position = duration = 0;
        playing = true;
        since = now;
        settled = now + SETTLE_MS;
    }

    /** The queue was emptied. A last report about the song may still be on its way. */
    void clear(long now) {
        uri = "";
        position = duration = 0;
        playing = false;
        settled = now + SETTLE_MS;
    }

    void seek(double seconds, long now) { position = Math.max(0, seconds); since = now; }

    void setPlaying(boolean plays, long now) {
        position = position(now);
        since = now;
        playing = plays;
    }

    /** Time to read the saved state again, or the progress of music that has stopped would go on for ever. */
    boolean overdue(long now) { return playing && now - since > SILENT_MS; }

    /** Where "play" goes on: after the last song that is its beginning and not its last moment. */
    double resumeAt(long now) {
        double seconds = position(now);
        return duration > 0 && seconds > duration - 1 ? 0 : seconds;
    }

    /** Minutes the sleep timer has left; 0 without one and -1 when it waits for the end of the song. */
    int sleepMinutes(long now) {
        if (sleep.isEmpty()) return 0;
        if (sleep.equals("song")) return -1;
        try { return (int) Math.max(0, (Long.parseLong(sleep) - now + 59_999) / 60_000); }
        catch (NumberFormatException unknown) { return 0; }
    }

    static String clock(double seconds) {
        long whole = (long) Math.max(0, seconds);
        String rest = (whole % 60 < 10 ? "0" : "") + whole % 60;
        long minutes = whole / 60;
        return minutes < 60 ? minutes + ":" + rest : minutes / 60 + ":" + (minutes % 60 < 10 ? "0" : "") + minutes % 60 + ":" + rest;
    }
}

package com.musicdesk.android;

/**
 * When the music has to stop by itself: at a certain time, or after the current song. Uses the wall
 * clock, so that a noted timer is still right after Android has ended and restarted the player.
 * No Android APIs, so JUnit can test it.
 */
final class SleepTimer {
    static final long AFTER_SONG = -1;
    private static final long FADE_MS = 10_000;
    private static final long FADE_STEP_MS = 250;
    private static final String SONG = "song";

    private long end;
    private boolean afterSong;

    /** @param duration in milliseconds; 0 switches the timer off, {@link #AFTER_SONG} or less waits for the end of the song */
    void set(long duration, long now) {
        afterSong = duration <= AFTER_SONG;
        end = duration > 0 ? now + duration : 0;
    }

    void clear() { set(0, 0); }
    boolean active() { return afterSong || end > 0; }
    boolean due(long now) { return end > 0 && now >= end; }

    /** To be asked when a song has ended: whether the music stops here. True only once. */
    boolean endsWithSong() {
        if (!afterSong) return false;
        clear();
        return true;
    }

    /** The music gets quieter before it stops, so that the silence does not wake anybody. */
    float volume(long now) {
        if (end == 0) return 1;
        return Math.max(0, Math.min(1, (end - now) / (float) FADE_MS));
    }

    /** Milliseconds until this timer has to be looked at again, or -1. */
    long nextCheck(long now) {
        if (end == 0) return -1;
        return Math.max(FADE_STEP_MS, end - now - FADE_MS);
    }

    /** For the state file and the page: "", "song", or the time in milliseconds since 1970. */
    @Override public String toString() { return afterSong ? SONG : end > 0 ? String.valueOf(end) : ""; }

    void read(String text) {
        clear();
        if (SONG.equals(text)) afterSong = true;
        else if (!text.isEmpty()) {
            try { end = Math.max(0, Long.parseLong(text)); } catch (NumberFormatException damaged) { /* no timer */ }
        }
    }
}

package com.musicdesk.android;

import android.content.Context;
import android.content.Intent;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * How a screen talks to the player, which lives in a process of its own: orders go out, and the player
 * answers every change with the broadcast {@link MusicPlaybackService#ACTION_STATE}.
 */
final class PlayerLink {
    private final Context context;

    PlayerLink(Context context) { this.context = context; }

    /** The last known state, for a screen that has just opened, or "" when nothing was played yet. */
    String state() { return PlaybackStore.lastState(context); }

    /** The queue as it is really played, or "" when there is none or it is just being written. */
    String queue() {
        JSONObject queue = PlaybackStore.peek(PlaybackStore.actualQueueFile(context));
        return queue == null ? "" : queue.toString();
    }

    /** @param queue {index, mode, request, tracks: [{uri, title, artist, album, place}]} in playing order */
    void playQueue(String queue) {
        PlaybackStore.write(PlaybackStore.queueFile(context), queue);
        order(MusicPlaybackService.ACTION_PLAY_QUEUE, 0);
    }

    /** Changes the queue without touching the current song. */
    void updateQueue(String queue) {
        PlaybackStore.write(PlaybackStore.queueFile(context), queue);
        order(MusicPlaybackService.ACTION_RELOAD_QUEUE, 0);
    }

    /** @param after the address of the song that will be right before it, or "" to make it the first one */
    void moveSong(String song, String after) {
        send(intent(MusicPlaybackService.ACTION_MOVE_SONG)
                .putExtra(MusicPlaybackService.EXTRA_SONG, song).putExtra(MusicPlaybackService.EXTRA_AFTER, after));
    }

    /** An order has room for some hundred songs, so many of them go in several. */
    private static final int SONGS_PER_ORDER = 200;

    void playNext(List<PlaybackQueue.Track> songs) {
        // The last ones first: each part goes right after the current song, in front of the part before.
        for (int end = songs.size(); end > 0; end -= SONGS_PER_ORDER) {
            try { sendSongs(MusicPlaybackService.ACTION_PLAY_NEXT, PlaybackStore.toJson(songs.subList(Math.max(0, end - SONGS_PER_ORDER), end))); }
            catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }
    }

    /** Takes songs out of the queue. When the current one goes, the next one follows, and without any the music stops. */
    void removeSongs(List<String> uris) {
        for (int from = 0; from < uris.size(); from += SONGS_PER_ORDER)
            sendSongs(MusicPlaybackService.ACTION_REMOVE_SONGS, new JSONArray(uris.subList(from, Math.min(uris.size(), from + SONGS_PER_ORDER))));
    }

    private void sendSongs(String action, JSONArray songs) {
        send(intent(action).putExtra(MusicPlaybackService.EXTRA_SONGS, songs.toString()));
    }

    /** @param command "next", "previous", "toggle_shuffle" or "toggle_repeat" */
    void control(String command) {
        send(intent(MusicPlaybackService.ACTION_CONTROL).putExtra(MusicPlaybackService.EXTRA_COMMAND, command));
    }

    void play(double seconds) { order(MusicPlaybackService.ACTION_NATIVE_PLAY, seconds); }
    void pause() { order(MusicPlaybackService.ACTION_NATIVE_PAUSE, 0); }
    void seek(double seconds) { order(MusicPlaybackService.ACTION_NATIVE_SEEK, seconds); }
    void stop() { order(MusicPlaybackService.ACTION_NATIVE_STOP, 0); }

    /** @param minutes 0 switches the timer off, -1 stops the music after the current song */
    void setSleepTimer(int minutes) { order(MusicPlaybackService.ACTION_SLEEP_TIMER, minutes * 60.0); }

    /** @param running whether a player is there to read the settings again at once */
    void setEqualizer(String settings, boolean running) {
        PlaybackStore.write(PlaybackStore.equalizerFile(context), settings);
        if (running) order(MusicPlaybackService.ACTION_RELOAD_EQUALIZER, 0);
    }

    /** @param rules {ringing, others}, each "play", "duck" or "pause" */
    void setInterruptionRules(String rules, boolean running) {
        PlaybackStore.write(PlaybackStore.interruptionsFile(context), rules);
        if (running) order(MusicPlaybackService.ACTION_RELOAD_INTERRUPTIONS, 0);
    }

    private Intent intent(String action) { return new Intent(context, MusicPlaybackService.class).setAction(action); }

    private void order(String action, double seconds) {
        send(intent(action).putExtra(MusicPlaybackService.EXTRA_POSITION, (long) (seconds * 1000)));
    }

    private void send(Intent order) {
        try { context.startService(order); }
        catch (IllegalStateException notInForeground) {
            // Android refuses to start the player from a hidden screen; the next tap in the app will do it.
        }
    }
}

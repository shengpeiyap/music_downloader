package com.musicdesk.android;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Experiment, off by default and only in debug builds: once the app is out of sight, the service
 * plays on without the page. The service may live in its own process, so both sides talk through
 * two small files and through intents, never through static fields.
 */
final class PlaybackHandoff {
    private static final String PREF_EXPERIMENT = "native-playback";
    /** The service writes its state every five seconds; an older state means that it is gone. */
    private static final long FRESH_MS = 15_000L;
    /** Only the app's own process uses this. */
    private static Boolean serviceHasTheMusic;

    private PlaybackHandoff() { }

    static boolean enabled(Context context) {
        return BuildConfig.DEBUG && context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_EXPERIMENT, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_EXPERIMENT, enabled).apply();
        if (!enabled) queueFile(context).delete();
    }

    static synchronized boolean serviceHasTheMusic(Context context) {
        if (serviceHasTheMusic == null) serviceHasTheMusic = isFresh(read(stateFile(context)));
        return serviceHasTheMusic;
    }

    /** Let the service go on with the page's queue. The caller knows that music is playing. */
    static synchronized boolean give(Context context) {
        if (serviceHasTheMusic(context)) return true;
        if (!enabled(context) || !queueFile(context).getBaseFile().isFile()) return false;
        if (!send(context, MusicPlaybackService.ACTION_TAKE_OVER)) return false;
        serviceHasTheMusic = true;
        return true;
    }

    /** Stop the service's playback; returns the song and position to go on with, or "". */
    static synchronized String takeBack(Context context) {
        JSONObject state = read(stateFile(context));
        serviceHasTheMusic = false;
        if (state == null) return "";
        send(context, MusicPlaybackService.ACTION_HAND_BACK);
        stateFile(context).delete();
        try {
            boolean playing = state.optBoolean("playing") && isFresh(state);
            // Music that Android ended must not start again by itself just because the app was opened.
            if (playing) state.put("position", state.optDouble("position") + age(state) / 1000.0);
            return state.put("playing", playing).toString();
        } catch (JSONException impossible) { return ""; }
    }

    static AtomicFile queueFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "playback-queue.json")); }
    static AtomicFile stateFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "playback-state.json")); }

    static JSONObject read(AtomicFile file) {
        try { return new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8)); }
        catch (IOException | JSONException missing) { return null; }
    }

    static void write(AtomicFile file, String text) {
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(text.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException failure) {
            if (output != null) file.failWrite(output);
        }
    }

    private static long age(JSONObject state) { return SystemClock.elapsedRealtime() - state.optLong("at"); }

    private static boolean isFresh(JSONObject state) {
        // The clock starts again with the phone, so a state from before a restart looks newer than now.
        return state != null && age(state) >= 0 && age(state) < FRESH_MS;
    }

    private static boolean send(Context context, String action) {
        try { return context.startService(new Intent(context, MusicPlaybackService.class).setAction(action)) != null; }
        catch (IllegalStateException notAllowedNow) { return false; }
    }
}

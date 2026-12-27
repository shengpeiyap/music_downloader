package com.musicdesk.android;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the page and the native player both need: the queue and the last known state. The player may
 * live in its own process, so this uses small files and never static fields.
 */
final class PlaybackStore {
    private static final String PREF_ENABLED = "native-playback";
    /** The player writes its state every five seconds; an older state means that it is gone. */
    private static final long FRESH_MS = 15_000L;

    private PlaybackStore() { }

    /** Native playback is still being tested: debug builds only, and off until switched on. */
    static boolean enabled(Context context) {
        return BuildConfig.DEBUG && context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_ENABLED, enabled).apply();
    }

    static AtomicFile queueFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "playback-queue.json")); }
    static AtomicFile stateFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "playback-state.json")); }

    static AtomicFile equalizerFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "equalizer.json")); }

    static AtomicFile interruptionsFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "interruptions.json")); }

    /** The state for a page that has just opened, or "" when nothing was played yet. */
    static String lastState(Context context) {
        JSONObject state = read(stateFile(context));
        if (state == null) return "";
        // The clock starts again with the phone, so a state from before a restart looks newer than now.
        long age = SystemClock.elapsedRealtime() - state.optLong("at");
        try {
            // Music that Android ended must not start again by itself just because the app was opened.
            return state.put("playing", state.optBoolean("playing") && age >= 0 && age < FRESH_MS).toString();
        } catch (JSONException impossible) { return ""; }
    }

    /** Whether there is music to go on with; stopping it for good deletes the state. */
    static boolean canResume(Context context) {
        return enabled(context) && read(stateFile(context)) != null && read(queueFile(context)) != null;
    }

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
}

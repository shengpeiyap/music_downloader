package com.musicdesk.android;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the page and the native player both need: the queue and the last known state. The player
 * lives in its own process, so this uses small files and never static fields. Nothing locks a file
 * between processes, so each has only one writer, and everybody else reads it with peek().
 */
final class PlaybackStore {
    private static final String PREF_ENABLED = "native-playback";
    /** The player writes its state every five seconds; an older state means that it is gone. */
    private static final long FRESH_MS = 15_000L;

    private PlaybackStore() { }

    /** On unless the user went back to playing in the page, because a phone may have trouble with it. */
    static boolean enabled(Context context) {
        return context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_ENABLED, enabled).apply();
    }

    /** The queue the page asks for. Only the page writes it. */
    static AtomicFile queueFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "playback-queue.json")); }
    /** The queue as it is really played, which the notification can change too. Only the player writes it. */
    static AtomicFile actualQueueFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "playback-actual-queue.json")); }
    /** Only the player writes it. */
    static AtomicFile stateFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "playback-state.json")); }

    static AtomicFile equalizerFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "equalizer.json")); }

    static AtomicFile interruptionsFile(Context context) { return new AtomicFile(new File(context.getFilesDir(), "interruptions.json")); }

    /** The state for a page that has just opened, or "" when nothing was played yet. */
    static String lastState(Context context) {
        JSONObject state = peek(stateFile(context));
        if (state == null) return "";
        // The clock starts again with the phone, so a state from before a restart looks newer than now.
        long age = SystemClock.elapsedRealtime() - state.optLong("at");
        try {
            // Music that Android ended must not start again by itself just because the app was opened.
            return state.put("playing", state.optBoolean("playing") && age >= 0 && age < FRESH_MS).toString();
        } catch (JSONException impossible) { return ""; }
    }

    /**
     * For a file that another process writes: AtomicFile.readFully() would repair it, and so undo a
     * write that is just going on. Null when there is nothing whole to read right now.
     */
    static JSONObject peek(AtomicFile file) {
        File base = file.getBaseFile();
        for (File candidate : new File[]{base, new File(base.getPath() + ".bak")}) {  // the old one, before Android 11
            try (FileInputStream input = new FileInputStream(candidate)) {
                ByteArrayOutputStream text = new ByteArrayOutputStream();
                byte[] buffer = new byte[65536];
                for (int count; (count = input.read(buffer)) > 0; ) text.write(buffer, 0, count);
                return new JSONObject(text.toString("UTF-8"));
            } catch (IOException | JSONException unusable) { /* try the other one */ }
        }
        return null;
    }

    /** Null when the data holds no usable queue. */
    static PlaybackQueue toQueue(JSONObject data) {
        if (data == null) return null;
        try {
            return new PlaybackQueue(toTracks(data.getJSONArray("tracks")), data.getInt("index"), data.optString("mode"));
        } catch (JSONException | IllegalArgumentException unusable) { return null; }
    }

    private static List<PlaybackQueue.Track> toTracks(JSONArray items) throws JSONException {
        List<PlaybackQueue.Track> tracks = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            tracks.add(new PlaybackQueue.Track(item.getString("uri"), item.optString("title"),
                    item.optString("artist"), item.optString("album"), item.optInt("place", i)));
        }
        return tracks;
    }

    static List<PlaybackQueue.Track> toTracks(String songs) {
        try { return toTracks(new JSONArray(String.valueOf(songs))); }
        catch (JSONException unusable) { return new ArrayList<>(); }
    }

    static Set<String> toAddresses(String songs) {
        Set<String> addresses = new HashSet<>();
        try {
            JSONArray items = new JSONArray(String.valueOf(songs));
            for (int i = 0; i < items.length(); i++) addresses.add(items.getString(i));
        } catch (JSONException unusable) { /* then nothing is removed */ }
        return addresses;
    }

    static JSONObject toJson(PlaybackQueue queue) throws JSONException {
        return new JSONObject().put("index", queue.index()).put("mode", queue.mode()).put("tracks", toJson(queue.tracks()));
    }

    static JSONArray toJson(List<PlaybackQueue.Track> tracks) throws JSONException {
        JSONArray items = new JSONArray();
        for (PlaybackQueue.Track track : tracks) {
            items.put(new JSONObject().put("uri", track.uri).put("title", track.title).put("artist", track.artist)
                    .put("album", track.album).put("place", track.place()));
        }
        return items;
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

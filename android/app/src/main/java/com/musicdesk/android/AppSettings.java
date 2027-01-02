package com.musicdesk.android;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Favorites and the other settings that the page and the native interface share. Web storage cannot be
 * read from Java, so this file is the one that counts; web/android_settings.js hands the old values over.
 * The values are the texts the page has always stored. Only the process with the screen may use this.
 */
final class AppSettings {
    /** Everything else stays in the page. The pairing token (musicdesk-api-config) must never be added. */
    static final List<String> KEYS = Collections.unmodifiableList(Arrays.asList(
            "musicdesk-favorites", "musicdesk-language", "musicdesk-bilingual-lyrics", "musicdesk-eq", "musicdesk-interruptions", "musicdesk-recent-days",
            "musicdesk-library-order"));
    /** Favorites hold one address per song, and a library has up to 5000. */
    private static final int MAX_LENGTH = 4_000_000;
    private static AppSettings instance;

    private final AtomicFile file;
    private final Map<String, String> values = new HashMap<>();

    private AppSettings(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), "musicdesk-settings.json"));
        JSONObject saved = PlaybackStore.read(file);
        if (saved == null) return;  // new or damaged: the page still has its own copy and hands it over
        for (String key : KEYS) {
            Object value = saved.opt(key);
            if (value instanceof String && accepts(key, (String) value)) values.put(key, (String) value);
        }
    }

    static synchronized AppSettings get(Context context) {
        if (instance == null) instance = new AppSettings(context.getApplicationContext());
        return instance;
    }

    static boolean accepts(String key, String value) {
        return KEYS.contains(key) && value != null && value.length() <= MAX_LENGTH;
    }

    /** {keys, values}; a key without a value was never handed over. */
    synchronized String forPage() {
        try { return new JSONObject().put("keys", new JSONArray(KEYS)).put("values", new JSONObject(values)).toString(); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    /** "" when it was never set. */
    synchronized String value(String key) { return values.containsKey(key) ? values.get(key) : ""; }

    /** The addresses of the favorite songs, in a set of the caller's own. */
    Set<String> favorites() {
        Set<String> songs = new LinkedHashSet<>();
        try {
            JSONArray saved = new JSONArray(value("musicdesk-favorites"));
            for (int i = 0; i < saved.length(); i++) songs.add(saved.getString(i));
        } catch (JSONException neverUsed) { /* then there are none */ }
        return songs;
    }

    boolean saveFavorites(Set<String> songs) { return save("musicdesk-favorites", new JSONArray(songs).toString()); }

    /** Returns false when the value could not be saved; the old one then stays valid. */
    synchronized boolean save(String key, String value) {
        if (!accepts(key, value)) return false;
        Map<String, String> changed = new HashMap<>(values);
        changed.put(key, value);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(new JSONObject(changed).toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException failure) {
            if (output != null) file.failWrite(output);
            return false;
        }
        values.put(key, value);
        return true;
    }
}

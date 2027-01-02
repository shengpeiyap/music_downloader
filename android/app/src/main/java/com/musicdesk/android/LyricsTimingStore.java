package com.musicdesk.android;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import org.json.JSONException;
import org.json.JSONObject;

/** Keeps the lyrics timing of every song. To be used on the main thread of the process with the screen. */
final class LyricsTimingStore {
    private static LyricsTimingStore instance;

    private final AtomicFile file;
    private LyricsTiming timing = new LyricsTiming();

    private LyricsTimingStore(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), "musicdesk-lyrics-timing.json"));
        JSONObject saved = PlaybackStore.read(file), shifts = saved == null ? null : saved.optJSONObject("shifts");
        if (shifts != null) for (Iterator<String> keys = shifts.keys(); keys.hasNext(); ) {
            String key = keys.next();
            timing.set(key, shifts.optInt(key));
        }
    }

    static synchronized LyricsTimingStore get(Context context) {
        if (instance == null) instance = new LyricsTimingStore(context.getApplicationContext());
        return instance;
    }

    int of(String key) { return timing.of(key); }

    /** Returns false when it could not be saved; then nothing has changed. */
    boolean set(String key, int shift) {
        LyricsTiming changed = timing.copy();
        changed.set(key, shift);
        FileOutputStream output = null;
        try {
            JSONObject shifts = new JSONObject(changed.all());
            output = file.startWrite();
            output.write(new JSONObject().put("version", 1).put("shifts", shifts).toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException | JSONException failure) {
            if (output != null) file.failWrite(output);
            return false;
        }
        timing = changed;
        return true;
    }
}

package com.musicdesk.android;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Keeps the playlists in a file of their own. To be used on the main thread of the process with the screen. */
final class PlaylistStore {
    private static final String NAME = "musicdesk-playlists.json";
    private static PlaylistStore instance;

    private final AtomicFile file;
    private Playlists playlists = new Playlists();

    private PlaylistStore(Context context) {
        File place = new File(context.getFilesDir(), NAME);
        file = new AtomicFile(place);
        JSONObject saved = PlaybackStore.read(file);
        try {
            if (saved != null) playlists = read(saved);
        } catch (JSONException damaged) { saved = null; }
        // Nobody can make this list again, so a file that cannot be read is put aside instead of being overwritten.
        if (saved == null && place.exists()) place.renameTo(new File(context.getFilesDir(), NAME + ".damaged"));
    }

    static synchronized PlaylistStore get(Context context) {
        if (instance == null) instance = new PlaylistStore(context.getApplicationContext());
        return instance;
    }

    Playlists now() { return playlists; }

    /** Returns false when the change could not be saved; then nothing has changed. */
    boolean change(Consumer<Playlists> change) {
        Playlists changed = playlists.copy();
        change.accept(changed);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(toJson(changed).toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException | JSONException failure) {
            if (output != null) file.failWrite(output);
            return false;
        }
        playlists = changed;
        return true;
    }

    private static Playlists read(JSONObject saved) throws JSONException {
        Playlists found = new Playlists();
        JSONArray lists = saved.getJSONArray("playlists");
        for (int i = 0; i < lists.length(); i++) {
            JSONObject list = lists.getJSONObject(i);
            JSONArray songs = list.getJSONArray("songs");
            List<Playlists.Entry> entries = new ArrayList<>();
            for (int j = 0; j < songs.length(); j++) {
                JSONObject song = songs.getJSONObject(j);
                entries.add(new Playlists.Entry(song.getString("uri"), song.optString("path")));
            }
            found.restore(list.getString("id"), list.getString("name"), entries);
        }
        return found;
    }

    private static JSONObject toJson(Playlists playlists) throws JSONException {
        JSONArray lists = new JSONArray();
        for (Playlists.Playlist list : playlists.all()) {
            JSONArray songs = new JSONArray();
            for (Playlists.Entry song : list.entries()) songs.put(new JSONObject().put("uri", song.uri).put("path", song.path));
            lists.put(new JSONObject().put("id", list.id).put("name", list.name()).put("songs", songs));
        }
        return new JSONObject().put("version", 1).put("playlists", lists);
    }
}

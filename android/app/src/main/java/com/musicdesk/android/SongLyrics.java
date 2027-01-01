package com.musicdesk.android;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Reads the lyrics inside a song. Only Python knows all the formats, and it needs a copy of the whole file,
 * so this is only done when the lyrics are looked at, and the text is kept.
 */
final class SongLyrics {
    interface Listener {
        /** @param text "" when the song has none, null when it could not be read */
        void onLyrics(String text);
    }

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile String wanted = "";

    SongLyrics(Context context) { this.context = context.getApplicationContext(); }

    void close() {
        wanted = "";
        executor.shutdownNow();
    }

    /** With the date of the file, so that edited lyrics are read again. */
    static String key(String uri, long modified) { return uri + "@" + modified; }

    /**
     * @param name     with the ending that tells the format; "" when it is not known
     * @param modified 0 when it is not known; then the text is not kept, since nobody could tell that it changed
     */
    void read(String uri, String name, long modified, Listener listener) {
        String key = key(uri, modified);
        wanted = key;
        executor.execute(() -> {
            if (!key.equals(wanted)) return;  // already another song
            String text = null;
            try { text = load(uri, name, modified, key); } catch (Throwable unreadable) { /* said so on the screen */ }
            String found = text;
            main.post(() -> { if (key.equals(wanted)) listener.onLyrics(found); });
        });
    }

    private String load(String uri, String name, long modified, String key) throws IOException {
        File folder = new File(context.getCacheDir(), "musicdesk-lyrics");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("No folder for lyrics");
        AtomicFile kept = new AtomicFile(new File(folder, UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)) + ".txt"));
        if (modified > 0) {
            try { return new String(kept.readFully(), StandardCharsets.UTF_8); } catch (IOException notYet) { /* read it below */ }
        }
        String file = name.isEmpty() ? nameOf(context, Uri.parse(uri)) : name;
        File[] left = folder.listFiles((place, each) -> each.startsWith("song"));  // the app was ended while it read one
        if (left != null) for (File each : left) each.delete();
        File copy = new File(folder, "song" + NativeTools.extensionOf(file == null ? "" : file).replaceAll("[^.\\w]", ""));
        String text;
        try {
            try (InputStream input = context.getContentResolver().openInputStream(Uri.parse(uri)); FileOutputStream output = new FileOutputStream(copy)) {
                if (input == null) throw new IOException("The song cannot be opened");
                byte[] buffer = new byte[64 * 1024];
                for (int count; (count = input.read(buffer)) != -1; ) {
                    if (!key.equals(wanted)) throw new IOException("Not wanted any more");
                    output.write(buffer, 0, count);
                }
            }
            text = NativeTools.downloader(context).callAttr("read_local_lyrics", copy.getAbsolutePath()).toString();
        } finally { copy.delete(); }
        if (modified > 0) {
            FileOutputStream output = null;
            try {
                output = kept.startWrite();
                output.write(text.getBytes(StandardCharsets.UTF_8));
                kept.finishWrite(output);
            } catch (IOException full) { if (output != null) kept.failWrite(output); }
        }
        return text;
    }

    /** The address of a song from the phone's list is only a number; its name tells the format. */
    static String nameOf(Context context, Uri song) {
        try (Cursor row = context.getContentResolver().query(song, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            return row != null && row.moveToFirst() ? row.getString(0) : null;
        }
    }
}

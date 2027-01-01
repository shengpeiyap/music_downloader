package com.musicdesk.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Cover pictures for the native interface: small ones from memory or the disk cache, the large one from the song. */
final class Covers {
    private static final int SMALL = 192, LARGE = 1024;
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private final Context context;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> small = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 16)) {
        @Override protected int sizeOf(String key, Bitmap cover) { return cover.getByteCount(); }
    };

    Covers(Context context) { this.context = context.getApplicationContext(); }

    void close() { executor.shutdownNow(); }

    /** Fills the view once the cover is there, unless it shows another song by then. */
    void showSmall(ImageView view, LibraryIndex.Song song) {
        // With the date of the file, so that a song with a new cover does not keep its old picture.
        String key = UUID.nameUUIDFromBytes((song.uri + "@" + song.modified).getBytes(StandardCharsets.UTF_8)).toString();
        if (key.equals(view.getTag())) return;
        view.setTag(key);
        Bitmap known = small.get(key);
        view.setImageBitmap(known);
        if (known == null) load(view, key, () -> readSmall(song.uri, key), cover -> small.put(key, cover));
    }

    void showLarge(ImageView view, String uri) {
        if (uri.equals(view.getTag())) return;
        view.setTag(uri);
        view.setImageBitmap(null);
        if (!uri.isEmpty()) load(view, uri, () -> embedded(context, Uri.parse(uri), LARGE), cover -> { });
    }

    private interface Reader { Bitmap read(); }
    private interface Keeper { void keep(Bitmap cover); }

    private void load(ImageView view, Object tag, Reader reader, Keeper keeper) {
        if (executor.isShutdown()) return;
        executor.execute(() -> {
            if (!tag.equals(view.getTag())) return;  // scrolled away in the meantime
            Bitmap cover = reader.read();
            if (cover == null) return;
            keeper.keep(cover);
            main.post(() -> { if (tag.equals(view.getTag())) view.setImageBitmap(cover); });
        });
    }

    private Bitmap readSmall(String uri, String key) {
        File folder = new File(context.getCacheDir(), "musicdesk-art");
        File picture = new File(folder, key + ".jpg"), none = new File(folder, key + ".none");
        if (none.isFile()) return null;
        Bitmap saved = picture.isFile() ? BitmapFactory.decodeFile(picture.getPath()) : null;
        if (saved != null) return saved;
        Bitmap cover = embedded(context, Uri.parse(uri), SMALL);
        folder.mkdirs();
        try {
            if (cover == null) none.createNewFile();
            else try (FileOutputStream output = new FileOutputStream(picture)) { cover.compress(Bitmap.CompressFormat.JPEG, 82, output); }
        } catch (IOException full) { /* it is read from the song again next time */ }
        return cover;
    }

    /** The cover inside the file, made smaller until it fits; null when it has none. */
    static Bitmap embedded(Context context, Uri song, int maxEdge) {
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            metadata.setDataSource(context, song);
            byte[] picture = metadata.getEmbeddedPicture();
            if (picture == null || picture.length > MAX_BYTES) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
            int sample = 1;
            while (Math.max(options.outWidth / sample, options.outHeight / sample) > maxEdge) sample *= 2;
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(picture, 0, picture.length, options);
        } catch (RuntimeException unreadable) {
            return null;
        } finally {
            try { metadata.release(); } catch (IOException ignored) { }
        }
    }
}

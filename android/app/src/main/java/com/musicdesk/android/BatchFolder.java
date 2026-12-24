package com.musicdesk.android;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Where playlist downloads are saved without a dialog: Music/MusicDesk, or a folder the user picked.
 * The default spares people the system's folder picker, which the back button only leaves by
 * climbing up folder by folder.
 */
final class BatchFolder {
    private static final String PREF_FOLDER = "batch-folder-uri";
    private static final String DEFAULT_FOLDER = Environment.DIRECTORY_MUSIC + "/MusicDesk";

    private static final String CANNOT_WRITE = "无法写入保存文件夹，请检查剩余空间，或重新选择文件夹。";

    private BatchFolder() { }

    static Intent picker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        // The picker otherwise starts at the storage root, which Android does not allow to be chosen.
        if (Build.VERSION.SDK_INT >= 26) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Music"));
        return intent;
    }

    /** Throws SecurityException when the provider does not grant lasting write access. */
    static void remember(Context context, Uri tree) {
        context.getContentResolver().takePersistableUriPermission(tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        preferences(context).edit().putString(PREF_FOLDER, tree.toString()).apply();
    }

    /** The picked folder, or null when there is none or Android withdrew the permission. */
    private static Uri picked(Context context) {
        String value = preferences(context).getString(PREF_FOLDER, "");
        if (value.isEmpty()) return null;
        Uri tree = Uri.parse(value);
        for (UriPermission permission : context.getContentResolver().getPersistedUriPermissions()) {
            if (permission.getUri().equals(tree) && permission.isWritePermission()) return tree;
        }
        return null;
    }

    /** A readable name such as "Music/MusicDesk", or "" when a folder has to be picked first. */
    static String name(Context context) {
        Uri tree = picked(context);
        // Before Android 10 writing to the shared Music folder would need a storage permission.
        if (tree == null) return Build.VERSION.SDK_INT >= 29 ? DEFAULT_FOLDER : "";
        String id = DocumentsContract.getTreeDocumentId(tree);
        String path = id.substring(id.indexOf(':') + 1);
        return path.isEmpty() ? id : path;
    }

    /** Copies a finished song in; the provider picks a free name when the file already exists. */
    static void save(Context context, File song) throws IOException {
        Uri tree = picked(context);
        if (tree == null && Build.VERSION.SDK_INT >= 29) { saveToDefault(context, song); return; }
        Uri target = null;
        try {
            Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            target = DocumentsContract.createDocument(context.getContentResolver(), parent, "audio/mpeg", song.getName());
            if (target == null) throw new IOException("folder refused the file");
            copy(context, song, target);
        } catch (IOException | RuntimeException failure) {
            if (target != null) {
                try { DocumentsContract.deleteDocument(context.getContentResolver(), target); }
                catch (Exception ignored) { }
            }
            throw new IOException(CANNOT_WRITE, failure);
        }
    }

    @TargetApi(29)
    private static void saveToDefault(Context context, File song) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        Uri target = null;
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, song.getName());
            values.put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, DEFAULT_FOLDER);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);  // other apps see it once it is complete
            target = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
            if (target == null) throw new IOException("media store refused the file");
            copy(context, song, target);
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(target, values, null, null);
        } catch (IOException | RuntimeException failure) {
            if (target != null) {
                try { resolver.delete(target, null, null); }
                catch (RuntimeException ignored) { }
            }
            throw new IOException(CANNOT_WRITE, failure);
        }
    }

    private static void copy(Context context, File song, Uri target) throws IOException {
        try (InputStream input = new FileInputStream(song);
             OutputStream output = context.getContentResolver().openOutputStream(target, "w")) {
            if (output == null) throw new IOException("cannot open the new file");
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
    }
}

package com.musicdesk.android;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** The folder the user picked once for playlist downloads; songs are written there without a dialog. */
final class BatchFolder {
    private static final String PREF_FOLDER = "batch-folder-uri";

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

    /** The folder, or null when none was picked or Android withdrew the permission. */
    static Uri get(Context context) {
        String value = preferences(context).getString(PREF_FOLDER, "");
        if (value.isEmpty()) return null;
        Uri tree = Uri.parse(value);
        for (UriPermission permission : context.getContentResolver().getPersistedUriPermissions()) {
            if (permission.getUri().equals(tree) && permission.isWritePermission()) return tree;
        }
        return null;
    }

    /** A readable name such as "Music/MusicDesk". */
    static String name(Uri tree) {
        if (tree == null) return "";
        String id = DocumentsContract.getTreeDocumentId(tree);
        String path = id.substring(id.indexOf(':') + 1);
        return path.isEmpty() ? id : path;
    }

    /** Copies a finished song in; the provider picks a free name when the file already exists. */
    static void save(Context context, Uri tree, File song) throws IOException {
        Uri target = null;
        try {
            Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            target = DocumentsContract.createDocument(context.getContentResolver(), parent, "audio/mpeg", song.getName());
            if (target == null) throw new IOException("folder refused the file");
            try (InputStream input = new FileInputStream(song);
                 OutputStream output = context.getContentResolver().openOutputStream(target, "w")) {
                if (output == null) throw new IOException("cannot open the new file");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            }
        } catch (IOException | RuntimeException failure) {
            if (target != null) {
                try { DocumentsContract.deleteDocument(context.getContentResolver(), target); }
                catch (Exception ignored) { }
            }
            throw new IOException("无法写入保存文件夹，请检查剩余空间，或重新选择文件夹。", failure);
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
    }
}

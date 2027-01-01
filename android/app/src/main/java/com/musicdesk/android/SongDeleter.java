package com.musicdesk.android;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.IntentSender;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.MediaStore;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Deletes the file of one song. The user has confirmed it by then, but the app may only read most files,
 * so Android asks as well, or the user picks the song's folder again and allows changes there. Whoever
 * says no there, or picks another folder, keeps the file. The song waits only in memory: after a restart
 * in between nothing is deleted.
 */
final class SongDeleter {
    interface Listener {
        /** The folder has to be picked again; go on with {@link #pickFolder}. */
        void onAccessNeeded();
        void onDone(LibraryIndex.Song song, boolean deleted);
    }

    private final MainActivity host;
    private final Executor worker;
    private final Listener listener;
    private LibraryIndex.Song waiting;

    SongDeleter(MainActivity host, Executor worker, Listener listener) {
        this.host = host;
        this.worker = worker;
        this.listener = listener;
    }

    void delete(LibraryIndex.Song song) {
        waiting = null;
        worker.execute(() -> {
            Uri file = writable(song);
            if (file != null) {
                finish(song, remove(file));
                return;
            }
            Uri listed = Build.VERSION.SDK_INT >= 30 ? inPhoneList(song) : null;
            host.runOnUiThread(() -> {
                waiting = song;
                if (listed == null) listener.onAccessNeeded();
                else askAndroid(song, listed);
            });
        });
    }

    private void askAndroid(LibraryIndex.Song song, Uri listed) {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            PendingIntent question = MediaStore.createDeleteRequest(host.getContentResolver(), Collections.singletonList(listed));
            host.askAndroid(question.getIntentSender(), MainActivity.DELETE_SONG_REQUEST);
        } catch (IntentSender.SendIntentException | RuntimeException refused) { done(song, false); }
    }

    void pickFolder() {
        if (waiting == null) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if (Build.VERSION.SDK_INT >= 26 && waiting.path.contains(":")) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", PhoneFolders.folderOf(waiting.path)));
        try { host.startActivityForResult(intent, MainActivity.DELETE_FOLDER_REQUEST); }
        catch (RuntimeException noPicker) { done(waiting, false); }
    }

    void cancel() { waiting = null; }

    void onResult(int request, int result, Intent data) {
        LibraryIndex.Song song = waiting;
        if (song == null) return;
        if (request == MainActivity.DELETE_SONG_REQUEST) {
            done(song, result == Activity.RESULT_OK);  // Android has deleted it itself
            return;
        }
        Uri tree = result == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (tree == null || !holds(tree, song)) {
            done(song, false);
            return;
        }
        try {
            host.getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException onlyReading) {
            done(song, false);
            return;
        }
        waiting = null;
        worker.execute(() -> {
            Uri file = writable(song);
            finish(song, file != null && remove(file));
        });
    }

    private void finish(LibraryIndex.Song song, boolean deleted) { host.runOnUiThread(() -> done(song, deleted)); }

    private void done(LibraryIndex.Song song, boolean deleted) {
        waiting = null;
        listener.onDone(song, deleted);
    }

    /** The song's address inside a folder where the user allows changes, or null. */
    private Uri writable(LibraryIndex.Song song) {
        for (UriPermission permission : host.getContentResolver().getPersistedUriPermissions()) {
            Uri tree = permission.getUri();
            if (!permission.isWritePermission() || !DocumentsContract.isTreeUri(tree) || !holds(tree, song)) continue;
            if (song.uri.startsWith(tree + "/document/")) return Uri.parse(song.uri);
            return DocumentsContract.buildDocumentUriUsingTree(tree, song.path);
        }
        return null;
    }

    private static boolean holds(Uri tree, LibraryIndex.Song song) {
        if (song.uri.startsWith(tree + "/document/")) return true;
        // Only the phone's own storage has addresses that can be worked out from a path.
        return "com.android.externalstorage.documents".equals(tree.getAuthority())
                && PhoneFolders.inside(DocumentsContract.getTreeDocumentId(tree), song.path);
    }

    /** The song in the phone's own list of audio files, or null when it is not there or cannot be read. */
    private Uri inPhoneList(LibraryIndex.Song song) {
        if (song.uri.startsWith(PhoneMusic.PREFIX)) return Uri.parse(song.uri);
        List<PhoneFolders.Audio> files = song.path.isEmpty() ? null : PhoneMusic.list(host);
        if (files != null) for (PhoneFolders.Audio file : files)
            if (PhoneFolders.key(file.song.path).equals(PhoneFolders.key(song.path))) return Uri.parse(file.song.uri);
        return null;
    }

    private boolean remove(Uri file) {
        ContentResolver files = host.getContentResolver();
        try {
            String type = files.getType(file);
            // Deleting a folder would take everything in it along.
            return type != null && !type.equals(Document.MIME_TYPE_DIR) && DocumentsContract.deleteDocument(files, file);
        } catch (Exception refused) { return false; }
    }
}

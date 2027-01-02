package com.musicdesk.android;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The music folders the user has chosen, the songs in them and the hidden songs. One per process, so
 * that a scan left over from a closed screen cannot write an old index over a newer one. Folders are
 * read without holding the lock.
 */
final class LibraryStore {
    private static final String PREF_SAVED_FOLDERS = "saved-folder-uris";
    /** Folders that were read to the end once. Only what appears in them later is new to the library. */
    private static final String PREF_READ_FOLDERS = "read-folder-uris";
    /** In seconds; 0 shows everything. */
    private static final String PREF_SHORTEST = "shortest-song-seconds";
    private static LibraryStore instance;

    private final Context context;
    private final LibraryIndex index = new LibraryIndex();
    private final PhoneFolders phoneFolders = new PhoneFolders();
    private boolean usesPhoneList;
    private boolean loaded;

    private LibraryStore(Context context) { this.context = context; }

    static synchronized LibraryStore get(Context context) {
        if (instance == null) instance = new LibraryStore(context.getApplicationContext());
        return instance;
    }

    // ---- Folders ----

    Set<String> savedFolders() {
        return new HashSet<>(preferences().getStringSet(PREF_SAVED_FOLDERS, Collections.emptySet()));
    }

    /** Keeps the access the picker granted, so that the folder can be read again after a restart. */
    void rememberFolder(Uri tree, int grantedFlags) {
        context.getContentResolver().takePersistableUriPermission(tree,
                grantedFlags & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
        synchronized (this) {
            Set<String> saved = savedFolders();
            saved.add(tree.toString());
            preferences().edit().putStringSet(PREF_SAVED_FOLDERS, saved).apply();
            load();
            // Picking a folder by hand is a clear wish to see it, also when it was hidden before.
            String path = PhoneFolders.pathOfDocument(tree.toString().replaceFirst("/tree/", "/document/"));
            if (!path.isEmpty() && phoneFolders.hides(path)) {
                phoneFolders.choose(Collections.singletonMap(path, true));
                savePhoneFolders();
            }
        }
    }

    boolean forgetFolder(String folder) {
        synchronized (this) {
            Set<String> saved = savedFolders();
            if (!saved.remove(folder)) return false;
            Set<String> read = new HashSet<>(preferences().getStringSet(PREF_READ_FOLDERS, Collections.emptySet()));
            read.remove(folder);
            preferences().edit().putStringSet(PREF_SAVED_FOLDERS, saved).putStringSet(PREF_READ_FOLDERS, read).apply();
            load();
            try {
                index.removeFolder(prefix(Uri.parse(folder)));
                saveIndex();
            } catch (RuntimeException notAFolderAddress) { /* then no song belongs to it */ }
        }
        Uri tree = Uri.parse(folder);
        for (UriPermission permission : context.getContentResolver().getPersistedUriPermissions()) {
            if (!permission.getUri().equals(tree)) continue;
            int flags = (permission.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                    | (permission.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
            try { if (flags != 0) context.getContentResolver().releasePersistableUriPermission(tree, flags); }
            catch (SecurityException ignored) { }
        }
        return true;
    }

    /** Where a folder is, for example "Music/Album"; empty for the whole storage. */
    static String folderName(String folder) {
        String id = DocumentsContract.getTreeDocumentId(Uri.parse(folder));
        return id == null ? "" : id.replaceFirst("^[^:]+:", "");
    }

    boolean isReadable(String folder) {
        for (UriPermission permission : context.getContentResolver().getPersistedUriPermissions()) {
            if (permission.getUri().toString().equals(folder) && permission.isReadPermission()) return true;
        }
        return false;
    }

    // ---- Very short audio ----

    synchronized int shortest() { return preferences().getInt(PREF_SHORTEST, 0); }

    /** Returns false when it could not be saved. Nothing is forgotten, so the songs are back as soon as it is 0 again. */
    synchronized boolean hideShorter(int seconds) {
        load();
        if (!preferences().edit().putInt(PREF_SHORTEST, seconds).commit()) return false;
        index.hideShorter(seconds * 1000L);
        return true;
    }

    synchronized int tooShort() { load(); return index.tooShort(); }

    /** What a screen that shows these songs has to add and take away. */
    synchronized Changes changesSince(Set<String> shown) { load(); return changesSince(shown, Collections.emptyList()); }

    private Changes changesSince(Set<String> shown, List<String> newFolders) {
        Set<String> now = index.visibleAddresses();
        List<LibraryIndex.Song> added = index.visible();
        added.removeIf(song -> shown.contains(song.uri));
        JSONArray gone = new JSONArray();
        for (String uri : shown) if (!now.contains(uri)) gone.put(uri);
        return new Changes(toJson(added), gone, newFolders);
    }

    // ---- Songs ----

    /** The songs of the last visit, without those of folders that were removed since. */
    synchronized JSONArray restore() {
        load();
        try {
            List<String> prefixes = new ArrayList<>();
            for (String folder : savedFolders()) prefixes.add(prefix(Uri.parse(folder)));
            if (usesPhoneList) prefixes.add(PhoneMusic.PREFIX);
            index.keepFolders(prefixes);
        } catch (RuntimeException unusualAddress) { /* rather show too much than lose songs */ }
        return toJson(index.visible());
    }

    /** All songs to show, as far as they are known now. */
    synchronized List<LibraryIndex.Song> songs() {
        load();
        return index.visible();
    }

    static final class Changes {
        final JSONArray songs;
        final JSONArray gone;
        /** Folders that appeared on the phone since the last time. */
        final List<String> newFolders;
        Changes(JSONArray songs, JSONArray gone) { this(songs, gone, Collections.emptyList()); }
        Changes(JSONArray songs, JSONArray gone, List<String> newFolders) { this.songs = songs; this.gone = gone; this.newFolders = newFolders; }
    }

    /** Reads a folder again. Takes long, so never on the main thread. */
    Changes scan(Uri tree) {
        boolean saved = savedFolders().contains(tree.toString());
        LibraryScan.Result result;
        try {
            Map<String, LibraryIndex.Song> known;
            synchronized (this) {
                load();
                known = index.inFolder(prefix(tree));
            }
            result = LibraryScan.run(new DocumentFolder(context, tree), known);
        } catch (RuntimeException notAFolderAddress) { result = new LibraryScan.Result(); }
        synchronized (this) {
            // The user may have removed the folder in the meantime.
            if (saved && !savedFolders().contains(tree.toString())) return new Changes(new JSONArray(), new JSONArray());
            Set<String> read = new HashSet<>(preferences().getStringSet(PREF_READ_FOLDERS, Collections.emptySet()));
            boolean readBefore = read.contains(tree.toString());
            long now = System.currentTimeMillis();
            index.add(result.songs, song -> readBefore ? now : song.fileDate(now));
            index.remove(result.gone);
            saveIndex();
            if (!readBefore && result.complete && !result.songs.isEmpty()) {  // without access it looks empty
                read.add(tree.toString());
                preferences().edit().putStringSet(PREF_READ_FOLDERS, read).apply();
            }
            return new Changes(toJson(index.visible(result.songs)), new JSONArray(result.gone));
        }
    }

    // ---- The phone's own list of music ----

    synchronized boolean usesPhoneList() { load(); return usesPhoneList; }

    /** The folders with audio files and whether they are, or would be, in the library. Null when the list cannot be read. */
    JSONArray phoneFolders() {
        List<PhoneFolders.Audio> files = PhoneMusic.list(context);
        if (files == null) return null;
        synchronized (this) {
            load();
            Set<String> inLibrary = new HashSet<>();
            for (LibraryIndex.Song song : index.visible()) if (!song.path.isEmpty()) inLibrary.add(PhoneFolders.key(PhoneFolders.folderOf(song.path)));
            JSONArray folders = new JSONArray();
            try {
                for (PhoneFolders.Folder folder : PhoneFolders.group(files, shortest() * 1000L)) {
                    // What is in the library already must not leave it because of a guess.
                    boolean shown = usesPhoneList && phoneFolders.isChosen(folder.path) ? phoneFolders.shows(folder)
                            : inLibrary.contains(PhoneFolders.key(folder.path)) || phoneFolders.shows(folder);
                    folders.put(new JSONObject().put("path", folder.path).put("songs", folder.songs).put("short", folder.brief).put("shown", shown));
                }
            } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
            return folders;
        }
    }

    /** What is in one of these folders, by title; null when the list cannot be read. */
    List<LibraryIndex.Song> songsIn(String folder) {
        List<PhoneFolders.Audio> files = PhoneMusic.list(context);
        return files == null ? null : PhoneFolders.songsIn(folder, files);
    }

    /** Whether folders were chosen before; the choice is kept while the phone's list is not used. */
    synchronized boolean hasChosenPhoneFolders() {
        load();
        return !phoneFolders.choices().isEmpty();
    }

    /** Starts using the phone's list, or stops with null. Returns false when that could not be saved. */
    synchronized boolean choosePhoneFolders(Map<String, Boolean> chosen) {
        load();
        boolean before = usesPhoneList;
        Map<String, Boolean> choices = phoneFolders.choices();
        usesPhoneList = chosen != null;
        if (chosen != null) phoneFolders.choose(chosen);
        boolean saved = savePhoneFolders();
        if (!saved) {
            usesPhoneList = before;
            phoneFolders.replace(choices);
        }
        index.useFolders(usesPhoneList ? phoneFolders : null);
        return saved;
    }

    /** Reads the phone's list again. {@code shown} are the songs the page has now. */
    Changes scanPhone(Set<String> shown) {
        List<PhoneFolders.Audio> files = usesPhoneList() ? PhoneMusic.list(context) : null;
        synchronized (this) {
            load();
            List<String> newFolders = new ArrayList<>();
            if (!usesPhoneList) index.removeFolder(PhoneMusic.PREFIX);
            else if (files != null) {
                Set<String> folders = new HashSet<>();
                Map<String, Boolean> additions = new HashMap<>();
                Set<String> silent = new HashSet<>();  // with nothing to show yet, so not worth a message
                for (PhoneFolders.Folder folder : PhoneFolders.group(files, shortest() * 1000L)) {
                    if (folder.songs == 0) silent.add(folder.path);
                    if (!phoneFolders.shows(folder)) continue;
                    folders.add(PhoneFolders.key(folder.path));
                    if (!phoneFolders.isChosen(folder.path)) additions.put(folder.path, true);
                }
                if (!additions.isEmpty()) {
                    phoneFolders.choose(additions);
                    savePhoneFolders();
                    for (String path : additions.keySet()) if (!silent.contains(path)) newFolders.add(path.substring(path.indexOf(':') + 1));
                }
                index.remove(PhoneFolders.gone(index.inFolder(PhoneMusic.PREFIX).values(), files));
                List<LibraryIndex.Song> songs = new ArrayList<>();
                List<String> elsewhere = new ArrayList<>();
                for (PhoneFolders.Audio file : files) {
                    boolean wanted = folders.contains(PhoneFolders.key(PhoneFolders.folderOf(file.song.path)));
                    if (wanted && songs.size() < LibraryScan.MAX_SONGS) songs.add(file.song);
                    else elsewhere.add(file.song.uri);
                }
                index.remove(elsewhere);
                // A folder that was just ticked holds old songs; one that appeared by itself holds new ones.
                Set<String> newlyShown = new HashSet<>(folders);
                for (LibraryIndex.Song song : index.inFolder(PhoneMusic.PREFIX).values()) newlyShown.remove(PhoneFolders.key(PhoneFolders.folderOf(song.path)));
                for (String path : additions.keySet()) newlyShown.remove(PhoneFolders.key(path));
                long now = System.currentTimeMillis();
                index.add(songs, song -> newlyShown.contains(PhoneFolders.key(PhoneFolders.folderOf(song.path))) ? song.fileDate(now) : now);
            }
            saveIndex();
            return changesSince(shown, newFolders);
        }
    }

    synchronized Set<String> visibleAddresses() { load(); return index.visibleAddresses(); }

    // ---- Hidden songs ----

    synchronized boolean hide(String uri) { return hide(Collections.singletonList(uri)); }

    /** All of them or none. */
    synchronized boolean hide(Collection<String> uris) {
        load();
        List<String> done = new ArrayList<>();
        boolean known = true;
        for (String uri : uris) {
            if (index.hide(uri)) done.add(uri);
            else known = false;
        }
        if (known && write(hiddenFile(), toJson(index.hidden()))) return true;
        index.unhide(done);  // they would be back after a restart
        return false;
    }

    /** Its file was deleted. The same file may be in the library under a second address. */
    synchronized void forget(LibraryIndex.Song song) {
        load();
        index.removeFile(song);
        saveIndex();
    }

    /** Returns the songs that can be shown again now, or null when the change could not be saved. */
    synchronized JSONArray unhide(Collection<String> uris) {
        load();
        List<LibraryIndex.Song> before = index.hidden();
        List<LibraryIndex.Song> back = index.unhide(uris);
        if (write(hiddenFile(), toJson(index.hidden()))) return toJson(back);
        index.hideAll(before);
        return null;
    }

    synchronized JSONArray hidden() {
        load();
        return toJson(index.hidden());
    }

    // ---- Files ----

    private AtomicFile indexFile() { return new AtomicFile(new File(context.getFilesDir(), "musicdesk-library-index.json")); }

    private AtomicFile hiddenFile() { return new AtomicFile(new File(context.getFilesDir(), "musicdesk-hidden-songs.json")); }

    private AtomicFile phoneFoldersFile() { return new AtomicFile(new File(context.getFilesDir(), "musicdesk-phone-folders.json")); }

    private void loadPhoneFolders() {
        try {
            JSONObject saved = new JSONObject(new String(phoneFoldersFile().readFully(), StandardCharsets.UTF_8));
            JSONObject folders = saved.getJSONObject("folders");
            Map<String, Boolean> choices = new HashMap<>();
            for (Iterator<String> paths = folders.keys(); paths.hasNext(); ) {
                String path = paths.next();
                choices.put(path, folders.getBoolean(path));
            }
            phoneFolders.replace(choices);
            usesPhoneList = saved.getBoolean("on");
        } catch (IOException | JSONException neverUsed) { /* the user has not asked for it yet */ }
        index.useFolders(usesPhoneList ? phoneFolders : null);
    }

    private boolean savePhoneFolders() {
        try { return write(phoneFoldersFile(), new JSONObject().put("on", usesPhoneList).put("folders", new JSONObject(phoneFolders.choices()))); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        loadPhoneFolders();
        index.hideShorter(shortest() * 1000L);
        index.add(read(indexFile()));
        index.hideAll(read(hiddenFile()));
    }

    private void saveIndex() { write(indexFile(), toJson(index.all())); }

    private static List<LibraryIndex.Song> read(AtomicFile file) {
        List<LibraryIndex.Song> songs = new ArrayList<>();
        try {
            JSONArray records = new JSONArray(new String(file.readFully(), StandardCharsets.UTF_8));
            for (int i = 0; i < records.length(); i++) {
                JSONObject record = records.optJSONObject(i);
                if (record == null || record.optString("uri").isEmpty()) continue;
                LibraryIndex.Song song = new LibraryIndex.Song(record.optString("uri"), record.optString("name"), record.optString("folderPath"),
                        record.optLong("modified", -1), record.optString("title"), record.optString("artist"), record.optString("album"),
                        record.optString("path", PhoneFolders.pathOfDocument(record.optString("uri"))), record.optLong("added")).onTrack(record.optInt("track", -1)).lasting(record.optLong("length", -1));
                songs.add(song.added > 0 ? song : song.addedAt(song.fileDate(System.currentTimeMillis())));  // from before 0.5.0
            }
        } catch (IOException | JSONException missing) { /* the next scan fills it again */ }
        return songs;
    }

    private static boolean write(AtomicFile file, Object records) {
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(records.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
            return true;
        } catch (IOException failure) {
            if (output != null) file.failWrite(output);
            return false;
        }
    }

    private static JSONArray toJson(List<LibraryIndex.Song> songs) {
        JSONArray records = new JSONArray();
        try {
            for (LibraryIndex.Song song : songs) {
                JSONObject record = new JSONObject().put("uri", song.uri).put("name", song.name).put("folderPath", song.folderPath)
                        .put("modified", song.modified).put("title", song.title).put("artist", song.artist).put("album", song.album).put("added", song.added).put("track", song.track).put("length", song.length);
                // The address of a song from the phone's list does not tell where the file is.
                if (song.uri.startsWith(PhoneMusic.PREFIX)) record.put("path", song.path);
                records.put(record);
            }
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        return records;
    }

    private SharedPreferences preferences() { return context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE); }

    /** What the addresses of all songs in this folder start with. */
    private static String prefix(Uri tree) {
        return DocumentsContract.buildTreeDocumentUri(tree.getAuthority(), DocumentsContract.getTreeDocumentId(tree)) + "/document/";
    }

    // ---- Reading a folder ----

    private static final class DocumentFolder implements LibraryScan.Folder {
        private final Context context;
        private final ContentResolver resolver;
        private final Uri tree;

        DocumentFolder(Context context, Uri tree) {
            this.context = context;
            this.resolver = context.getContentResolver();
            this.tree = tree;
        }

        @Override public String rootId() { return DocumentsContract.getTreeDocumentId(tree); }

        @Override public String uri(String id) { return DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(); }

        @Override public LibraryScan.Listing children(String id) throws IOException {
            List<LibraryScan.Entry> entries = new ArrayList<>();
            boolean complete;
            String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED};
            try (Cursor cursor = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)) {
                if (cursor == null) throw new IOException("folder cannot be read");
                Bundle extras = cursor.getExtras();
                complete = extras == null || !extras.getBoolean(DocumentsContract.EXTRA_LOADING) && extras.getString(DocumentsContract.EXTRA_ERROR) == null;
                while (cursor.moveToNext()) {
                    String mime = cursor.getString(2);
                    long modified = cursor.getColumnCount() > 3 && !cursor.isNull(3) ? cursor.getLong(3) : 0;
                    entries.add(new LibraryScan.Entry(cursor.getString(0), cursor.getString(1), mime, Document.MIME_TYPE_DIR.equals(mime), modified));
                }
            }
            return new LibraryScan.Listing(entries, complete);
        }

        @Override public LibraryIndex.Song read(LibraryScan.Entry entry, String uri, String folderPath) {
            String title = null, artist = null, album = null;
            int track = 0;
            long length = 0;
            MediaMetadataRetriever metadata = new MediaMetadataRetriever();
            try {
                metadata.setDataSource(context, Uri.parse(uri));
                title = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                artist = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                album = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
                track = LibraryIndex.Song.place(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                        metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER));
                String duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (duration != null) length = Long.parseLong(duration);
            } catch (RuntimeException ignored) {
                // The file name is still good enough when the tags cannot be read.
            } finally {
                try { metadata.release(); } catch (IOException ignored) { }
            }
            return new LibraryIndex.Song(uri, entry.name, folderPath, entry.modified,
                    text(title, entry.name.replaceFirst("(?i)\\.[^.]+$", "")), text(artist, "未知歌手"), text(album, "未知专辑")).onTrack(track).lasting(length);
        }

        private static String text(String value, String fallback) { return value == null || value.trim().isEmpty() ? fallback : value; }

        @Override public boolean exists(String uri) {
            try (Cursor cursor = resolver.query(Uri.parse(uri), new String[]{Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
                return cursor != null && cursor.moveToFirst();
            } catch (RuntimeException missing) { return false; }
        }

        @Override public boolean cancelled() { return Thread.currentThread().isInterrupted(); }
    }
}

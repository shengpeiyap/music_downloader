package com.musicdesk.android;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads one music folder and works out which known songs are gone. "Not seen" is not "gone": a lost
 * permission, a card that is not in the phone or a scan that ended early must never empty the
 * library. No Android APIs, so JUnit can test it.
 */
final class LibraryScan {
    static final int MAX_SONGS = 5000;
    private static final int MAX_DEPTH = 32;

    static final class Entry {
        final String id;
        final String name;
        final String mime;
        final boolean folder;
        final long modified;

        Entry(String id, String name, String mime, boolean folder, long modified) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.mime = mime == null ? "" : mime;
            this.folder = folder;
            this.modified = modified;
        }
    }

    static final class Listing {
        final List<Entry> entries;
        /** False while a provider is still loading, or when it reports an error next to what it has. */
        final boolean complete;
        Listing(List<Entry> entries, boolean complete) { this.entries = entries; this.complete = complete; }
    }

    /** The music folder as Android shows it. */
    interface Folder {
        String rootId();
        /** Everything directly inside. */
        Listing children(String id) throws IOException;
        String uri(String id);
        LibraryIndex.Song read(Entry entry, String uri, String folderPath);
        /** Whether this very file or folder can be found. */
        boolean exists(String uri);
        /** The screen was closed; what is read from now on cannot be trusted. */
        boolean cancelled();
    }

    static final class Result {
        final List<LibraryIndex.Song> songs = new ArrayList<>();
        /** Addresses of songs whose files certainly do not exist any more. */
        final List<String> gone = new ArrayList<>();
        /** Whether every file was seen. */
        boolean complete;
    }

    private final Folder folder;
    private final Map<String, LibraryIndex.Song> known;
    private final Map<String, LibraryIndex.Song> found = new LinkedHashMap<>();
    private boolean complete = true;

    private LibraryScan(Folder folder, Map<String, LibraryIndex.Song> known) {
        this.folder = folder;
        this.known = known;
    }

    /** @param known the songs of this folder in the library so far, by address */
    static Result run(Folder folder, Map<String, LibraryIndex.Song> known) {
        LibraryScan scan = new LibraryScan(folder, known);
        String root = folder.rootId();
        scan.walk(root, 0, "");
        Result result = new Result();
        result.songs.addAll(scan.found.values());
        if (!scan.complete || folder.cancelled()) return result;
        result.complete = true;
        List<String> gone = new ArrayList<>();
        for (String uri : known.keySet()) {
            // Android lists a folder it cannot read as empty, so ask for each missing file once more.
            if (!scan.found.containsKey(uri) && !folder.exists(uri)) gone.add(uri);
        }
        // Last, because access may have been lost while asking, and then every file seems to be missing.
        if (!gone.isEmpty() && folder.exists(folder.uri(root)) && !folder.cancelled()) result.gone.addAll(gone);
        return result;
    }

    private void walk(String id, int depth, String path) {
        if (depth > MAX_DEPTH) { complete = false; return; }
        Listing listing;
        try { listing = folder.children(id); }
        catch (IOException | RuntimeException unreadable) {
            // Some providers deny single folders; go on with the others.
            complete = false;
            return;
        }
        if (!listing.complete) complete = false;
        for (Entry entry : listing.entries) {
            if (found.size() >= MAX_SONGS || folder.cancelled()) { complete = false; return; }
            if (entry.folder) walk(entry.id, depth + 1, path.isEmpty() ? entry.name : path + "/" + entry.name);
            else if (isAudio(entry)) {
                String uri = folder.uri(entry.id);
                LibraryIndex.Song before = known.get(uri);
                boolean same = before != null && before.modified == entry.modified && before.name.equals(entry.name);
                LibraryIndex.Song song = same ? before : folder.read(entry, uri, path);
                // From before the library knew these. Nothing else is taken over: what it shows already may be better.
                if (same && (before.track < 0 || before.length < 0)) {
                    LibraryIndex.Song again = folder.read(entry, uri, path);
                    song = before.onTrack(before.track < 0 ? Math.max(0, again.track) : before.track).lasting(Math.max(0, again.length));
                }
                // An interrupted read gives a song without its tags, which would then be remembered.
                if (folder.cancelled()) { complete = false; return; }
                found.put(uri, song);
            }
        }
    }

    private static boolean isAudio(Entry entry) {
        return entry.mime.startsWith("audio/") || entry.name.matches("(?i).+\\.(mp3|m4a|flac|wav|ogg|opus|aac|wma)$");
    }
}

package com.musicdesk.android;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Which folders of the phone belong in the library, when Android's own list of audio files is used.
 * Paths look like "primary:Download/Music": the storage, then the folder. The same path can be worked
 * out for songs of a folder picked by hand, so one file never shows up twice. No Android APIs, so
 * JUnit can test it.
 */
final class PhoneFolders {
    /** One audio file as Android lists it. The path includes the file name. */
    static final class Audio {
        final LibraryIndex.Song song;
        final boolean music;
        Audio(LibraryIndex.Song song, boolean music) { this.song = song; this.music = music; }
    }

    static final class Folder {
        final String path;
        int songs;
        /** Files that are not counted as songs, because they are shorter than the user wants to see. */
        int brief;
        boolean music;
        Folder(String path) { this.path = path; }
    }

    private final Map<String, Boolean> choices = new HashMap<>();

    Map<String, Boolean> choices() { return new HashMap<>(choices); }

    void choose(Map<String, Boolean> chosen) {
        for (Map.Entry<String, Boolean> choice : chosen.entrySet()) choices.put(key(choice.getKey()), choice.getValue());
    }

    void replace(Map<String, Boolean> all) { choices.clear(); choose(all); }

    boolean isChosen(String folder) { return choices.containsKey(key(folder)); }

    /** Also true for a folder made later inside a hidden one, unless the user has chosen to show it. */
    boolean hides(String folder) {
        String path = key(folder);
        Boolean own = choices.get(path);
        if (own != null) return !own;
        for (String above = parent(path); above != null; above = parent(above)) {
            Boolean choice = choices.get(above);
            if (choice != null) return !choice;
        }
        return false;
    }

    boolean shows(Folder folder) {
        Boolean own = choices.get(key(folder.path));
        return own != null ? own : !hides(folder.path) && looksLikeMusic(folder);
    }

    static List<Folder> group(Collection<Audio> files) { return group(files, 0); }

    /** @param shortest in milliseconds */
    static List<Folder> group(Collection<Audio> files, long shortest) {
        Map<String, Folder> folders = new LinkedHashMap<>();
        for (Audio file : files) {
            String path = folderOf(file.song.path);
            Folder folder = folders.computeIfAbsent(key(path), same -> new Folder(path));
            if (file.song.isShorter(shortest)) folder.brief++;
            else folder.songs++;
            folder.music |= file.music;
        }
        return new ArrayList<>(folders.values());
    }

    /** What lies directly in one folder. */
    static List<LibraryIndex.Song> songsIn(String folder, Collection<Audio> files) {
        List<LibraryIndex.Song> songs = new ArrayList<>();
        for (Audio file : files) if (key(folderOf(file.song.path)).equals(key(folder))) songs.add(file.song);
        return songs;
    }

    /** Recordings, ringtones and what chat apps save. Only a first guess; the user decides. */
    static boolean looksLikeMusic(Folder folder) {
        if (!folder.music) return false;
        String path = key(folder.path);
        String inside = path.substring(path.indexOf(':') + 1);
        if (inside.startsWith("android/") || path.contains("whatsapp")) return false;
        for (String name : inside.split("/")) {
            // "Sounds" is where the recorder of Huawei and Honor phones saves.
            if (name.matches("sounds|ringtones?|notifications|alarms|calls?|voice ?notes?|voice ?memos?")
                    || name.contains("recording") || name.contains("recorder") || name.contains("callrecord")
                    || name.contains("录音") || name.contains("铃声")) return false;
        }
        return true;
    }

    /**
     * Known songs whose files do not exist any more. An empty list, or a card that is not in the phone,
     * says nothing about the songs: Android may still be building its list.
     */
    static List<String> gone(Collection<LibraryIndex.Song> known, Collection<Audio> files) {
        Set<String> found = new HashSet<>(), storages = new HashSet<>();
        for (Audio file : files) {
            found.add(file.song.uri);
            storages.add(storageOf(file.song.path));
        }
        List<String> gone = new ArrayList<>();
        for (LibraryIndex.Song song : known) {
            if (!found.contains(song.uri) && storages.contains(storageOf(song.path))) gone.add(song.uri);
        }
        return gone;
    }

    // ---- Paths ----

    /** From "/storage/emulated/0/Music/a.mp3"; empty for a place this app does not know. */
    static String pathOfFile(String file) {
        if (file == null) return "";
        String inside = file.replaceFirst("^/storage/emulated/\\d+/", "primary:");
        return inside.equals(file) ? file.replaceFirst("^/storage/([^/]+)/", "$1:").replaceFirst("^/.*", "") : inside;
    }

    /** The file behind a song of a folder picked by hand; empty when its address does not tell. */
    static String pathOfDocument(String uri) {
        int id = uri.lastIndexOf("/document/");
        if (id < 0) return "";
        String document;
        try { document = URLDecoder.decode(uri.substring(id + 10).replace("+", "%2B"), StandardCharsets.UTF_8.name()); }
        catch (java.io.UnsupportedEncodingException | IllegalArgumentException unusual) { return ""; }
        if (uri.startsWith("content://com.android.externalstorage.documents/")) return document;
        return document.startsWith("raw:/") ? pathOfFile(document.substring(4)) : "";
    }

    static String folderOf(String path) {
        int end = path.lastIndexOf('/');
        return end >= 0 ? path.substring(0, end) : path.substring(0, path.indexOf(':') + 1);
    }

    /** Whether a file is somewhere inside a folder, both written like "primary:Music/Album". */
    static boolean inside(String folder, String path) {
        String start = key(folder);
        if (start.isEmpty() || path.isEmpty()) return false;
        return key(path).startsWith(start.endsWith(":") ? start : start + "/");
    }

    /** Phone storage does not tell upper from lower case. */
    static String key(String path) { return path.toLowerCase(Locale.ROOT); }

    private static String storageOf(String path) { return key(path.substring(0, Math.max(0, path.indexOf(':')))); }

    /** Null at the top: hiding loose files there must not hide every folder made later. */
    private static String parent(String path) {
        int end = path.lastIndexOf('/');
        return end < 0 ? null : path.substring(0, end);
    }
}

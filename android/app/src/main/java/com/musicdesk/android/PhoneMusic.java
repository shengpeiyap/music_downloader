package com.musicdesk.android;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio.Media;
import java.util.ArrayList;
import java.util.List;

/** Android's own list of the audio files on the phone. Reading it takes no scan and opens no file. */
final class PhoneMusic {
    static final Uri SONGS = Media.EXTERNAL_CONTENT_URI;
    static final String PREFIX = SONGS + "/";

    private PhoneMusic() { }

    static String permission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    static boolean allowed(Context context) {
        return context.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED;
    }

    /** Null when the list cannot be read, which is not the same as an empty phone. */
    @SuppressWarnings("deprecation")  // DATA is only read for the path; the files are opened by their address
    static List<PhoneFolders.Audio> list(Context context) {
        String[] columns = {Media._ID, Media.DATA, Media.DISPLAY_NAME, Media.DATE_MODIFIED, Media.TITLE, Media.ARTIST, Media.ALBUM, Media.IS_MUSIC, Media.TRACK, Media.DURATION};
        if (!allowed(context)) return null;
        try (Cursor row = context.getContentResolver().query(SONGS, columns, null, null, Media.DATA)) {
            if (row == null) return null;
            List<PhoneFolders.Audio> files = new ArrayList<>();
            while (row.moveToNext()) {
                String path = PhoneFolders.pathOfFile(row.getString(1));
                if (path.isEmpty()) continue;
                String name = text(row.getString(2), path.substring(Math.max(path.lastIndexOf('/'), path.indexOf(':')) + 1));
                String folder = PhoneFolders.folderOf(path);
                files.add(new PhoneFolders.Audio(new LibraryIndex.Song(ContentUris.withAppendedId(SONGS, row.getLong(0)).toString(),
                        name, folder.substring(folder.indexOf(':') + 1), row.getLong(3),
                        text(row.getString(4), name.replaceFirst("(?i)\\.[^.]+$", "")), text(row.getString(5), "未知歌手"),
                        text(row.getString(6), "未知专辑"), path).onTrack(Math.max(0, row.getInt(8))).lasting(Math.max(0, row.getLong(9))), row.getInt(7) != 0));
            }
            return files;
        } catch (RuntimeException unavailable) { return null; }
    }

    private static String text(String value, String fallback) {
        return value == null || value.trim().isEmpty() || MediaStore.UNKNOWN_STRING.equals(value) ? fallback : value;
    }
}

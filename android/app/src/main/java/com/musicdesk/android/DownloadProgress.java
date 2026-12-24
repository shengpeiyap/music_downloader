package com.musicdesk.android;

/** Called from Python while a song downloads. Public so Chaquopy can reach it by reflection. */
public interface DownloadProgress {
    /** @param percent 0-100, or -1 when the size is unknown. Returns false when the user cancelled. */
    boolean report(int percent);
}

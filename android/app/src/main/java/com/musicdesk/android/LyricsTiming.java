package com.musicdesk.android;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * How much earlier or later than written the lyrics of a song are shown, in milliseconds; the file is never changed.
 * Free of Android classes, for JUnit.
 */
final class LyricsTiming {
    static final int STEP_MS = 500, MOST_MS = 30_000;

    private final Map<String, Integer> shifts = new HashMap<>();

    /**
     * A shift belongs to one file with exactly these lyrics: the same words may come sooner in another recording,
     * and lyrics that were corrected in the file must not be moved a second time.
     *
     * @param path as in PhoneFolders, the same whether the song comes from a chosen folder or the phone's list; may be empty
     */
    static String key(String uri, String path, String text) {
        String file = path.isEmpty() ? uri : PhoneFolders.key(path);
        return UUID.nameUUIDFromBytes((file + "\n" + text).getBytes(StandardCharsets.UTF_8)).toString();
    }

    static int moved(int shift, int by) { return Math.max(-MOST_MS, Math.min(MOST_MS, shift + by)); }

    int of(String key) {
        Integer shift = shifts.get(key);
        return shift == null ? 0 : shift;
    }

    void set(String key, int shift) {
        if (shift == 0) shifts.remove(key);
        else shifts.put(key, moved(shift, 0));
    }

    Map<String, Integer> all() { return new HashMap<>(shifts); }

    LyricsTiming copy() {
        LyricsTiming copy = new LyricsTiming();
        copy.shifts.putAll(shifts);
        return copy;
    }
}

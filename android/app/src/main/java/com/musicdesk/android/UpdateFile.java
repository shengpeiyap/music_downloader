package com.musicdesk.android;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app package of a release: which one is acceptable, and that what arrived is exactly what GitHub
 * lists. No Android APIs, so JUnit can test it.
 */
final class UpdateFile {
    interface Progress {
        /** @return false to stop the download */
        boolean report(int percent);
    }

    /** What went wrong, as a text that can be shown in the language of the app. */
    static final class Problem extends IOException {
        final int text;
        final Object[] values;
        Problem(int text, Object... values) { this.text = text; this.values = values; }
    }

    /**
     * The project is to be renamed to MusicDesk. GitHub sends questions for the old name on, but answers
     * with addresses that have the new one, so an app that knows only the old name could not update.
     */
    private static final String[] DOWNLOADS = {
            "https://github.com/shengpeiyap/music_downloader/releases/download/",
            "https://github.com/shengpeiyap/MusicDesk/releases/download/"};
    private static final long MAX_SIZE = 500L * 1024 * 1024;

    final String url;
    final long size;
    private final String sha256;

    private UpdateFile(String url, long size, String sha256) {
        this.url = url;
        this.size = size;
        this.sha256 = sha256;
    }

    /** Null for everything that is not an app package of this project with a checksum. */
    static UpdateFile of(String name, String url, long size, String digest) {
        if (name == null || url == null || digest == null) return null;
        if (!name.endsWith(".apk") || !fromThisProject(url) || url.contains("..")) return null;
        if (size <= 0 || size > MAX_SIZE || !digest.matches("sha256:[0-9a-fA-F]{64}")) return null;
        return new UpdateFile(url, size, digest.substring(7).toLowerCase(Locale.ROOT));
    }

    private static boolean fromThisProject(String url) {
        for (String downloads : DOWNLOADS) if (url.startsWith(downloads)) return true;
        return false;
    }

    /** Compares "v0.5.0" with "0.4.1-debug" by their numbers. False when one of them has none. */
    static boolean newer(String offered, String installed) {
        List<Integer> a = numbers(offered), b = numbers(installed);
        if (a.isEmpty() || b.isEmpty()) return false;
        for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
            int difference = (i < a.size() ? a.get(i) : 0) - (i < b.size() ? b.get(i) : 0);
            if (difference != 0) return difference > 0;
        }
        return false;
    }

    private static List<Integer> numbers(String version) {
        List<Integer> numbers = new ArrayList<>();
        Matcher digits = Pattern.compile("(?:^|[.+-])(\\d{1,9})").matcher(version.replaceFirst("^[^0-9]*", ""));
        while (digits.find()) numbers.add(Integer.parseInt(digits.group(1)));
        return numbers;
    }

    /** GitHub sends downloads on to its file servers; nobody else may take over. */
    static boolean trusted(String address) {
        URI uri;
        try { uri = URI.create(address); } catch (IllegalArgumentException invalid) { return false; }
        String host = uri.getHost();
        return "https".equals(uri.getScheme()) && host != null
                && (host.equals("github.com") || host.endsWith(".githubusercontent.com"));
    }

    boolean matches(File file) {
        if (file.length() != size) return false;
        try (InputStream input = new FileInputStream(file)) { return copy(input, null, null); }
        catch (IOException unreadable) { return false; }
    }

    /** Leaves a file at {@code target} only when it is complete and right. Returns false when stopped. */
    boolean save(InputStream input, File target, Progress progress) throws IOException {
        File part = new File(target.getPath() + ".part");
        try {
            try (OutputStream output = new FileOutputStream(part)) {
                if (!copy(input, output, progress)) {
                    if (progress.report(100)) throw new Problem(R.string.update_different);
                    return false;
                }
            }
            if (!part.renameTo(target)) throw new Problem(R.string.update_not_kept);
            return true;
        } finally { part.delete(); }
    }

    private boolean copy(InputStream input, OutputStream output, Progress progress) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        byte[] buffer = new byte[65536];
        long done = 0;
        for (int count; (count = input.read(buffer)) != -1; ) {
            done += count;
            if (done > size) return false;
            digest.update(buffer, 0, count);
            if (output != null) output.write(buffer, 0, count);
            if (progress != null && !progress.report((int) (done * 100 / size))) return false;
        }
        StringBuilder found = new StringBuilder();
        for (byte value : digest.digest()) found.append(String.format(Locale.ROOT, "%02x", value));
        return done == size && found.toString().equals(sha256);
    }
}

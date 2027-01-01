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
import java.util.Locale;

/**
 * The app package of a release: which one is acceptable, and that what arrived is exactly what GitHub
 * lists. No Android APIs, so JUnit can test it.
 */
final class UpdateFile {
    interface Progress {
        /** @return false to stop the download */
        boolean report(int percent);
    }

    private static final String DOWNLOADS = "https://github.com/shengpeiyap/music_downloader/releases/download/";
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
        if (!name.endsWith(".apk") || !url.startsWith(DOWNLOADS) || url.contains("..")) return null;
        if (size <= 0 || size > MAX_SIZE || !digest.matches("sha256:[0-9a-fA-F]{64}")) return null;
        return new UpdateFile(url, size, digest.substring(7).toLowerCase(Locale.ROOT));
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
                    if (progress.report(100)) throw new IOException("下载的安装包和发布的不一致，已删除。");
                    return false;
                }
            }
            if (!part.renameTo(target)) throw new IOException("无法保存安装包。");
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

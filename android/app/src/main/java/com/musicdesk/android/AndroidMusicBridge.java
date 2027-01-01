package com.musicdesk.android;

import android.app.NotificationManager;
import android.content.Intent;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.UUID;
import java.util.Set;

/**
 * The JavaScript bridge exposed to the WebView as window.AndroidMusic. Split out of
 * MainActivity (docs/architecture-plan.md phase 3) so the Activity only handles WebView
 * lifecycle and wiring; this class holds every {@code @JavascriptInterface} entry point.
 *
 * Delegates back to {@code host} for state shared with the Activity (the WebView, executors,
 * the selected-file cache, download/queue state) and for the handful of helper methods also
 * used from {@code onActivityResult} (folder scanning, save-to-document, notify* callbacks).
 */
final class AndroidMusicBridge {
    private final MainActivity host;

    AndroidMusicBridge(MainActivity host) {
        this.host = host;
    }

    @JavascriptInterface
    public String readLocalTags(String audioName) {
        Uri sourceUri;
        synchronized (host.selectedDocumentUris) { sourceUri = host.selectedDocumentUris.get(audioName); }
        if (sourceUri == null) return "请重新选择音频文件后读取标签。";
        host.nativeDownloadExecutor.execute(() -> {
            File temp = new File(host.getCacheDir(), "musicdesk-tag-read-" + UUID.randomUUID() + NativeTools.extensionOf(audioName));
            try {
                copyContentToFile(sourceUri, temp);
                String tags = NativeTools.downloader(host)
                        .callAttr("read_local_audio_tags", temp.getAbsolutePath()).toString();
                String artwork = host.readArtwork(sourceUri);
                host.runOnUiThread(() -> host.notifyLocalTagsComplete("", tags, artwork, audioName));
            } catch (Throwable failure) {
                String message = failure.getMessage() == null ? "读取音频标签失败。" : failure.getMessage();
                host.runOnUiThread(() -> host.notifyLocalTagsComplete(message, "{}", "", audioName));
            } finally { temp.delete(); }
        });
        return "";
    }

    @JavascriptInterface
    public String packageAudio(String audioName, String coverName, String coverDataUrl, String metadataJson,
                               String outputName, String outputFormat, double trimStart, double trimEnd) {
        Uri sourceUri;
        Uri coverUri;
        synchronized (host.selectedDocumentUris) {
            sourceUri = host.selectedDocumentUris.get(audioName);
            coverUri = coverName == null || coverName.isEmpty() ? null : host.selectedDocumentUris.get(coverName);
        }
        if (sourceUri == null) return "请重新选择要封装的音频文件。";
        host.nativeDownloadExecutor.execute(() -> {
            File work = new File(host.getCacheDir(), "musicdesk-package-" + UUID.randomUUID());
            File input = new File(work, host.safeDownloadFilename(audioName));
            File converted = null;
            File cover = null;
            File output = null;
            try {
                if (!work.mkdirs()) throw new IOException("无法创建临时目录");
                copyContentToFile(sourceUri, input);
                String sourceExt = NativeTools.extensionOf(audioName);
                String sourceFormat = sourceExt.startsWith(".") ? sourceExt.substring(1) : sourceExt;
                boolean needsTrim = trimStart > 0.01 || trimEnd > trimStart + 0.05;
                boolean needsTranscode = !sourceFormat.equalsIgnoreCase(outputFormat) || needsTrim;
                if (coverUri != null) {
                    cover = new File(work, "cover" + NativeTools.extensionOf(coverName));
                    copyContentToFile(coverUri, cover);
                } else if (coverDataUrl != null && coverDataUrl.startsWith("data:") && coverDataUrl.contains(",")) {
                    String mime = coverDataUrl.substring(5, coverDataUrl.indexOf(';')).toLowerCase();
                    String encoded = coverDataUrl.substring(coverDataUrl.indexOf(',') + 1);
                    cover = new File(work, mime.equals("image/png") ? "cover.png" : "cover.jpg");
                    try (FileOutputStream stream = new FileOutputStream(cover)) {
                        stream.write(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT));
                    }
                }
                String ext = sourceExt.isEmpty() ? ".audio" : sourceExt;
                // The result lives in its own folder: when the exported name equals the source name
                // (same format, same title) input and output must not be the same file.
                File outDir = new File(work, "out");
                if (!outDir.mkdirs()) throw new IOException("无法创建临时目录");
                output = new File(outDir, host.safeDownloadFilename(outputName));
                String requestedExt = "." + outputFormat.toLowerCase();
                if (!output.getName().toLowerCase().endsWith(requestedExt)) {
                    output = new File(outDir, host.safeDownloadFilename(outputName) + requestedExt);
                }
                File tagSource = input;
                if (needsTranscode) {
                    converted = new File(work, "converted" + requestedExt);
                    NativeTools.transcodeAudio(input, converted, outputFormat, trimStart, needsTrim ? trimEnd : 0);
                    tagSource = converted;
                }
                NativeTools.downloader(host).callAttr("package_audio_file",
                        tagSource.getAbsolutePath(), output.getAbsolutePath(), metadataJson == null ? "{}" : metadataJson,
                        cover == null ? "" : cover.getAbsolutePath());
                File packaged = output;
                host.runOnUiThread(() -> host.saveCustomOutput(packaged));
            } catch (Throwable failure) {
                if (output != null) output.delete();
                String message = failure.getMessage() == null ? "本机封装失败。" : failure.getMessage();
                host.runOnUiThread(() -> host.notifyCustomPackageComplete(message, ""));
            } finally {
                input.delete();
                if (converted != null) converted.delete();
                if (cover != null) cover.delete();
                work.delete();
            }
        });
        return "";
    }

    @JavascriptInterface
    public String convertAudio(String audioName, String outputFormat) {
        Uri sourceUri;
        synchronized (host.selectedDocumentUris) { sourceUri = host.selectedDocumentUris.get(audioName); }
        if (sourceUri == null) return "请重新选择要转换的音频文件。";
        if (!isSupportedAudioFormat(outputFormat)) return "不支持的导出格式。";
        Uri selectedUri = sourceUri;
        host.nativeDownloadExecutor.execute(() -> {
            File work = new File(host.getCacheDir(), "musicdesk-convert-" + UUID.randomUUID());
            File input = new File(work, host.safeDownloadFilename(audioName));
            File output = null;
            try {
                if (!work.mkdirs()) throw new IOException("无法创建临时目录");
                copyContentToFile(selectedUri, input);
                String base = audioName == null ? "converted" : audioName.replaceFirst("(?i)\\.[^.]+$", "");
                File outDir = new File(work, "out");
                if (!outDir.mkdirs()) throw new IOException("无法创建临时目录");
                output = new File(outDir, host.safeDownloadFilename(base + "." + outputFormat.toLowerCase()));
                NativeTools.transcodeAudio(input, output, outputFormat, 0, 0);
                File converted = output;
                host.runOnUiThread(() -> host.saveConversionOutput(converted));
            } catch (Throwable failure) {
                String message = failure.getMessage() == null ? "音频转换失败。" : failure.getMessage();
                if (output != null) output.delete();
                host.runOnUiThread(() -> host.notifyAndroidConvertComplete(message, ""));
            } finally {
                input.delete();
                work.delete();
            }
        });
        return "";
    }

    private boolean isSupportedAudioFormat(String format) {
        return "mp3".equalsIgnoreCase(format) || "m4a".equalsIgnoreCase(format)
                || "flac".equalsIgnoreCase(format) || "wav".equalsIgnoreCase(format)
                || "ogg".equalsIgnoreCase(format);
    }

    private void copyContentToFile(Uri uri, File destination) throws IOException {
        try (InputStream input = host.getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(destination)) {
            if (input == null) throw new IOException("无法读取选择的文件。");
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
    }

    @JavascriptInterface
    public String getAppVersion() {
        try { return host.getPackageManager().getPackageInfo(host.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { return "unknown"; }
    }

    @JavascriptInterface
    public String hasNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && host.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return "false";
        if (Build.VERSION.SDK_INT >= 24) {
            NotificationManager manager = host.getSystemService(NotificationManager.class);
            return manager != null && manager.areNotificationsEnabled() ? "true" : "false";
        }
        return "true";
    }

    @JavascriptInterface
    public void openNotificationSettings() {
        host.runOnUiThread(() -> {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, host.getPackageName());
            try { host.startActivity(intent); }
            catch (RuntimeException ignored) { openAppSettings(); }
        });
    }

    @JavascriptInterface
    public void openAppSettings() {
        host.runOnUiThread(() -> {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + host.getPackageName()));
            try { host.startActivity(intent); } catch (RuntimeException ignored) { }
        });
    }

    @JavascriptInterface
    public String getSavedFolders() {
        JSONArray folders = new JSONArray();
        LibraryStore library = LibraryStore.get(host);
        for (String value : library.savedFolders()) {
            String documentId = DocumentsContract.getTreeDocumentId(Uri.parse(value));
            String path = documentId == null ? "" : documentId.replaceFirst("^[^:]+:", "");
            JSONObject item = new JSONObject();
            try {
                item.put("uri", value);
                item.put("name", path.isEmpty() ? documentId : path);
                item.put("authorized", library.isReadable(value));
                folders.put(item);
            } catch (org.json.JSONException ignored) { }
        }
        return folders.toString();
    }

    @JavascriptInterface
    public String removeSavedFolder(String value) { return String.valueOf(LibraryStore.get(host).forgetFolder(value)); }

    @JavascriptInterface
    public String rescanSavedFolder(String value) {
        LibraryStore library = LibraryStore.get(host);
        if (!library.savedFolders().contains(value) || !library.isReadable(value)) return "false";
        host.scanFolderAsync(Uri.parse(value));
        return "true";
    }

    /** Keeps a song out of the library for good, until it is restored; the file itself is not touched. */
    @JavascriptInterface
    public String hideSong(String uri) { return String.valueOf(LibraryStore.get(host).hide(uri)); }

    @JavascriptInterface
    public String getHiddenSongs() { return LibraryStore.get(host).hidden().toString(); }

    /** The restored songs come back through onAndroidFolderPicked, like newly found ones. */
    @JavascriptInterface
    public String restoreHiddenSongs(String urisJson) {
        List<String> uris = new ArrayList<>();
        try {
            JSONArray values = new JSONArray(urisJson);
            for (int i = 0; i < values.length(); i++) uris.add(values.getString(i));
        } catch (org.json.JSONException invalid) { return "false"; }
        JSONArray songs = LibraryStore.get(host).unhide(uris);
        if (songs == null) return "false";
        if (songs.length() > 0) host.publishTrackChunks(songs, true);
        return "true";
    }

    /** Asks for the permission first if needed. Answered through window.onAndroidMusicFolders. */
    @JavascriptInterface
    public void findMusicFolders() {
        if (PhoneMusic.allowed(host)) host.publishPhoneFolders();
        else host.runOnUiThread(() -> host.requestPermissions(new String[]{PhoneMusic.permission()}, MainActivity.MUSIC_PERMISSION_REQUEST));
    }

    /** {@code choicesJson} maps each folder to true or false. The songs come through onAndroidFolderPicked. */
    @JavascriptInterface
    public String chooseMusicFolders(String choicesJson) {
        Map<String, Boolean> choices = new HashMap<>();
        try {
            JSONObject values = new JSONObject(choicesJson);
            for (Iterator<String> paths = values.keys(); paths.hasNext(); ) {
                String path = paths.next();
                choices.put(path, values.getBoolean(path));
            }
        } catch (org.json.JSONException invalid) { return "false"; }
        return usePhoneList(choices);
    }

    /** Songs of folders the user picked by hand stay. */
    @JavascriptInterface
    public String stopMusicScan() { return usePhoneList(null); }

    private String usePhoneList(Map<String, Boolean> choices) {
        LibraryStore library = LibraryStore.get(host);
        Set<String> shown = library.visibleAddresses();
        if (!library.choosePhoneFolders(choices)) return "false";
        host.folderExecutor.execute(() -> host.scanPhoneMusic(shown));
        return "true";
    }

    @JavascriptInterface
    public String getMusicScan() {
        return "{\"on\":" + LibraryStore.get(host).usesPhoneList() + ",\"allowed\":" + PhoneMusic.allowed(host) + "}";
    }

    @JavascriptInterface
    public void checkForUpdates() {
        host.updateExecutor.execute(() -> {
            JSONObject result = new JSONObject();
            HttpURLConnection connection = null;
            try {
                String current = getAppVersion();
                connection = (HttpURLConnection) new URL("https://api.github.com/repos/shengpeiyap/music_downloader/releases/latest").openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(7000);
                connection.setReadTimeout(7000);
                connection.setRequestProperty("Accept", "application/vnd.github+json");
                connection.setRequestProperty("User-Agent", "MusicDesk-Android/" + current);
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_OK) throw new IOException("GitHub 返回状态 " + status);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                try (InputStream input = connection.getInputStream()) {
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                }
                JSONObject release = new JSONObject(output.toString("UTF-8"));
                result.put("ok", true);
                result.put("current", current);
                result.put("latest", release.optString("tag_name", ""));
                result.put("url", release.optString("html_url", "https://github.com/shengpeiyap/music_downloader/releases"));
                result.put("notes", release.optString("body", ""));
            } catch (Exception error) {
                try { result.put("ok", false); result.put("error", error.getMessage() == null ? "无法连接 GitHub" : error.getMessage()); }
                catch (org.json.JSONException ignored) { }
            } finally {
                if (connection != null) connection.disconnect();
            }
            String payload = JSONObject.quote(result.toString());
            host.runOnUiThread(() -> { if (host.webView != null) host.webView.evaluateJavascript("window.onAndroidUpdateCheck && window.onAndroidUpdateCheck(" + payload + ")", null); });
        });
    }

    @JavascriptInterface
    public void openReleasePage(String value) {
        Uri uri = Uri.parse(value == null ? "" : value);
        if (!"https".equals(uri.getScheme()) || !"github.com".equals(uri.getHost())) return;
        host.runOnUiThread(() -> { try { host.startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (RuntimeException ignored) { } });
    }

    @JavascriptInterface
    public void pickFolder() {
        host.runOnUiThread(() -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            host.startActivityForResult(intent, MainActivity.FOLDER_CHOOSER_REQUEST);
        });
    }

    @JavascriptInterface
    public void restoreFolders() {
        LibraryStore library = LibraryStore.get(host);
        Set<String> saved = library.savedFolders();
        boolean phoneList = library.usesPhoneList();
        if (saved.isEmpty() && !phoneList) return;
        host.runOnUiThread(() -> {
            if (host.webView != null) host.webView.evaluateJavascript(
                    "document.getElementById('androidScopeNote').textContent='正在恢复上次的曲库…';document.getElementById('androidScopeNote').style.display='block'", null);
        });
        host.folderExecutor.execute(() -> {
            JSONArray cached = library.restore();
            if (cached.length() > 0) host.runOnUiThread(() -> host.publishTrackChunks(cached, true));
            JSONArray refreshed = new JSONArray();
            for (String value : saved) {
                LibraryStore.Changes changes = library.scan(Uri.parse(value));
                host.publishGoneSongs(changes.gone);
                for (int i = 0; i < changes.songs.length(); i++) refreshed.put(changes.songs.optJSONObject(i));
            }
            // With nothing to show at all, the page still has to learn that the search is over.
            if (refreshed.length() > 0 || cached.length() == 0) host.runOnUiThread(() -> host.publishTrackChunks(refreshed, true));
            if (phoneList) host.scanPhoneMusic(library.visibleAddresses());
        });
    }

    @JavascriptInterface
    public void updatePlayback(String payload) {
        try {
            JSONObject state = new JSONObject(payload);
            host.playbackActive = state.optBoolean("playing");
            host.musicNeedsNoPage = false;
            if (state.optBoolean("playing")) requestNotificationPermission();
            Intent intent = new Intent(host, MusicPlaybackService.class)
                    .setAction(MusicPlaybackService.ACTION_UPDATE)
                    .putExtra(MusicPlaybackService.EXTRA_TITLE, state.optString("title"))
                    .putExtra(MusicPlaybackService.EXTRA_ARTIST, state.optString("artist"))
                    .putExtra(MusicPlaybackService.EXTRA_ALBUM, state.optString("album"))
                    .putExtra(MusicPlaybackService.EXTRA_PLAYING, state.optBoolean("playing"))
                    .putExtra(MusicPlaybackService.EXTRA_POSITION, state.optDouble("position", 0))
                    .putExtra(MusicPlaybackService.EXTRA_DURATION, state.optDouble("duration", 0))
                    .putExtra(MusicPlaybackService.EXTRA_MODE, state.optString("mode", "sequential"))
                    .putExtra(MusicPlaybackService.EXTRA_ARTWORK, state.optString("artwork"));
            if (Build.VERSION.SDK_INT >= 26) host.startForegroundService(intent); else host.startService(intent);
        } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public void stopPlayback() {
        host.playbackActive = false;
        host.stopService(new Intent(host, MusicPlaybackService.class));
    }

    /** Favorites and other settings that the native interface needs too; see web/android_settings.js. */
    @JavascriptInterface
    public String getAppSettings() { return AppSettings.get(host).forPage(); }

    /** Returns false when it could not be saved; the page then keeps its own copy as the newer one. */
    @JavascriptInterface
    public boolean saveAppSetting(String key, String value) { return AppSettings.get(host).save(key, value); }

    @JavascriptInterface
    public boolean nativePlaybackEnabled() { return PlaybackStore.enabled(host); }

    /** The page has to be loaded again afterwards. */
    @JavascriptInterface
    public void setNativePlaybackEnabled(boolean enabled) { PlaybackStore.setEnabled(host, enabled); }

    @JavascriptInterface
    public void playQueue(String queue) {
        requestNotificationPermission();
        PlaybackStore.write(PlaybackStore.queueFile(host), queue);
        order(MusicPlaybackService.ACTION_PLAY_QUEUE, 0);
    }

    @JavascriptInterface
    public void updateQueue(String queue) {
        PlaybackStore.write(PlaybackStore.queueFile(host), queue);
        order(MusicPlaybackService.ACTION_RELOAD_QUEUE, 0);
    }

    @JavascriptInterface
    public void nativePlay(double seconds) { order(MusicPlaybackService.ACTION_NATIVE_PLAY, seconds); }

    @JavascriptInterface
    public void nativePause() { order(MusicPlaybackService.ACTION_NATIVE_PAUSE, 0); }

    @JavascriptInterface
    public void nativeSeek(double seconds) { order(MusicPlaybackService.ACTION_NATIVE_SEEK, seconds); }

    @JavascriptInterface
    public void nativeStop() { order(MusicPlaybackService.ACTION_NATIVE_STOP, 0); }

    @JavascriptInterface
    public void setNativeEqualizer(String settings) {
        PlaybackStore.write(PlaybackStore.equalizerFile(host), settings);
        if (host.musicNeedsNoPage) order(MusicPlaybackService.ACTION_RELOAD_EQUALIZER, 0);
    }

    /** @param rules {ringing, others}, each "play", "duck" or "pause" */
    @JavascriptInterface
    public void setInterruptionRules(String rules) {
        PlaybackStore.write(PlaybackStore.interruptionsFile(host), rules);
        if (host.musicNeedsNoPage) order(MusicPlaybackService.ACTION_RELOAD_INTERRUPTIONS, 0);
    }

    /** @param minutes 0 switches the timer off, -1 stops the music after the current song */
    @JavascriptInterface
    public void setSleepTimer(int minutes) { order(MusicPlaybackService.ACTION_SLEEP_TIMER, minutes * 60.0); }

    @JavascriptInterface
    public boolean hasCallPermission() { return CallWatcher.allowed(host); }

    /** Answered through window.onAndroidCallPermission. */
    @JavascriptInterface
    public void requestCallPermission() {
        host.runOnUiThread(() -> host.requestPermissions(
                new String[]{android.Manifest.permission.READ_PHONE_STATE}, MainActivity.CALL_PERMISSION_REQUEST));
    }

    /** Unsaved edits or a conversion live in the page, which then stays open behind the music. */
    @JavascriptInterface
    public void setPageNeeded(boolean needed) { host.pageNeeded = needed; }

    @JavascriptInterface
    public String nativePlaybackState() { return PlaybackStore.lastState(host); }

    private void order(String action, double seconds) {
        try {
            host.startService(new Intent(host, MusicPlaybackService.class).setAction(action)
                    .putExtra(MusicPlaybackService.EXTRA_POSITION, (long) (seconds * 1000)));
        } catch (IllegalStateException notInForeground) {
            // Android refuses to start the player from a hidden page; the next tap in the app will do it.
        }
    }

    /** Needs no permission, and is silent when the user has switched touch vibration off. */
    @JavascriptInterface
    public void longPressFeedback() {
        host.runOnUiThread(() -> {
            if (host.webView != null) host.webView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        });
    }

    @JavascriptInterface
    public void setQueueOpen(boolean open) {
        host.queueOpen = open;
    }

    /** The address of a song from the phone's list is only a number; its name tells the format. */
    private String displayName(Uri song) {
        try (Cursor row = host.getContentResolver().query(song, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            return row != null && row.moveToFirst() ? row.getString(0) : null;
        }
    }

    @JavascriptInterface
    public void loadAudio(String contentUri, int index) {
        host.audioExecutor.execute(() -> {
            String localUri = null;
            String artworkData = "";
            String error = "";
            File cached = null;
            try {
                Uri source = Uri.parse(contentUri);
                artworkData = host.readArtwork(source);
                String extension = ".audio";
                String path = contentUri.startsWith(PhoneMusic.PREFIX) ? displayName(source) : source.getLastPathSegment();
                if (path != null && path.matches("(?i).*\\.(mp3|m4a|flac|wav|ogg|opus|aac|wma)$")) {
                    extension = path.substring(path.lastIndexOf('.'));
                }
                File folder = new File(host.getCacheDir(), "musicdesk-audio");
                if (!folder.exists() && !folder.mkdirs()) throw new java.io.IOException("无法创建音频缓存目录");
                cached = new File(folder, host.cacheKey(contentUri) + extension);
                if (!cached.isFile() || cached.length() == 0) {
                    try (InputStream input = host.getContentResolver().openInputStream(source);
                         FileOutputStream output = new FileOutputStream(cached)) {
                        if (input == null) throw new java.io.IOException("无法读取所选音频");
                        byte[] buffer = new byte[64 * 1024];
                        int count;
                        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                    }
                }
                // Served over https with CORS so the Web Audio equalizer can process it.
                localUri = LocalMediaRoutes.urlFor(cached);
            } catch (Exception failure) {
                if (cached != null) cached.delete();
                error = failure.getMessage() == null ? "读取音频失败" : failure.getMessage();
            }
            final String resultUri = localUri;
            final String resultError = error;
            String script = "window.onAndroidAudioReady && window.onAndroidAudioReady(" + index + ","
                    + JSONObject.quote(contentUri) + "," + JSONObject.quote(resultUri == null ? "" : resultUri)
                    + "," + JSONObject.quote(resultError) + "," + JSONObject.quote(artworkData) + ")";
            host.runOnUiThread(() -> {
                if (host.webView != null) host.webView.evaluateJavascript(script, null);
            });
            if (cached != null && resultUri != null) {
                // Embedded lyrics are read after playback has been handed over, so a slow tag parse never delays audio.
                String lyrics = "";
                try {
                    lyrics = NativeTools.downloader(host)
                            .callAttr("read_local_lyrics", cached.getAbsolutePath()).toString();
                } catch (Throwable ignored) { }
                String lyricsScript = "window.onAndroidLyrics && window.onAndroidLyrics("
                        + JSONObject.quote(contentUri) + "," + JSONObject.quote(lyrics) + ")";
                host.runOnUiThread(() -> {
                    if (host.webView != null) host.webView.evaluateJavascript(lyricsScript, null);
                });
            }
        });
    }

    @JavascriptInterface
    public void loadArtwork(String contentUri) {
        if (contentUri == null || contentUri.isEmpty()) return;
        host.artworkExecutor.execute(() -> {
            String data = host.readArtworkThumbnail(contentUri);
            String script = "window.onAndroidArtwork && window.onAndroidArtwork("
                    + JSONObject.quote(contentUri) + "," + JSONObject.quote(data) + ")";
            host.runOnUiThread(() -> {
                if (host.webView != null) host.webView.evaluateJavascript(script, null);
            });
        });
    }

    @JavascriptInterface
    public void releaseAudio(String contentUri) {
        File folder = new File(host.getCacheDir(), "musicdesk-audio");
        File[] cachedFiles = folder.listFiles();
        if (cachedFiles == null) return;
        for (File file : cachedFiles) {
            if (file.getName().startsWith(host.cacheKey(contentUri))) file.delete();
        }
    }

    @JavascriptInterface
    public void createDownload(String filename, String mimeType) {
        host.runOnUiThread(() -> {
            if (host.downloadOutput != null) cancelDownload();
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            String contentType = mimeType == null ? "" : mimeType.split(";", 2)[0].trim();
            intent.setType(contentType.isEmpty() ? "application/octet-stream" : contentType);
            intent.putExtra(Intent.EXTRA_TITLE, host.safeDownloadFilename(filename));
            try {
                host.startActivityForResult(intent, MainActivity.DOWNLOAD_DESTINATION_REQUEST);
            } catch (RuntimeException error) {
                host.notifyDownloadReady("无法打开保存位置选择器。");
            }
        });
    }

    @JavascriptInterface
    public String lookupWithYtDlp(String source) {
        if (source == null || source.trim().isEmpty()) return "请输入 YouTube 分享链接或关键词。";
        host.nativeDownloadExecutor.execute(() -> {
            try {
                String result = NativeTools.downloader(host)
                        .callAttr("extract_metadata", source).toString();
                host.runOnUiThread(() -> host.notifyNativeMetadataComplete("", result));
            } catch (Throwable failure) {
                String message = failure.getMessage();
                if (message == null || message.trim().isEmpty()) message = "本机曲目搜索失败。";
                String error = message;
                host.runOnUiThread(() -> host.notifyNativeMetadataComplete(error, ""));
            }
        });
        return "";
    }

    @JavascriptInterface
    public String searchMusicBrainz(String query) {
        if (query == null || query.trim().isEmpty()) return "请输入歌曲名或“作者 - 标题”。";
        host.nativeDownloadExecutor.execute(() -> {
            try {
                String result = NativeTools.downloader(host)
                        .callAttr("search_musicbrainz", query).toString();
                host.runOnUiThread(() -> host.notifyNativeMetadataComplete("", result));
            } catch (Throwable failure) {
                String message = failure.getMessage();
                if (message == null || message.trim().isEmpty()) message = "MusicBrainz 曲目检索失败。";
                String error = message;
                host.runOnUiThread(() -> host.notifyNativeMetadataComplete(error, ""));
            }
        });
        return "";
    }

    @JavascriptInterface
    public String searchCandidates(String query) {
        if (query == null || query.trim().isEmpty()) return "请输入歌曲名或“作者 - 标题”。";
        host.nativeDownloadExecutor.execute(() -> {
            try {
                String result = NativeTools.downloader(host)
                        .callAttr("search_candidates", query).toString();
                host.runOnUiThread(() -> host.notifyNativeCandidatesComplete("", result));
            } catch (Throwable failure) {
                String message = failure.getMessage();
                if (message == null || message.trim().isEmpty()) message = "搜索其他匹配结果失败。";
                String error = message;
                host.runOnUiThread(() -> host.notifyNativeCandidatesComplete(error, ""));
            }
        });
        return "";
    }

    @JavascriptInterface
    public String lookupLyrics(String title, String artist) {
        if (title == null || title.trim().isEmpty()) return "请先读取歌曲信息。";
        host.nativeDownloadExecutor.execute(() -> {
            try {
                String result = NativeTools.downloader(host)
                        .callAttr("lookup_lyrics", title, artist == null ? "" : artist).toString();
                host.runOnUiThread(() -> host.notifyNativeLyricsComplete("", result));
            } catch (Throwable failure) {
                String message = failure.getMessage();
                if (message == null || message.trim().isEmpty()) message = "歌词检索失败。";
                String error = message;
                host.runOnUiThread(() -> host.notifyNativeLyricsComplete(error, ""));
            }
        });
        return "";
    }

    @JavascriptInterface
    public String downloadWithYtDlp(String source, String metadataJson) {
        if (source == null || source.trim().isEmpty()) return "没有可下载的曲目链接或搜索词。";
        String error = DownloadService.start(host, source, metadataJson);
        if (error.isEmpty()) requestNotificationPermission();
        return error;
    }

    @JavascriptInterface
    public void cancelNativeDownload() { DownloadService.cancel(host); }

    /** Called once the page has loaded: it may have to pick up a download an earlier screen started. */
    @JavascriptInterface
    public String getNativeDownloadState() {
        host.runOnUiThread(host::onPageReadyForDownloads);
        return host.nativeDownloadState();
    }

    @JavascriptInterface
    public String listPlaylist(String url) {
        if (url == null || url.trim().isEmpty()) return "请输入播放列表链接。";
        host.nativeDownloadExecutor.execute(() -> {
            String error = "";
            String result = "";
            try { result = NativeTools.downloader(host).callAttr("list_playlist", url).toString(); }
            catch (Throwable failure) {
                error = failure.getMessage() == null || failure.getMessage().trim().isEmpty() ? "读取播放列表失败。" : failure.getMessage();
            }
            String script = "window.onAndroidPlaylist && window.onAndroidPlaylist(" + JSONObject.quote(error) + "," + JSONObject.quote(result) + ")";
            host.runOnUiThread(() -> { if (host.webView != null) host.webView.evaluateJavascript(script, null); });
        });
        return "";
    }

    /** The folder playlist downloads go to, or "" when the user has to pick one. */
    @JavascriptInterface
    public String getBatchFolder() { return BatchFolder.name(host); }

    @JavascriptInterface
    public void pickBatchFolder() {
        host.runOnUiThread(() -> {
            try { host.startActivityForResult(BatchFolder.picker(), MainActivity.BATCH_FOLDER_REQUEST); }
            catch (RuntimeException failure) { host.notifyBatchFolder("无法打开文件夹选择器。"); }
        });
    }

    private static java.util.List<BatchQueue.Song> readSongs(String tracksJson) throws org.json.JSONException {
        JSONArray tracks = new JSONArray(tracksJson);
        java.util.List<BatchQueue.Song> songs = new java.util.ArrayList<>();
        for (int i = 0; i < tracks.length(); i++) {
            JSONObject track = tracks.getJSONObject(i);
            songs.add(new BatchQueue.Song(track.optString("source"), track.optString("id"),
                    track.optString("title"), track.optString("artist"), track.optInt("duration")));
        }
        return songs;
    }

    /** Which songs of a list are in the save folder already; answers through onAndroidSavedSongs(error, indexes). */
    @JavascriptInterface
    public void findSavedSongs(String tracksJson) {
        host.nativeDownloadExecutor.execute(() -> {
            String result = "[]";
            try {
                result = new JSONArray(SavedSongs.find(readSongs(tracksJson),
                        DownloadService.savedSongs(host).getAll(), BatchFolder.files(host))).toString();
            } catch (org.json.JSONException | RuntimeException unreadable) {
                // Only a convenience: without it every song simply stays selected.
            }
            String script = "window.onAndroidSavedSongs && window.onAndroidSavedSongs(''," + result + ")";
            host.runOnUiThread(() -> { if (host.webView != null) host.webView.evaluateJavascript(script, null); });
        });
    }

    @JavascriptInterface
    public String startBatchDownload(String title, String tracksJson) {
        String folder = BatchFolder.name(host);
        if (folder.isEmpty()) return "请先选择保存文件夹。";
        String error;
        try {
            error = DownloadService.startBatch(host, new BatchQueue(title, folder, readSongs(tracksJson)));
        } catch (org.json.JSONException invalid) {
            return "无法开始批量下载。";
        } catch (IllegalArgumentException invalid) {
            return invalid.getMessage();
        }
        if (error.isEmpty()) requestNotificationPermission();
        return error;
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && host.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            host.runOnUiThread(() -> host.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, MainActivity.NOTIFICATION_PERMISSION_REQUEST));
        }
    }

    @JavascriptInterface
    public synchronized String writeDownloadChunk(String base64Data) {
        if (host.downloadOutput == null) return "保存目标已关闭。";
        try {
            byte[] bytes = android.util.Base64.decode(base64Data, android.util.Base64.DEFAULT);
            host.downloadOutput.write(bytes);
            return "";
        } catch (IOException | IllegalArgumentException error) {
            return "写入下载文件失败：" + error.getMessage();
        }
    }

    @JavascriptInterface
    public synchronized String finishDownload() {
        try {
            if (host.downloadOutput != null) host.downloadOutput.close();
            host.downloadOutput = null;
            host.downloadUri = null;
            host.runOnUiThread(() -> Toast.makeText(host, "文件已保存", Toast.LENGTH_SHORT).show());
            return "";
        } catch (IOException error) {
            cancelDownload();
            host.runOnUiThread(() -> Toast.makeText(host, "保存文件失败", Toast.LENGTH_LONG).show());
            return "保存文件失败：" + error.getMessage();
        }
    }

    @JavascriptInterface
    public synchronized void cancelDownload() {
        try {
            if (host.downloadOutput != null) host.downloadOutput.close();
        } catch (IOException ignored) {
            // The canceled or failed download is already unusable.
        }
        host.downloadOutput = null;
        if (host.downloadUri != null) {
            try { DocumentsContract.deleteDocument(host.getContentResolver(), host.downloadUri); }
            catch (Exception ignored) { /* Some document providers do not support deletion. */ }
            host.downloadUri = null;
        }
    }
}

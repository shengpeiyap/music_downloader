package com.musicdesk.android;

import android.app.Activity;
import android.app.NotificationManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.Handler;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.widget.Toast;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.ReturnCode;
import android.graphics.Bitmap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.UUID;
import java.util.HashMap;
import java.util.Map;

public final class MainActivity extends Activity {
    private static final int FILE_CHOOSER_REQUEST = 4102;
    static final int FOLDER_CHOOSER_REQUEST = 4103;
    static final int DOWNLOAD_DESTINATION_REQUEST = 4104;
    static final String PREFS_NAME = "musicdesk-library";
    static final int NOTIFICATION_PERMISSION_REQUEST = 4105;
    private static final int CUSTOM_OUTPUT_REQUEST = 4106;
    private static final int CONVERT_OUTPUT_REQUEST = 4107;
    private static final int NATIVE_DOWNLOAD_REQUEST = 4108;
    static final int BATCH_FOLDER_REQUEST = 4109;
    static final int CALL_PERMISSION_REQUEST = 4110;
    static final int MUSIC_PERMISSION_REQUEST = 4111;
    static final int DELETE_SONG_REQUEST = 4112;
    static final int DELETE_FOLDER_REQUEST = 4113;

    WebView webView;
    private ValueCallback<Uri[]> fileSelectionCallback;
    OutputStream downloadOutput;
    Uri downloadUri;
    private File pendingCustomOutput;
    private File pendingConversionOutput;
    private boolean pageReadyForDownloads;
    private boolean resumed;
    volatile boolean queueOpen;
    final ExecutorService folderExecutor = Executors.newSingleThreadExecutor();
    final ExecutorService audioExecutor = Executors.newSingleThreadExecutor();
    final ExecutorService artworkExecutor = Executors.newSingleThreadExecutor();
    final ExecutorService updateExecutor = Executors.newSingleThreadExecutor();
    final ExecutorService nativeDownloadExecutor = Executors.newSingleThreadExecutor();
    final Map<String, Uri> selectedDocumentUris = new HashMap<>();
    private boolean mediaReceiverRegistered;
    /** Null while the page is the whole interface. The page is then only created when it is needed. */
    private NativeShell shell;
    private boolean refreshingLibrary;
    /** Long enough to look something up in another app without the page having to load again. */
    private static final long CLOSE_PAGE_AFTER_MS = 20_000L;
    private final Handler closePageHandler = new Handler(Looper.getMainLooper());
    private boolean waitingForResult;
    volatile boolean playbackActive;
    /** The music comes from the player's own process, so this screen may go without ending it. */
    volatile boolean musicNeedsNoPage;
    volatile boolean pageNeeded;
    private static int openScreens;
    private static final String SAVED_PLACE = "native-interface-place";
    private final BroadcastReceiver mediaCommandReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (MusicPlaybackService.ACTION_STATE.equals(intent.getAction())) {
                showPlaybackState(intent.getStringExtra(MusicPlaybackService.EXTRA_STATE));
                return;
            }
            String command = intent.getStringExtra(MusicPlaybackService.EXTRA_COMMAND);
            if (webView != null && command != null) {
                long position = intent.getLongExtra(MusicPlaybackService.EXTRA_POSITION, -1);
                webView.evaluateJavascript("window.onAndroidMediaCommand && window.onAndroidMediaCommand(" + JSONObject.quote(command) + "," + position + ")", null);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        openScreens++;
        boolean nativeInterface = NativeShell.enabled(this) && NativeShell.opening(this);
        // Opened while a song plays: the player only reports again when something changes.
        playbackActive = PlaybackStore.enabled(this) && PlaybackStore.lastState(this).contains("\"playing\":true");
        musicNeedsNoPage = nativeInterface || playbackActive;
        getWindow().setStatusBarColor(Color.rgb(12, 15, 13));
        getWindow().setNavigationBarColor(Color.rgb(12, 15, 13));

        if (savedInstanceState == null) DownloadService.tracker(this).offerAgain();
        if (nativeInterface) {
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            shell = new NativeShell(this);
            setContentView(shell.view());
            refreshLibrary(true);
            Bundle place = savedInstanceState == null ? null : savedInstanceState.getBundle(SAVED_PLACE);
            if (place != null) shell.restore(place);
            // By then it has been drawn once. Leaving the app before that is no failure either.
            new Handler(Looper.getMainLooper()).postDelayed(() -> NativeShell.opened(getApplicationContext()), 1000);
        } else setContentView(createPage());
        IntentFilter mediaFilter = new IntentFilter(MusicPlaybackService.ACTION_MEDIA_COMMAND);
        mediaFilter.addAction(MusicPlaybackService.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(mediaCommandReceiver, mediaFilter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(mediaCommandReceiver, mediaFilter);
        mediaReceiverRegistered = true;
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (shell != null) state.putBundle(SAVED_PLACE, shell.save());
    }

    WebView createPage() {
        webView = new WebView(this);
        webView.setBackgroundColor(Color.rgb(12, 15, 13));
        webView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings settings = webView.getSettings();
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUserAgentString(settings.getUserAgentString() + " MusicDeskAndroid/" + BuildConfig.VERSION_NAME);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (!LocalMediaRoutes.matches(uri.getScheme(), uri.getHost(), uri.getPath())) return null;
                return serveCachedAudio(request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("file".equals(uri.getScheme())
                        && uri.getPath() != null
                        && uri.getPath().startsWith("/android_asset/")) {
                    return false;
                }
                if ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (RuntimeException ignored) {
                        // Keep the app open if no external browser is available.
                    }
                }
                return true;
            }
        });
        webView.addJavascriptInterface(new AndroidMusicBridge(this), "AndroidMusic");
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams) {
                if (fileSelectionCallback != null) {
                    fileSelectionCallback.onReceiveValue(null);
                }
                fileSelectionCallback = filePathCallback;
                try {
                    Intent chooser = Intent.createChooser(
                            fileChooserParams.createIntent(), Texts.say(MainActivity.this, R.string.choose_files));
                    startActivityForResult(chooser, FILE_CHOOSER_REQUEST);
                    return true;
                } catch (RuntimeException error) {
                    fileSelectionCallback = null;
                    filePathCallback.onReceiveValue(null);
                    return false;
                }
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
        return webView;
    }

    // ---- For the native interface ----

    /** The page's tab to open, or null when the page is the whole interface. */
    String nativeInterfaceTab() { return shell == null ? null : shell.pageTab(); }

    void openFromPage(String tab) { if (shell != null) shell.openPageTab(tab); }

    void useNativeInterface(boolean on) {
        NativeShell.setEnabled(this, on);
        recreate();
    }

    void pickMusicFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, FOLDER_CHOOSER_REQUEST);
    }

    String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException impossible) { return "unknown"; }
    }

    boolean notificationsAllowed() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = getSystemService(NotificationManager.class);
        return manager != null && manager.areNotificationsEnabled();
    }

    void openNotificationSettings() {
        // Android 7 has no page of its own for this.
        try { startActivity(new Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("android.provider.extra.APP_PACKAGE", getPackageName())); }
        catch (RuntimeException missing) { openAppSettings(); }
    }

    void openAppSettings() {
        try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
        catch (RuntimeException missing) { /* nothing that could be opened instead */ }
    }

    void openReleasePage(String address) {
        Uri page = Uri.parse(address == null ? "" : address);
        if (!"https".equals(page.getScheme()) || !"github.com".equals(page.getHost())) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, page)); } catch (RuntimeException noBrowser) { /* stay here */ }
    }

    interface UpdateAnswer { void onAnswer(JSONObject release, Exception failure); }

    /** One of both is null. Answered on the main thread, unless the screen is gone by then. */
    void checkForUpdates(UpdateAnswer answer) {
        updateExecutor.execute(() -> {
            JSONObject release = null;
            Exception failure = null;
            try { release = AppUpdater.get(this).check(appVersion()); }
            catch (IOException | JSONException | RuntimeException error) { failure = error; }
            JSONObject found = release;
            Exception problem = failure;
            runOnUiThread(() -> { if (!isDestroyed()) answer.onAnswer(found, problem); });
        });
    }

    void askForCalls() { requestPermissions(new String[]{android.Manifest.permission.READ_PHONE_STATE}, CALL_PERMISSION_REQUEST); }

    /** Asks for the permission first if needed. Answered through publishPhoneFolders(). */
    void findMusicFolders() {
        if (PhoneMusic.allowed(this)) publishPhoneFolders();
        else requestPermissions(new String[]{PhoneMusic.permission()}, MUSIC_PERMISSION_REQUEST);
    }

    /** @param choices folders to show or not, or null to stop using the phone's list. False when it could not be saved. */
    boolean usePhoneList(Map<String, Boolean> choices) {
        LibraryStore library = LibraryStore.get(this);
        java.util.Set<String> shown = library.visibleAddresses();
        if (!library.choosePhoneFolders(choices)) return false;
        folderExecutor.execute(() -> scanPhoneMusic(shown));
        return true;
    }

    /** @param seconds 0 shows everything again. False when it could not be saved. */
    boolean hideShorter(int seconds) {
        LibraryStore library = LibraryStore.get(this);
        java.util.Set<String> shown = library.visibleAddresses();
        if (!library.hideShorter(seconds)) return false;
        folderExecutor.execute(() -> {
            LibraryStore.Changes changes = library.changesSince(shown);
            publishGoneSongs(changes.gone);
            publishTrackChunks(changes.songs, true);
        });
        return true;
    }

    /** One of Android's own questions, for example before it deletes a file. */
    void askAndroid(android.content.IntentSender question, int request) throws android.content.IntentSender.SendIntentException {
        startIntentSenderForResult(question, request, null, 0, 0, 0);
        waitingForResult = true;
    }

    void askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION_REQUEST);
        }
    }

    /** A song is about to play, so a preview in the page has to stop. */
    void quietPage() {
        if (webView != null) webView.evaluateJavascript("window.quietPage && window.quietPage()", null);
    }

    /** Looks for new and deleted songs. Songs that are known already only cost a look at the list of files. */
    void refreshLibrary(boolean justOpened) {
        if (shell == null || refreshingLibrary) return;
        refreshingLibrary = true;
        shell.searchStarted();
        folderExecutor.execute(() -> {
            LibraryStore library = LibraryStore.get(this);
            if (justOpened) {
                library.restore();
                runOnUiThread(() -> { if (shell != null) shell.loadSongs(); });
            }
            boolean unreadable = false;
            for (String folder : library.savedFolders()) {
                library.scan(Uri.parse(folder));
                unreadable |= !library.isReadable(folder);
            }
            java.util.List<String> appeared = library.usesPhoneList() ? library.scanPhone(library.visibleAddresses()).newFolders : java.util.Collections.emptyList();
            boolean lost = unreadable;
            runOnUiThread(() -> {
                refreshingLibrary = false;
                if (shell == null) return;
                shell.searchEnded(lost);
                shell.announceFolders(appeared);
            });
        });
    }

    @Override
    public void onConfigurationChanged(Configuration screen) {
        super.onConfigurationChanged(screen);
        if (shell != null) shell.onConfigurationChanged(screen);
    }

    private void showPlaybackState(String state) {
        if (state == null || state.isEmpty()) return;
        try { playbackActive = new JSONObject(state).optBoolean("playing"); }
        catch (JSONException broken) { return; }
        musicNeedsNoPage = true;
        if (shell != null) shell.showReport(state);
        else if (webView != null) webView.evaluateJavascript(
                "window.onNativePlaybackState && window.onNativePlaybackState(" + state + ")", null);
    }

    @Override
    public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
        super.startActivityForResult(intent, requestCode, options);
        if (requestCode >= 0) waitingForResult = true;
    }

    @Override
    protected void onStart() {
        super.onStart();
        closePageHandler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Left or built anew in the first second, as when the text size changes twice: it did open.
        if (shell != null) NativeShell.opened(getApplicationContext());
        if (PlaybackStore.enabled(this)) closePageHandler.postDelayed(this::closePageIfUnneeded, CLOSE_PAGE_AFTER_MS);
    }

    /** Music plays on in its own process; the page and its renderer would only take up memory. */
    private void closePageIfUnneeded() {
        // A picker on top still needs this screen for its answer, and a download its process.
        boolean needed = pageNeeded || waitingForResult || DownloadService.tracker(this).phase() != DownloadTracker.Phase.IDLE
                || AppUpdater.get(this).busy();
        if (!playbackActive || !musicNeedsNoPage || needed) closePageHandler.postDelayed(this::closePageIfUnneeded, CLOSE_PAGE_AFTER_MS);
        // Android drops the saved place of a finished screen, but keeps that of one whose process has ended.
        else if (shell != null && openScreens == 1) {
            removeUnfinishedFiles();  // there will be no onDestroy()
            android.os.Process.killProcess(android.os.Process.myPid());
        } else finish();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == MUSIC_PERMISSION_REQUEST) publishPhoneFolders();
        if (request != CALL_PERMISSION_REQUEST) return;
        if (shell != null) shell.onCallPermission();
        else if (webView != null) webView.evaluateJavascript(
                "window.onAndroidCallPermission && window.onAndroidCallPermission()", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (shell != null) shell.onResume();
        DownloadService.setListener(this::onDownloadChanged);
        DownloadService.resumeBatch(this);
        onDownloadChanged();
        AppUpdater.get(this).setListener(this::onUpdateChanged);
        AppUpdater.get(this).onResume(this);
        WebView currentWebView = webView;
        if (currentWebView != null) currentWebView.postDelayed(() -> {
            if (webView == currentWebView) currentWebView.evaluateJavascript(
                    "window.refreshAndroidSettings && window.refreshAndroidSettings()", null);
        }, 300);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        waitingForResult = false;
        if (requestCode == DELETE_SONG_REQUEST || requestCode == DELETE_FOLDER_REQUEST) {
            if (shell != null) shell.onDeleteResult(requestCode, resultCode, data);
            return;
        }
        if (requestCode == DOWNLOAD_DESTINATION_REQUEST) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                notifyDownloadReady("已取消保存文件。");
                return;
            }
            try {
                downloadOutput = getContentResolver().openOutputStream(data.getData(), "wt");
                if (downloadOutput == null) throw new IOException("无法创建目标文件");
                downloadUri = data.getData();
                notifyDownloadReady("");
            } catch (IOException | SecurityException error) {
                notifyDownloadReady("无法创建目标文件：" + error.getMessage());
            }
            return;
        }
        if (requestCode == BATCH_FOLDER_REQUEST) {
            String error = "";
            if (resultCode != RESULT_OK || data == null || data.getData() == null) error = "没有选择保存文件夹。";
            else {
                try { BatchFolder.remember(this, data.getData()); }
                catch (SecurityException refused) { error = "这个文件夹不允许保存文件，请换一个。"; }
            }
            notifyBatchFolder(error);
            return;
        }
        if (requestCode == NATIVE_DOWNLOAD_REQUEST) {
            DownloadTracker.Result song = DownloadService.tracker(this).resumeSaving();
            if (song == null) return;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                DownloadService.tracker(this).done();
                notifyNativeDownloadComplete("已取消保存文件。", "", "");
                return;
            }
            copyNativeDownloadToDocument(song, data.getData());
            return;
        }
        if (requestCode == FILE_CHOOSER_REQUEST) {
            Uri[] selectedUris = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            if (selectedUris != null) {
                synchronized (selectedDocumentUris) {
                    for (Uri uri : selectedUris) {
                        String name = queryDisplayName(uri);
                        if (!name.isEmpty()) selectedDocumentUris.put(name, uri);
                    }
                    while (selectedDocumentUris.size() > 32) {
                        selectedDocumentUris.remove(selectedDocumentUris.keySet().iterator().next());
                    }
                }
            }
            if (fileSelectionCallback != null) {
                fileSelectionCallback.onReceiveValue(selectedUris);
                fileSelectionCallback = null;
            }
            return;
        }
        if (requestCode == CUSTOM_OUTPUT_REQUEST) {
            File source = pendingCustomOutput;
            pendingCustomOutput = null;
            if (source == null) return;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                source.delete();
                File parent = source.getParentFile();
                if (parent != null) parent.delete();
                notifyCustomPackageComplete("已取消保存封装文件。", "");
                return;
            }
            copyCustomOutputToDocument(source, data.getData());
            return;
        }
        if (requestCode == CONVERT_OUTPUT_REQUEST) {
            File source = pendingConversionOutput;
            pendingConversionOutput = null;
            if (source == null) return;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                source.delete();
                File parent = source.getParentFile();
                if (parent != null) parent.delete();
                notifyAndroidConvertComplete("已取消保存转换文件。", "");
                return;
            }
            copyConversionOutputToDocument(source, data.getData());
            return;
        }
        if (requestCode == FOLDER_CHOOSER_REQUEST) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri tree = data.getData();
                if (webView != null) webView.evaluateJavascript(
                        "document.getElementById('androidScopeNote').textContent='正在扫描文件夹中的音频…';document.getElementById('androidScopeNote').style.display='block'", null);
                try {
                    LibraryStore.get(this).rememberFolder(tree, data.getFlags());
                } catch (SecurityException ignored) {
                    // The current picker session still grants access even if persistence is unavailable.
                }
                scanFolderAsync(tree);
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    void notifyBatchFolder(String error) {
        if (webView == null) return;
        webView.evaluateJavascript("window.onAndroidBatchFolder && window.onAndroidBatchFolder(" + JSONObject.quote(error) + ")", null);
    }

    void notifyDownloadReady(String error) {
        if (webView == null) return;
        webView.evaluateJavascript("window.onAndroidDownloadReady && window.onAndroidDownloadReady(" + JSONObject.quote(error) + ")", null);
    }

    void notifyNativeDownloadComplete(String error, String filename, String warning) {
        notifyNativeDownloadComplete(error, filename, warning, "");
    }

    void notifyNativeDownloadComplete(String error, String filename, String warning, String lyricsStatus) {
        if (webView == null) return;
        webView.evaluateJavascript("window.onAndroidNativeDownloadComplete && window.onAndroidNativeDownloadComplete("
                + JSONObject.quote(error) + "," + JSONObject.quote(filename) + "," + JSONObject.quote(warning)
                + "," + JSONObject.quote(lyricsStatus == null ? "" : lyricsStatus) + ")", null);
    }

    void notifyNativeMetadataComplete(String error, String metadata) {
        if (webView == null) return;
        webView.evaluateJavascript("window.onAndroidNativeMetadataComplete && window.onAndroidNativeMetadataComplete("
                + JSONObject.quote(error) + "," + JSONObject.quote(metadata) + ")", null);
    }

    void notifyNativeCandidatesComplete(String error, String result) {
        if (webView == null) return;
        webView.evaluateJavascript("window.onAndroidCandidatesComplete && window.onAndroidCandidatesComplete("
                + JSONObject.quote(error) + "," + JSONObject.quote(result) + ")", null);
    }

    void notifyNativeLyricsComplete(String error, String result) {
        if (webView == null) return;
        webView.evaluateJavascript("window.onAndroidNativeLyricsComplete && window.onAndroidNativeLyricsComplete("
                + JSONObject.quote(error) + "," + JSONObject.quote(result) + ")", null);
    }

    void notifyCustomPackageComplete(String error, String filename) {
        if (webView != null) webView.evaluateJavascript("window.onAndroidCustomPackageComplete && window.onAndroidCustomPackageComplete("
                + JSONObject.quote(error) + "," + JSONObject.quote(filename) + ")", null);
    }

    void notifyAndroidConvertComplete(String error, String filename) {
        if (webView != null) webView.evaluateJavascript("window.onAndroidConvertComplete && window.onAndroidConvertComplete("
                + JSONObject.quote(error) + "," + JSONObject.quote(filename) + ")", null);
    }

    void notifyLocalTagsComplete(String error, String tags, String artwork, String audioName) {
        if (webView != null) webView.evaluateJavascript("window.onAndroidLocalTagsComplete && window.onAndroidLocalTagsComplete("
                + JSONObject.quote(error) + "," + JSONObject.quote(tags) + "," + JSONObject.quote(artwork) + ","
                + JSONObject.quote(audioName) + ")", null);
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (RuntimeException ignored) { }
        return "";
    }

    private void copyCustomOutputToDocument(File source, Uri destination) {
        nativeDownloadExecutor.execute(() -> {
            String error = "";
            String filename = source.getName();
            try (InputStream input = new java.io.FileInputStream(source);
                 OutputStream output = getContentResolver().openOutputStream(destination, "wt")) {
                if (output == null) throw new IOException("无法创建目标文件");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            } catch (Exception failure) {
                error = failure.getMessage() == null ? "保存封装文件失败。" : failure.getMessage();
                try { DocumentsContract.deleteDocument(getContentResolver(), destination); } catch (Exception ignored) { }
            } finally { source.delete(); }
            String resultError = error;
            String resultFilename = filename;
            runOnUiThread(() -> {
                File parent = source.getParentFile();
                if (parent != null) {
                    File grandparent = parent.getParentFile();
                    parent.delete();
                    if (grandparent != null) grandparent.delete();
                }
                notifyCustomPackageComplete(resultError, resultFilename);
            });
        });
    }

    void saveCustomOutput(File source) {
        pendingCustomOutput = source;
        runOnUiThread(() -> {
            String ext = source.getName().contains(".") ? source.getName().substring(source.getName().lastIndexOf('.')).toLowerCase() : "";
            String mime = ext.equals(".m4a") ? "audio/mp4" : ext.equals(".mp3") ? "audio/mpeg"
                    : ext.equals(".flac") ? "audio/flac" : ext.equals(".ogg") || ext.equals(".opus") ? "audio/ogg" : "audio/*";
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime).putExtra(Intent.EXTRA_TITLE, safeDownloadFilename(source.getName()));
            try { startActivityForResult(intent, CUSTOM_OUTPUT_REQUEST); }
            catch (RuntimeException failure) {
                pendingCustomOutput = null;
                source.delete();
                notifyCustomPackageComplete("无法打开保存位置选择器。", "");
            }
        });
    }

    void saveConversionOutput(File source) {
        pendingConversionOutput = source;
        runOnUiThread(() -> {
            String sourceName = source.getName();
            int dot = sourceName.lastIndexOf('.');
            String ext = dot < 0 ? "" : sourceName.substring(dot).toLowerCase();
            String mime = ext.equals(".m4a") ? "audio/mp4" : ext.equals(".mp3") ? "audio/mpeg"
                    : ext.equals(".flac") ? "audio/flac" : ext.equals(".ogg") ? "audio/ogg" : "audio/wav";
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime).putExtra(Intent.EXTRA_TITLE, safeDownloadFilename(source.getName()));
            try { startActivityForResult(intent, CONVERT_OUTPUT_REQUEST); }
            catch (RuntimeException failure) {
                pendingConversionOutput = null;
                source.delete();
                notifyAndroidConvertComplete("无法打开保存位置选择器。", "");
            }
        });
    }

    private void copyConversionOutputToDocument(File source, Uri destination) {
        nativeDownloadExecutor.execute(() -> {
            String error = "";
            String filename = source.getName();
            try (InputStream input = new java.io.FileInputStream(source);
                 OutputStream output = getContentResolver().openOutputStream(destination, "wt")) {
                if (output == null) throw new IOException("无法创建目标文件");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            } catch (Exception failure) {
                error = failure.getMessage() == null ? "保存转换文件失败。" : failure.getMessage();
                try { DocumentsContract.deleteDocument(getContentResolver(), destination); } catch (Exception ignored) { }
            } finally { source.delete(); }
            String resultError = error;
            String resultFilename = filename;
            runOnUiThread(() -> {
                File parent = source.getParentFile();
                if (parent != null) {
                    File grandparent = parent.getParentFile();
                    parent.delete();
                    if (grandparent != null) grandparent.delete();
                }
                notifyAndroidConvertComplete(resultError, resultFilename);
            });
        });
    }

    private void copyNativeDownloadToDocument(DownloadTracker.Result song, Uri destination) {
        nativeDownloadExecutor.execute(() -> {
            String error = "";
            String filename = song.file.getName();
            try (InputStream input = new java.io.FileInputStream(song.file);
                 OutputStream output = getContentResolver().openOutputStream(destination, "wt")) {
                if (output == null) throw new IOException("无法创建目标文件");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            } catch (Exception failure) {
                error = failure.getMessage() == null ? "保存下载文件失败。" : failure.getMessage();
                try { DocumentsContract.deleteDocument(getContentResolver(), destination); }
                catch (Exception ignored) { }
            } finally {
                DownloadService.tracker(this).done();
            }
            String resultError = error;
            runOnUiThread(() -> notifyNativeDownloadComplete(resultError, filename, song.warning, song.lyricsStatus));
        });
    }

    /** The page can now receive download callbacks; it asks for this when it has finished loading. */
    void onPageReadyForDownloads() {
        pageReadyForDownloads = true;
        onDownloadChanged();
    }

    String nativeDownloadState() {
        DownloadTracker state = DownloadService.tracker(this);
        try {
            return new JSONObject().put("active", state.phase() != DownloadTracker.Phase.IDLE)
                    .put("running", state.phase() == DownloadTracker.Phase.RUNNING)
                    .put("batch", DownloadService.batchRunning())
                    .put("title", state.title()).put("percent", state.percent())
                    .put("converting", state.converting()).put("cancelled", state.cancelled()).toString();
        } catch (org.json.JSONException impossible) { return "{}"; }
    }

    private void onDownloadChanged() {
        // A finished download still has to ask where to save the song, and the page does that.
        if (resumed && shell != null && webView == null
                && DownloadService.tracker(this).phase() == DownloadTracker.Phase.FINISHED) shell.open(NativeShell.Tab.DOWNLOAD);
        if (!resumed || !pageReadyForDownloads || webView == null) return;
        DownloadService.clearResultNotification(this);
        webView.evaluateJavascript("window.onAndroidDownloadProgress && window.onAndroidDownloadProgress(" + nativeDownloadState() + ")", null);
        try {
            JSONObject batch = DownloadService.batchState(this);
            if (batch != null) {
                webView.evaluateJavascript("window.onAndroidBatchProgress && window.onAndroidBatchProgress(" + batch + ")", null);
                DownloadService.forgetFinishedBatch(this);
            }
        } catch (org.json.JSONException impossible) { }
        DownloadTracker.Result result = DownloadService.tracker(this).take();
        if (result == null) return;
        if (result.file == null) notifyNativeDownloadComplete(result.error, "", "");
        else saveNativeDownload(result.file);
    }

    private void saveNativeDownload(File source) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/mpeg").putExtra(Intent.EXTRA_TITLE, source.getName());
        try { startActivityForResult(intent, NATIVE_DOWNLOAD_REQUEST); }
        catch (RuntimeException failure) {
            DownloadService.tracker(this).done();
            notifyNativeDownloadComplete("无法打开保存位置选择器。", "", "");
        }
    }

    void scanFolderAsync(Uri tree) {
        if (shell != null) runOnUiThread(shell::searchStarted);
        folderExecutor.execute(() -> {
            LibraryStore library = LibraryStore.get(this);
            LibraryStore.Changes changes = library.scan(tree);
            publishGoneSongs(changes.gone);
            publishTrackChunks(changes.songs, true);
            // The phone's own list may know the same songs, and would keep showing one whose file is gone.
            if (library.usesPhoneList()) scanPhoneMusic(library.visibleAddresses());
            runOnUiThread(() -> { if (shell != null) shell.searchEnded(false); });
        });
    }

    /** Tells the interface which folders of the phone have music; null when it may not or cannot be read. */
    void publishPhoneFolders() {
        folderExecutor.execute(() -> {
            JSONArray folders = PhoneMusic.allowed(this) ? LibraryStore.get(this).phoneFolders() : null;
            boolean allowed = PhoneMusic.allowed(this);
            runOnUiThread(() -> {
                if (shell != null) shell.showPhoneFolders(folders, allowed);
                else if (webView != null) webView.evaluateJavascript("window.onAndroidMusicFolders && window.onAndroidMusicFolders(" + folders + "," + allowed + ")", null);
            });
        });
    }

    void scanPhoneMusic(java.util.Set<String> shown) {
        LibraryStore.Changes changes = LibraryStore.get(this).scanPhone(shown);
        publishGoneSongs(changes.gone);
        publishTrackChunks(changes.songs, true);
        if (changes.newFolders.isEmpty()) return;
        JSONArray names = new JSONArray(changes.newFolders);
        runOnUiThread(() -> {
            if (shell != null) shell.announceFolders(changes.newFolders);
            else if (webView != null) webView.evaluateJavascript("window.onAndroidNewMusicFolders && window.onAndroidNewMusicFolders(" + names + ")", null);
        });
    }

    /** Songs whose files do not exist any more leave the page's library too. */
    void publishGoneSongs(JSONArray uris) {
        if (uris.length() == 0) return;
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript("window.onAndroidSongsGone && window.onAndroidSongsGone(" + uris + ")", null);
        });
    }

    void publishTrackChunks(JSONArray tracks, boolean finalChunk) {
            // The settings restore songs and choose folders while the list stands behind them.
            runOnUiThread(() -> { if (shell != null) shell.loadSongs(); });
            int chunkSize = 100;
            int total = tracks.length();
            if (total == 0) {
                runOnUiThread(() -> {
                    if (webView != null) webView.evaluateJavascript("window.onAndroidFolderPicked && window.onAndroidFolderPicked('[]',true,false)", null);
                });
            }
            for (int start = 0; start < total; start += chunkSize) {
                JSONArray batch = new JSONArray();
                int end = Math.min(start + chunkSize, total);
                for (int index = start; index < end; index++) batch.put(tracks.optJSONObject(index));
                String payload = JSONObject.quote(batch.toString());
                boolean finished = finalChunk && end == total;
                boolean capped = total >= LibraryScan.MAX_SONGS;
                String script = "window.onAndroidFolderPicked && window.onAndroidFolderPicked(" + payload + "," + finished + "," + capped + ")";
                runOnUiThread(() -> {
                    if (webView != null) webView.evaluateJavascript(script, null);
                });
            }
    }

    String safeDownloadFilename(String filename) { return NativeTools.safeFilename(filename); }

    /**
     * Answers the WebView's request for a cached track. WebView itself skips to the start of a
     * requested Range in the returned stream, so the stream is the whole file, cut off after the
     * range's last byte, and the response states the range so the media player can seek.
     */
    private WebResourceResponse serveCachedAudio(WebResourceRequest request) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put("Access-Control-Allow-Headers", "Range");
        headers.put("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges");
        headers.put("Accept-Ranges", "bytes");
        headers.put("Cache-Control", "no-store");
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return new WebResourceResponse("text/plain", "utf-8", 204, "No Content", headers, null);
        }
        try {
            File file = LocalMediaRoutes.resolve(new File(getCacheDir(), "musicdesk-audio"), request.getUrl().getPath());
            if (file == null) {
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, null);
            }
            long length = file.length();
            String rangeHeader = null;
            for (Map.Entry<String, String> entry : request.getRequestHeaders().entrySet()) {
                if ("range".equalsIgnoreCase(entry.getKey())) rangeHeader = entry.getValue();
            }
            String mime = LocalMediaRoutes.mimeType(file.getName());
            if (rangeHeader == null || rangeHeader.trim().isEmpty()) {
                return new WebResourceResponse(mime, null, 200, "OK", headers, new FileInputStream(file));
            }
            long[] range = LocalMediaRoutes.parseRange(rangeHeader, length);
            if (range == null) {
                headers.put("Content-Range", "bytes */" + length);
                return new WebResourceResponse("text/plain", "utf-8", 416, "Range Not Satisfiable", headers, null);
            }
            headers.put("Content-Range", "bytes " + range[0] + "-" + range[1] + "/" + length);
            return new WebResourceResponse(mime, null, 206, "Partial Content", headers,
                    new BoundedInputStream(new FileInputStream(file), range[1] + 1));
        } catch (IOException failure) {
            return new WebResourceResponse("text/plain", "utf-8", 500, "Internal Server Error", headers, null);
        }
    }

    /** Ends the stream after {@code limit} bytes from its start, i.e. at a Range's last byte. */
    private static final class BoundedInputStream extends java.io.FilterInputStream {
        private long remaining;

        BoundedInputStream(InputStream input, long limit) {
            super(input);
            remaining = limit;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) return -1;
            int value = super.read();
            if (value >= 0) remaining--;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) return -1;
            int count = super.read(buffer, offset, (int) Math.min(length, remaining));
            if (count > 0) remaining -= count;
            return count;
        }

        @Override
        public long skip(long count) throws IOException {
            long skipped = super.skip(Math.min(count, remaining));
            if (skipped > 0) remaining -= skipped;
            return skipped;
        }

        @Override
        public int available() throws IOException {
            return (int) Math.min(super.available(), remaining);
        }
    }

    String cacheKey(String contentUri) {
        return UUID.nameUUIDFromBytes(contentUri.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    String readArtwork(Uri source) {
        return readArtwork(source, 512);
    }

    /** Small, disk-cached thumbnail for library rows; empty string when the file has no artwork. */
    String readArtworkThumbnail(String contentUri) {
        File folder = new File(getCacheDir(), "musicdesk-art");
        if (!folder.exists() && !folder.mkdirs()) return readArtwork(Uri.parse(contentUri), 192);
        String key = cacheKey(contentUri);
        File thumb = new File(folder, key + ".jpg");
        File none = new File(folder, key + ".none");
        try {
            if (none.isFile()) return "";
            if (thumb.isFile() && thumb.length() > 0) {
                byte[] bytes = new byte[(int) thumb.length()];
                try (java.io.FileInputStream input = new java.io.FileInputStream(thumb)) {
                    int offset = 0;
                    while (offset < bytes.length) {
                        int count = input.read(bytes, offset, bytes.length - offset);
                        if (count < 0) break;
                        offset += count;
                    }
                }
                return "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
            }
            String data = readArtwork(Uri.parse(contentUri), 192);
            if (data.isEmpty()) {
                none.createNewFile();
                return "";
            }
            byte[] decoded = android.util.Base64.decode(data.substring(data.indexOf(',') + 1), android.util.Base64.DEFAULT);
            try (FileOutputStream output = new FileOutputStream(thumb)) { output.write(decoded); }
            return data;
        } catch (Exception ignored) {
            return "";
        }
    }

    String readArtwork(Uri source, int maxEdge) {
        Bitmap bitmap = Covers.embedded(this, source, maxEdge);
        if (bitmap == null) return "";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output);
        bitmap.recycle();
        return "data:image/jpeg;base64," + android.util.Base64.encodeToString(output.toByteArray(), android.util.Base64.NO_WRAP);
    }

    private void onUpdateChanged() {
        AppUpdater updater = AppUpdater.get(this);
        if (shell != null) shell.showUpdate();
        else if (webView != null) webView.evaluateJavascript(
                "window.onAndroidUpdateState && window.onAndroidUpdateState(" + updater.state() + ")", null);
        Intent question = updater.takeConfirmation();
        if (question != null) updater.ask(this, question);
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.evaluateJavascript("window.persistAndroidPlayback && window.persistAndroidPlayback(true)", null);
        }
        resumed = false;
        if (shell != null) shell.onPause();
        DownloadService.setListener(null);
        AppUpdater.get(this).setListener(null);
        super.onPause();
    }

    /** A file that was only partly saved, and the audio lent to the page. */
    private void removeUnfinishedFiles() {
        if (downloadOutput != null) {
            try { downloadOutput.close(); } catch (IOException ignored) {}
            downloadOutput = null;
        }
        if (downloadUri != null) {
            try { DocumentsContract.deleteDocument(getContentResolver(), downloadUri); }
            catch (Exception ignored) { /* Some document providers do not support deletion. */ }
            downloadUri = null;
        }
        File audioCache = new File(getCacheDir(), "musicdesk-audio");
        File[] cachedFiles = audioCache.listFiles();
        if (cachedFiles != null) for (File file : cachedFiles) file.delete();
        audioCache.delete();
    }

    @Override
    protected void onDestroy() {
        closePageHandler.removeCallbacksAndMessages(null);
        openScreens--;
        folderExecutor.shutdownNow();
        audioExecutor.shutdownNow();
        artworkExecutor.shutdownNow();
        updateExecutor.shutdownNow();
        nativeDownloadExecutor.shutdownNow();
        removeUnfinishedFiles();
        if (fileSelectionCallback != null) {
            fileSelectionCallback.onReceiveValue(null);
            fileSelectionCallback = null;
        }
        if (shell != null) {
            shell.close();
            shell = null;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        if (!musicNeedsNoPage) stopService(new Intent(this, MusicPlaybackService.class));
        if (mediaReceiverRegistered) {
            try { unregisterReceiver(mediaCommandReceiver); } catch (IllegalArgumentException ignored) { }
            mediaReceiverRegistered = false;
        }
        super.onDestroy();
        // The WebView library and its renderer stay in memory for as long as this process lives.
        if (musicNeedsNoPage && isFinishing() && DownloadService.tracker(this).phase() == DownloadTracker.Phase.IDLE
                && !AppUpdater.get(this).busy()) {
            closePageHandler.postDelayed(() -> {
                if (openScreens == 0) android.os.Process.killProcess(android.os.Process.myPid());
            }, 1000);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // A panel of the page closes first, unless the native interface covers it.
        if (shell != null && !(queueOpen && shell.showsPage()) && shell.back()) return;
        if (queueOpen && webView != null) {
            queueOpen = false;
            webView.evaluateJavascript("window.closeQueue && window.closeQueue()", null);
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        if (playbackActive) {
            moveTaskToBack(true);
            return;
        }
        super.onBackPressed();
    }
}

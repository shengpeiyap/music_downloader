package com.musicdesk.android;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Downloads a new version from this project's GitHub releases and hands it to Android's installer, which
 * always asks the user. One for the process, as a download goes on when the screen is rebuilt.
 */
final class AppUpdater {
    enum Phase { IDLE, PERMISSION, DOWNLOADING, CHECKING, CONFIRM }

    private static final String LATEST = "https://api.github.com/repos/shengpeiyap/music_downloader/releases/latest";
    private static final String ACTION_STATUS = "com.musicdesk.android.INSTALL_STATUS";
    private static AppUpdater instance;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final File file;
    private UpdateFile offered;
    private Phase phase = Phase.IDLE;
    private int percent;
    private String message = "";
    private boolean cancelled;
    private int session = -1;
    private Intent confirmation;
    private Runnable listener;

    private AppUpdater(Context context) {
        this.context = context;
        // Kept in the cache: Android may end the app when the install permission is given, and then
        // the download should not start all over.
        file = new File(context.getCacheDir(), "update/MusicDesk.apk");
        try {
            PackageInfo installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (file.lastModified() < installed.lastUpdateTime) file.delete();  // that update is done
        } catch (PackageManager.NameNotFoundException impossible) { /* it is this app */ }
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ignored, Intent intent) { onStatus(intent); }
        };
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, new IntentFilter(ACTION_STATUS), Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(receiver, new IntentFilter(ACTION_STATUS));
    }

    static synchronized AppUpdater get(Context context) {
        if (instance == null) instance = new AppUpdater(context.getApplicationContext());
        return instance;
    }

    /** Called on the main thread after every change, or null while no screen is visible. */
    synchronized void setListener(Runnable changed) { listener = changed; }

    synchronized boolean busy() { return phase == Phase.DOWNLOADING || phase == Phase.CHECKING; }

    synchronized String state() {
        try { return new JSONObject().put("phase", phase.name().toLowerCase(java.util.Locale.ROOT)).put("percent", percent).put("message", message).toString(); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    /** Asks GitHub for the newest release. {size} is 0 when it has nothing that can be installed from here. */
    JSONObject check(String current) throws IOException, JSONException {
        HttpURLConnection connection = connect(LATEST, current);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            JSONObject release = new JSONObject(readText(connection));
            UpdateFile found = null;
            JSONArray assets = release.optJSONArray("assets");
            for (int i = 0; assets != null && found == null && i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                found = UpdateFile.of(asset.optString("name"), asset.optString("browser_download_url"),
                        asset.optLong("size"), asset.optString("digest"));
            }
            synchronized (this) { if (!busy()) offered = found; }
            return new JSONObject().put("latest", release.optString("tag_name"))
                    .put("url", release.optString("html_url", "https://github.com/shengpeiyap/music_downloader/releases"))
                    .put("size", found == null ? 0 : found.size);
        } finally { connection.disconnect(); }
    }

    private static HttpURLConnection connect(String address, String version) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(7000);
        connection.setReadTimeout(20_000);
        connection.setRequestProperty("User-Agent", "MusicDesk-Android/" + version);
        return connection;
    }

    private static String readText(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status != HttpURLConnection.HTTP_OK) throw new IOException("GitHub 返回状态 " + status);
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try (InputStream input = connection.getInputStream()) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1; ) text.write(buffer, 0, count);
        }
        return text.toString("UTF-8");
    }

    /** Downloads and installs what check() found. Asks for the permission first, so nothing is loaded in vain. */
    void start(Activity screen) {
        UpdateFile update;
        synchronized (this) {
            if (busy()) return;
            update = offered;
        }
        if (update == null) { show(Phase.IDLE, "请先检查更新。"); return; }
        if (DownloadService.tracker(context).phase() != DownloadTracker.Phase.IDLE) {
            show(Phase.IDLE, "有歌曲正在下载或等待保存，请完成后再更新。");  // installing ends the app
            return;
        }
        if (!allowed()) {
            show(Phase.PERMISSION, "");
            try { screen.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName()))); }
            catch (RuntimeException missing) { show(Phase.IDLE, "没有获得安装应用的权限。也可以在发布页手动下载。"); }
            return;
        }
        synchronized (this) {
            cancelled = false;
            percent = 0;
            confirmation = null;
        }
        show(Phase.DOWNLOADING, "");
        new Thread(() -> run(update), "app-update").start();
    }

    synchronized void cancel() { cancelled = true; }

    /** Goes on after the permission screen, and shows Android's question when it came while the app was hidden. */
    void onResume(Activity screen) {
        Phase now;
        Intent question;
        synchronized (this) {
            now = phase;
            question = confirmation;
            confirmation = null;
        }
        if (now == Phase.PERMISSION) {
            if (allowed()) start(screen);
            else show(Phase.IDLE, "没有获得安装应用的权限。也可以在发布页手动下载。");
        } else if (question != null) ask(screen, question);
    }

    private boolean allowed() {
        return Build.VERSION.SDK_INT < 26 || context.getPackageManager().canRequestPackageInstalls();
    }

    private void run(UpdateFile update) {
        try {
            if (!update.matches(file) && !download(update)) { show(Phase.IDLE, "已取消更新。"); return; }
            show(Phase.CHECKING, "");
            String problem = problemWith(file);
            if (!problem.isEmpty()) {
                file.delete();
                show(Phase.IDLE, problem);
                return;
            }
            install();
        } catch (IOException | RuntimeException failure) {
            String reason = failure.getMessage();
            show(Phase.IDLE, reason != null && reason.endsWith("。") ? reason : "更新失败，请检查网络后重试，或在发布页手动下载。");
        }
    }

    private boolean download(UpdateFile update) throws IOException {
        File folder = file.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("无法保存安装包。");
        file.delete();
        // The file itself, Android's copy of it and the installed app.
        if (folder.getUsableSpace() < update.size * 3) throw new IOException("手机空间不足，无法更新。");
        HttpURLConnection connection = connect(update.url, "update");
        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("GitHub 返回状态 " + status);
            if (!UpdateFile.trusted(connection.getURL().toString())) throw new IOException("下载地址不可信，已停止更新。");
            try (InputStream input = connection.getInputStream()) { return update.save(input, file, this::report); }
        } finally { connection.disconnect(); }
    }

    private boolean report(int now) {
        synchronized (this) {
            if (cancelled) return false;
            if (now == percent) return true;
            percent = now;
        }
        changed();
        return true;
    }

    /** Android refuses a wrong signature too, but only after asking the user, and with a vague message. */
    @SuppressWarnings("deprecation")  // the newer calls do not read the signature of a file on every version
    private String problemWith(File apk) {
        PackageManager packages = context.getPackageManager();
        PackageInfo offer = packages.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNATURES);
        if (offer == null) return "安装包无法读取，已删除。";
        if (!context.getPackageName().equals(offer.packageName)) return "这个安装包不是给当前 App 用的，已删除。调试版只能手动更新。";
        try {
            PackageInfo installed = packages.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
            if (offer.signatures == null || !signers(offer).equals(signers(installed))) return "安装包的签名和当前 App 不同，已删除。";
            return offer.versionCode < installed.versionCode ? "这个安装包比当前版本旧，已删除。" : "";
        } catch (PackageManager.NameNotFoundException impossible) { throw new IllegalStateException(impossible); }
    }

    @SuppressWarnings("deprecation")
    private static Set<Signature> signers(PackageInfo app) { return new HashSet<>(Arrays.asList(app.signatures)); }

    private void install() throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        synchronized (this) { session = -1; }  // answers about an older one no longer count
        for (PackageInstaller.SessionInfo old : installer.getMySessions()) {
            try { installer.abandonSession(old.getSessionId()); } catch (RuntimeException over) { /* not ours any more */ }
        }
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        params.setSize(file.length());
        int id = installer.createSession(params);
        try (PackageInstaller.Session target = installer.openSession(id)) {
            try (InputStream input = new FileInputStream(file); OutputStream output = target.openWrite("MusicDesk.apk", 0, file.length())) {
                byte[] buffer = new byte[65536];
                for (int count; (count = input.read(buffer)) != -1; ) output.write(buffer, 0, count);
                target.fsync(output);
            }
            synchronized (this) { session = id; }
            // Android adds the status to this intent, so it has to be changeable.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            target.commit(PendingIntent.getBroadcast(context, id,
                    new Intent(ACTION_STATUS).setPackage(context.getPackageName()), flags).getIntentSender());
        } catch (IOException | RuntimeException failure) {
            try { installer.abandonSession(id); } catch (RuntimeException over) { /* already gone */ }
            throw failure;
        }
    }

    @SuppressWarnings("deprecation")
    private void onStatus(Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        synchronized (this) { if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2) != session) return; }
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                synchronized (this) { confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT); }
                show(Phase.CONFIRM, "");
                break;
            case PackageInstaller.STATUS_SUCCESS: show(Phase.IDLE, ""); break;  // rarely seen: Android ends the old app
            case PackageInstaller.STATUS_FAILURE_ABORTED: show(Phase.IDLE, "已取消安装。"); break;
            case PackageInstaller.STATUS_FAILURE_STORAGE: show(Phase.IDLE, "手机空间不足，无法更新。"); break;
            case PackageInstaller.STATUS_FAILURE_BLOCKED: show(Phase.IDLE, "手机的安全设置阻止了安装。"); break;
            default: show(Phase.IDLE, "系统没有完成安装，请在发布页手动下载。");
        }
    }

    /** For the visible screen: Android lets no hidden app put a window in front. */
    synchronized Intent takeConfirmation() {
        Intent question = confirmation;
        confirmation = null;
        return question;
    }

    void ask(Activity screen, Intent question) {
        try { screen.startActivity(question); }
        catch (RuntimeException refused) { show(Phase.IDLE, "系统没有完成安装，请在发布页手动下载。"); }
    }

    private void show(Phase next, String text) {
        synchronized (this) {
            phase = next;
            message = text;
        }
        changed();
    }

    private void changed() {
        main.post(() -> {
            Runnable target;
            synchronized (this) { target = listener; }
            if (target != null) target.run();
        });
    }
}

package com.musicdesk.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Downloads one song with the bundled yt-dlp in a foreground service, so it goes on when the user
 * leaves the app or locks the phone. The visible MainActivity listens for progress; without one the
 * result waits in {@link DownloadTracker} and a notification asks the user to come back and save it,
 * because Android does not let an app open the save dialog from the background.
 */
public final class DownloadService extends Service {
    interface Listener { void onDownloadChanged(); }

    private static final String ACTION_START = "com.musicdesk.android.START_DOWNLOAD";
    private static final String ACTION_CANCEL = "com.musicdesk.android.CANCEL_DOWNLOAD";
    private static final String CHANNEL_ID = "musicdesk-download";
    private static final int PROGRESS_NOTIFICATION = 7102;
    private static final int RESULT_NOTIFICATION = 7103;
    // A stuck download must not keep the phone awake forever.
    private static final long WAKE_LIMIT_MS = 30 * 60 * 1000L;
    private static final long UPDATE_INTERVAL_MS = 500;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static DownloadTracker tracker;
    private static Listener listener;       // main thread only
    private static volatile String requestSource = "";
    private static volatile String requestMetadata = "{}";
    private long lastUpdate;

    static synchronized DownloadTracker tracker(Context context) {
        if (tracker == null) tracker = new DownloadTracker(new File(context.getFilesDir(), "native-download"));
        return tracker;
    }

    /** Must be called while the app is visible; returns an error for the page, or "". */
    static String start(Context context, String source, String metadataJson) {
        DownloadTracker state = tracker(context);
        String metadata = metadataJson == null || metadataJson.isEmpty() ? "{}" : metadataJson;
        String title = "";
        try { title = new JSONObject(metadata).optString("title", ""); } catch (org.json.JSONException ignored) { }
        if (!state.begin(title)) return "已有下载正在进行或等待保存，请先处理完。";
        requestSource = source;
        requestMetadata = metadata;
        Intent intent = new Intent(context, DownloadService.class).setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent); else context.startService(intent);
            return "";
        } catch (RuntimeException refused) {
            state.fail("系统不允许启动后台下载，请保持应用打开后重试。");
            return state.take().error;
        }
    }

    static void cancel(Context context) {
        tracker(context).cancel();
        MAIN.post(DownloadService::notifyListener);
    }

    static void setListener(Listener value) { listener = value; }

    static void clearResultNotification(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(RESULT_NOTIFICATION);
    }

    private static void notifyListener() { if (listener != null) listener.onDownloadChanged(); }

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "MusicDesk 下载", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("显示下载进度，并在完成后提醒保存");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        DownloadTracker state = tracker(this);
        String action = intent == null ? null : intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            state.cancel();
            if (state.phase() == DownloadTracker.Phase.RUNNING) showProgress(true); else stopSelf();
            notifyListener();
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(action)) { stopSelf(); return START_NOT_STICKY; }
        clearResultNotification(this);
        Notification notification = progressNotification();
        if (Build.VERSION.SDK_INT >= 29) startForeground(PROGRESS_NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(PROGRESS_NOTIFICATION, notification);
        String source = requestSource;
        String metadata = requestMetadata;
        EXECUTOR.execute(() -> run(source, metadata));
        return START_NOT_STICKY;
    }

    private void run(String source, String metadata) {
        DownloadTracker state = tracker(this);
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MusicDesk:download");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(WAKE_LIMIT_MS);
        File workDir = new File(getCacheDir(), "musicdesk-native-download");
        try {
            NativeTools.deleteChildren(workDir);
            download(state, source, metadata, workDir);
        } catch (Throwable failure) {
            String message = failure.getMessage();
            if (state.cancelled()) message = "已取消下载。";
            else if (message == null || message.trim().isEmpty()) message = "本机 yt-dlp 下载失败。";
            state.fail(message);
        } finally {
            NativeTools.deleteChildren(workDir);
            if (wakeLock.isHeld()) wakeLock.release();
            MAIN.post(this::finished);
        }
    }

    private void download(DownloadTracker state, String source, String metadataJson, File workDir) throws Exception {
        String result = NativeTools.downloader(this).callAttr("download_audio_with_metadata",
                source, workDir.getAbsolutePath(), metadataJson, new Progress(this)).toString();
        JSONObject data = new JSONObject(result);
        File downloaded = new File(data.optString("path", ""));
        if (!downloaded.isFile() || downloaded.length() == 0) throw new IOException("下载器没有生成有效音频文件。");
        stopIfCancelled(state);
        state.startConverting();
        MAIN.post(() -> showProgress(true));
        JSONObject tagMetadata = data.optJSONObject("tag_metadata");
        if (tagMetadata == null) tagMetadata = new JSONObject(metadataJson);

        File audioForTagging = downloaded;
        if (!".mp3".equalsIgnoreCase(NativeTools.extensionOf(downloaded.getName()))) {
            audioForTagging = new File(workDir, downloaded.getName().replaceFirst("(?i)\\.[^.]+$", "") + "-converted.mp3");
            NativeTools.transcodeAudio(downloaded, audioForTagging, "mp3", 0, 0);
        }
        stopIfCancelled(state);

        String artist = tagMetadata.optString("artist", "").trim();
        String title = tagMetadata.optString("title", data.optString("title", "MusicDesk-download")).trim();
        String outputBase = (artist.isEmpty() ? "" : artist + " - ") + title;
        File tagged = new File(workDir, NativeTools.safeFilename(outputBase) + ".mp3");
        if (tagged.equals(downloaded) || tagged.equals(audioForTagging)) {
            tagged = new File(workDir, "MusicDesk-" + UUID.randomUUID() + ".mp3");
        }

        String coverPath = data.optString("cover_path", "");
        File cover = coverPath.isEmpty() ? null : new File(coverPath);
        String warning = "";
        if (cover != null && cover.isFile()) {
            File jpegCover = new File(workDir, "cover-musicdesk.jpg");
            try {
                NativeTools.transcodeCoverToJpeg(cover, jpegCover);
                cover = jpegCover;
            } catch (IOException coverFailure) {
                cover = null;
                warning = "音频已转为 MP3，但封面转换失败，未能嵌入。";
            }
        } else {
            cover = null;
            warning = "音频已转为 MP3，但未能获取封面。";
        }
        NativeTools.downloader(this).callAttr("package_audio_file",
                audioForTagging.getAbsolutePath(), tagged.getAbsolutePath(), tagMetadata.toString(),
                cover == null ? "" : cover.getAbsolutePath());
        stopIfCancelled(state);
        state.finish(tagged, warning, data.optString("lyrics_status", ""));
    }

    private static void stopIfCancelled(DownloadTracker state) throws IOException {
        if (state.cancelled()) throw new IOException("已取消下载。");
    }

    /** A named class, since Python looks its method up by reflection. */
    public static final class Progress implements DownloadProgress {
        private final DownloadService service;
        Progress(DownloadService service) { this.service = service; }
        @Override public boolean report(int percent) {
            boolean goOn = tracker(service).report(percent);
            MAIN.post(() -> service.showProgress(false));
            return goOn;
        }
    }

    private void showProgress(boolean now) {
        long time = SystemClock.elapsedRealtime();
        if (tracker(this).phase() != DownloadTracker.Phase.RUNNING || (!now && time - lastUpdate < UPDATE_INTERVAL_MS)) return;
        lastUpdate = time;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(PROGRESS_NOTIFICATION, progressNotification());
        notifyListener();
    }

    private void finished() {
        stopForeground(true);
        DownloadTracker state = tracker(this);
        // With the app open the page shows the result itself; a cancelled download needs no reminder.
        if (listener == null && state.phase() == DownloadTracker.Phase.FINISHED && !state.cancelled()) {
            boolean ready = state.hasSong();
            Notification notification = builder().setContentTitle(ready ? "下载完成，点按保存" : "下载失败，点按查看")
                    .setContentText(state.title()).setAutoCancel(true).build();
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.notify(RESULT_NOTIFICATION, notification);
        }
        notifyListener();
        if (state.phase() != DownloadTracker.Phase.RUNNING) stopSelf();
    }

    private Notification.Builder builder() {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 2, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(R.drawable.ic_stat_music).setContentIntent(content).setOnlyAlertOnce(true);
    }

    private Notification progressNotification() {
        DownloadTracker state = tracker(this);
        int percent = state.percent();
        String text = state.cancelled() ? "正在取消…" : state.converting() ? "正在转换并写入标签…"
                : percent < 0 ? "正在准备下载…" : "正在下载 " + percent + "%";
        Notification.Builder builder = builder().setOngoing(true).setCategory(Notification.CATEGORY_PROGRESS)
                .setContentTitle(state.title().isEmpty() ? "MusicDesk 下载" : state.title()).setContentText(text)
                .setProgress(100, Math.max(0, percent), percent < 0 || state.converting() || state.cancelled());
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (!state.cancelled()) {
            PendingIntent cancel = PendingIntent.getService(this, 3, new Intent(this, DownloadService.class).setAction(ACTION_CANCEL),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "取消下载", cancel).build());
        }
        return builder.build();
    }

    /** Android 15 limits this service type to six hours a day and crashes apps that carry on. */
    @Override public void onTimeout(int startId, int fgsType) {
        tracker(this).cancel();
        stopForeground(true);
        stopSelf();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}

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
import android.net.Uri;
import android.os.SystemClock;
import android.util.AtomicFile;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Downloads one song with the bundled yt-dlp in a foreground service, so it goes on when the user
 * leaves the app or locks the phone. The visible MainActivity listens for progress; without one the
 * result waits in {@link DownloadTracker} and a notification asks the user to come back and save it,
 * because Android does not let an app open the save dialog from the background.
 *
 * <p>Android may end even a foreground service when memory runs out. A playlist is therefore noted on
 * disk and goes on when Android starts the service again, or else when the app is opened. Its result
 * is kept there too until the page has shown it.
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
    // The running or last playlist; null once the page has shown how it ended.
    private static volatile BatchQueue batch;
    private static final long RETRY_PAUSE_MS = 20_000;
    private static final String UNFINISHED = "unfinished";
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
        batch = null;
        return launch(context, state);
    }

    /** Like {@link #start}, for a whole playlist that goes straight into the chosen folder. */
    static String startBatch(Context context, BatchQueue queue) {
        DownloadTracker state = tracker(context);
        if (!state.begin(queue.title)) return "已有下载正在进行或等待保存，请先处理完。";
        batch = queue;
        String error = launch(context, state);
        if (!error.isEmpty()) batch = null;
        return error;
    }

    /** Goes on with a playlist that Android cut off without starting this service again. Call it while the app is visible. */
    static void resumeBatch(Context context) {
        if (!reviveBatch(context) || !batchRunning()) return;  // a finished one only has to be shown
        if (!launch(context, tracker(context)).isEmpty()) batch = null;
    }

    /** Reads the noted playlist; true when there was one that this process did not know yet. */
    private static boolean reviveBatch(Context context) {
        if (batch != null) return false;
        AtomicFile file = batchNote(context);
        Properties note = new Properties();
        BatchQueue queue;
        try (Reader reader = new InputStreamReader(file.openRead(), StandardCharsets.UTF_8)) {
            note.load(reader);
            queue = BatchQueue.fromNote(note);
        } catch (IOException missing) { return false; }
        catch (IllegalArgumentException damaged) { file.delete(); return false; }
        if (queue.running() && !tracker(context).begin(queue.title)) return false;
        String unfinished = note.getProperty(UNFINISHED);
        if (unfinished != null) BatchFolder.removeUnfinished(context, Uri.parse(unfinished));
        batch = queue;
        return true;
    }

    private static AtomicFile batchNote(Context context) { return new AtomicFile(new File(context.getFilesDir(), "batch-download.properties")); }

    /** @param unfinished the file a song is being copied to, or null */
    private static synchronized void remember(Context context, BatchQueue queue, Uri unfinished) {
        if (tracker(context).cancelled()) return;  // see forget()
        Properties note = queue.toNote();
        if (unfinished != null) note.setProperty(UNFINISHED, unfinished.toString());
        StringWriter text = new StringWriter();
        try { note.store(text, null); } catch (IOException impossible) { return; }
        PlaybackStore.write(batchNote(context), text.toString());
    }

    private static synchronized void forget(Context context) { batchNote(context).delete(); }

    /** Progress of the playlist for the page, or null. */
    static JSONObject batchState(Context context) throws org.json.JSONException {
        BatchQueue queue = batch;
        if (queue == null) return null;
        DownloadTracker state = tracker(context);
        JSONArray failed = new JSONArray();
        for (BatchQueue.Failure failure : queue.failures()) {
            failed.put(new JSONObject().put("title", failure.song.title).put("artist", failure.song.artist).put("error", failure.error));
        }
        JSONArray doubtful = new JSONArray();
        for (BatchQueue.Doubt doubt : queue.doubts()) {
            doubtful.put(new JSONObject().put("title", doubt.song.title).put("artist", doubt.song.artist)
                    .put("expected", doubt.song.duration).put("actual", doubt.actual));
        }
        JSONArray active = new JSONArray();
        if (!queue.currentLabel().isEmpty()) active.put(queue.currentLabel());
        return new JSONObject().put("state", queue.state()).put("title", queue.title).put("folder", queue.folder)
                .put("total", queue.total).put("done", queue.done()).put("succeeded", queue.succeededCount())
                .put("active", active).put("failed", failed).put("doubtful", doubtful).put("retrying", queue.retrying()).put("resumed", queue.resumed())
                .put("error", queue.error()).put("cancelling", queue.running() && state.cancelled());
    }

    /** File names of the songs downloaded from playlists, to recognise them when the list is opened again. */
    static android.content.SharedPreferences savedSongs(Context context) {
        return context.getSharedPreferences("musicdesk-saved-songs", Context.MODE_PRIVATE);
    }

    static boolean batchRunning() { BatchQueue queue = batch; return queue != null && queue.running(); }

    static void forgetFinishedBatch(Context context) {
        if (batchRunning()) return;
        batch = null;
        forget(context);
    }

    private static String launch(Context context, DownloadTracker state) {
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
        forget(context);  // at once: a list the user stopped must not come back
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
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, Texts.say(this, R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(Texts.say(this, R.string.downloads_channel_text));
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        DownloadTracker state = tracker(this);
        String action = intent == null ? null : intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            state.cancel();
            forget(this);
            if (state.phase() == DownloadTracker.Phase.RUNNING) showProgress(true); else stopSelf();
            notifyListener();
            return START_NOT_STICKY;
        }
        // Without an intent Android has started the service again after ending the app.
        boolean restarted = intent == null && reviveBatch(this) && batchRunning();
        if (restarted && batch.needsRest()) {
            remember(this, batch, null);
            batch = null;
            state.endBatch();
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.notify(RESULT_NOTIFICATION, builder().setContentTitle(Texts.say(this, R.string.batch_paused))
                    .setContentText(Texts.say(this, R.string.batch_paused_text)).setAutoCancel(true).build());
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(action) && !restarted) {
            if (state.phase() == DownloadTracker.Phase.RUNNING) return START_STICKY;  // the opened app was faster
            stopSelf();
            return START_NOT_STICKY;
        }
        clearResultNotification(this);
        Notification notification = progressNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(PROGRESS_NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(PROGRESS_NOTIFICATION, notification);
        } catch (RuntimeException refused) {
            if (!restarted) throw refused;
            // Not allowed from the background; the note stays for the next time the app is opened.
            batch = null;
            state.endBatch();
            stopSelf();
            return START_NOT_STICKY;
        }
        String source = requestSource;
        String metadata = requestMetadata;
        BatchQueue queue = batch;
        EXECUTOR.execute(() -> run(source, metadata, queue));
        return queue == null ? START_NOT_STICKY : START_STICKY;
    }

    private void run(String source, String metadata, BatchQueue queue) {
        DownloadTracker state = tracker(this);
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MusicDesk:download");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(WAKE_LIMIT_MS);
        File workDir = new File(getCacheDir(), "musicdesk-native-download");
        try {
            if (queue != null) runBatch(state, queue, workDir, wakeLock);
            else {
                DownloadTracker.Result song = download(state, source, metadata, workDir);
                state.finish(song.file, song.warning, song.lyricsStatus);
            }
        } catch (Throwable failure) {
            String message = failure.getMessage();
            if (state.cancelled()) message = "已取消下载。";
            else if (message == null || message.trim().isEmpty()) message = "本机 yt-dlp 下载失败。";
            if (queue != null) { queue.abort(message); remember(this, queue, null); state.endBatch(); }
            state.fail(message);
        } finally {
            NativeTools.deleteChildren(workDir);
            if (wakeLock.isHeld()) wakeLock.release();
            MAIN.post(this::finished);
        }
    }

    private void runBatch(DownloadTracker state, BatchQueue queue, File workDir, PowerManager.WakeLock wakeLock) throws Exception {
        do {
            if (queue.retrying()) pauseBeforeRetry(state);
            BatchQueue.Song song;
            while (!state.cancelled() && (song = queue.next()) != null) {
                wakeLock.acquire(WAKE_LIMIT_MS);  // the limit counts per song, not for the whole list
                remember(this, queue, null);
                state.nextSong(song.label());
                MAIN.post(() -> showProgress(true));
                DownloadTracker.Result ready;
                try {
                    // lookup_lyrics: matched against the downloaded audio, as for single songs.
                    JSONObject metadata = new JSONObject().put("title", song.title).put("artist", song.artist)
                            .put("lookup_lyrics", true);
                    String source;
                    if (song.spotify) {
                        JSONObject found = new JSONObject(NativeTools.downloader(this).callAttr("find_spotify_song",
                                song.id, song.title, song.artist, song.duration).toString());
                        source = found.getString("source");
                        metadata.put("thumbnail", found.optString("thumbnail")).put("expected_duration", song.duration);
                    } else source = song.url();
                    ready = download(state, source, metadata.toString(), workDir);
                } catch (Throwable failure) {  // one bad song must not stop the rest
                    if (state.cancelled()) break;
                    queue.failed(failure.getMessage());
                    remember(this, queue, null);
                    continue;
                }
                // Do not quietly switch to another folder than the one the page shows.
                if (!queue.folder.equals(BatchFolder.name(this))) throw new IOException("保存文件夹的权限已失效，请重新选择文件夹。");
                String saved = BatchFolder.save(this, ready.file, file -> remember(this, queue, file));  // a failure here would hit every song, so it ends the batch
                savedSongs(this).edit().putString(SavedSongs.key(song), saved).commit();
                queue.succeeded(ready.suspiciousDuration);
                remember(this, queue, null);
            }
        } while (!state.cancelled() && queue.startRetry());
        queue.finish(state.cancelled());
        remember(this, queue, null);  // the app may be ended again before the page shows the result
        state.endBatch();
    }

    /** Gives YouTube's throttle a moment to lift. */
    private static void pauseBeforeRetry(DownloadTracker state) throws InterruptedException {
        long end = SystemClock.elapsedRealtime() + RETRY_PAUSE_MS;
        while (!state.cancelled() && SystemClock.elapsedRealtime() < end) Thread.sleep(500);
    }

    private DownloadTracker.Result download(DownloadTracker state, String source, String metadataJson, File workDir) throws Exception {
        NativeTools.deleteChildren(workDir);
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
        DownloadTracker.Result song = new DownloadTracker.Result(tagged, "", warning, data.optString("lyrics_status", ""));
        song.suspiciousDuration = data.optInt("suspicious_duration");
        return song;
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
        BatchQueue queue = batch;
        if (queue != null && listener == null && !queue.running() && !"cancelled".equals(queue.state())) {
            boolean stopped = "error".equals(queue.state());
            Notification notification = builder().setContentTitle(Texts.say(this, stopped ? R.string.batch_stopped : R.string.batch_done))
                    .setContentText(!stopped ? Texts.say(this, R.string.batch_result, queue.succeededCount(), queue.failures().size())
                            // The reason is translated by the page, which shows it once the app is open.
                            : "en".equals(Texts.language(this)) ? Texts.say(this, R.string.open_for_reason) : queue.error())
                    .setAutoCancel(true).build();
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.notify(RESULT_NOTIFICATION, notification);
        }
        // With the app open the page shows the result itself; a cancelled download needs no reminder.
        if (listener == null && state.phase() == DownloadTracker.Phase.FINISHED && !state.cancelled()) {
            boolean ready = state.hasSong();
            Notification notification = builder().setContentTitle(Texts.say(this, ready ? R.string.download_ready : R.string.download_failed))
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
        String text = state.cancelled() ? Texts.say(this, R.string.cancelling) : state.converting() ? Texts.say(this, R.string.converting)
                : percent < 0 ? Texts.say(this, R.string.preparing) : Texts.say(this, R.string.downloading, percent);
        String title = state.title().isEmpty() ? Texts.say(this, R.string.downloads_channel) : state.title();
        BatchQueue queue = batch;
        if (queue != null && queue.running()) {
            text = title + " · " + text;
            title = Texts.say(this, R.string.batch_progress, queue.done(), queue.total);
        }
        Notification.Builder builder = builder().setOngoing(true).setCategory(Notification.CATEGORY_PROGRESS)
                .setContentTitle(title).setContentText(text)
                .setProgress(100, Math.max(0, percent), percent < 0 || state.converting() || state.cancelled());
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (!state.cancelled()) {
            PendingIntent cancel = PendingIntent.getService(this, 3, new Intent(this, DownloadService.class).setAction(ACTION_CANCEL),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, Texts.say(this, R.string.cancel_download), cancel).build());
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

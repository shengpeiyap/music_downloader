package com.musicdesk.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.MediaMetadataRetriever;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MusicPlaybackService extends Service {
    /** See PlaybackHandoff. */
    static final String ACTION_TAKE_OVER = "com.musicdesk.android.TAKE_OVER";
    static final String ACTION_HAND_BACK = "com.musicdesk.android.HAND_BACK";
    private static final long GIVE_UP_AFTER_PAUSE_MS = 10 * 60_000L;
    private static final long REMEMBER_EVERY_MS = 5_000L;
    public static final String ACTION_UPDATE = "com.musicdesk.android.UPDATE_PLAYBACK";
    public static final String ACTION_MEDIA_COMMAND = "com.musicdesk.android.MEDIA_COMMAND";
    public static final String ACTION_STOP = "com.musicdesk.android.STOP_PLAYBACK";
    public static final String EXTRA_COMMAND = "command";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_ARTIST = "artist";
    public static final String EXTRA_ALBUM = "album";
    public static final String EXTRA_PLAYING = "playing";
    public static final String EXTRA_POSITION = "position";
    public static final String EXTRA_DURATION = "duration";
    public static final String EXTRA_ARTWORK = "artwork";
    public static final String EXTRA_MODE = "mode";

    private static final String CHANNEL_ID = "musicdesk-playback";
    private static final int NOTIFICATION_ID = 7101;
    private MediaSession mediaSession;
    private String title = "MusicDesk";
    private String artist = "本地音乐播放器";
    private String album = "";
    private String artwork = "";
    private long position;
    private long duration;
    private boolean playing;
    private String mode = "sequential";
    private long updatedAt;
    private NativePlayback nativePlayback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable rememberRegularly = new Runnable() {
        @Override public void run() {
            remember();
            handler.postDelayed(this, REMEMBER_EVERY_MS);
        }
    };

    private boolean startNative() {
        if (nativePlayback != null) return true;
        PlaybackQueue queue = playing ? readQueue() : null;
        if (queue == null) return false;
        long now = position + SystemClock.elapsedRealtime() - updatedAt;
        nativePlayback = new NativePlayback(this, queue, now, this::showNative);
        showNative();
        handler.postDelayed(rememberRegularly, REMEMBER_EVERY_MS);
        return true;
    }

    private PlaybackQueue readQueue() {
        JSONObject data = PlaybackHandoff.read(PlaybackHandoff.queueFile(this));
        if (data == null) return null;
        try {
            JSONArray items = data.getJSONArray("tracks");
            List<PlaybackQueue.Track> tracks = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                tracks.add(new PlaybackQueue.Track(item.getString("uri"), item.optString("title"),
                        item.optString("artist"), item.optString("album")));
            }
            return new PlaybackQueue(tracks, data.getInt("index"), data.optString("mode"));
        } catch (JSONException | IllegalArgumentException unusable) { return null; }
    }

    private void stopNative() {
        handler.removeCallbacksAndMessages(null);
        if (nativePlayback != null) nativePlayback.release();
        nativePlayback = null;
        playing = false;
    }

    private final Runnable giveUp = () -> {
        remember();
        stopNative();
        stopForeground(true);
        stopSelf();
    };

    private void showNative() {
        if (nativePlayback == null) return;  // called back while it is still being created
        PlaybackQueue.Track track = nativePlayback.queue.current();
        boolean changed = !track.uri.equals(nativeUri);
        title = track.title;
        artist = track.artist;
        album = track.album;
        mode = nativePlayback.queue.mode();
        playing = nativePlayback.isPlaying();
        position = nativePlayback.position();
        duration = nativePlayback.duration();
        if (changed) {
            nativeUri = track.uri;
            artwork = "";
            loadArtwork(track.uri);
        }
        handler.removeCallbacks(giveUp);
        if (!playing) handler.postDelayed(giveUp, GIVE_UP_AFTER_PAUSE_MS);
        remember();
        updateSession();
        showForeground();
    }

    private String nativeUri = "";

    private void loadArtwork(String uri) {
        new Thread(() -> {
            String found = "";
            MediaMetadataRetriever reader = new MediaMetadataRetriever();
            try {
                reader.setDataSource(this, Uri.parse(uri));
                byte[] picture = reader.getEmbeddedPicture();
                if (picture != null && picture.length <= 8 * 1024 * 1024) {
                    found = "data:image/jpeg;base64," + Base64.encodeToString(picture, Base64.NO_WRAP);
                }
            } catch (RuntimeException ignored) {
                // The cover is optional.
            } finally {
                try { reader.release(); } catch (Exception ignored) { }
            }
            String cover = found;
            handler.post(() -> {
                if (nativePlayback == null || !uri.equals(nativeUri) || cover.isEmpty()) return;
                artwork = cover;
                updateSession();
                showForeground();
            });
        }, "musicdesk-cover").start();
    }

    /** Android may end the process at any moment, so the place in the song is written down regularly. */
    private void remember() {
        if (nativePlayback == null) return;
        try {
            PlaybackHandoff.write(PlaybackHandoff.stateFile(this), new JSONObject()
                    .put("uri", nativePlayback.queue.current().uri).put("position", nativePlayback.position() / 1000.0)
                    .put("playing", nativePlayback.isPlaying()).put("mode", nativePlayback.queue.mode())
                    .put("at", SystemClock.elapsedRealtime()).toString());
        } catch (JSONException ignored) { }
    }

    private void showForeground() {
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(NOTIFICATION_ID, notification);
    }

    @Override public void onTaskRemoved(Intent rootIntent) { startNative(); }

    @Override public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        mediaSession = new MediaSession(this, "MusicDesk");
        mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { sendCommand("play"); }
            @Override public void onPause() { sendCommand("pause"); }
            @Override public void onSkipToNext() { sendCommand("next"); }
            @Override public void onSkipToPrevious() { sendCommand("previous"); }
            @Override public void onSeekTo(long time) {
                if (nativePlayback != null) { nativePlayback.seekTo(time); return; }
                Intent intent = new Intent(ACTION_MEDIA_COMMAND).setPackage(getPackageName())
                        .putExtra(EXTRA_COMMAND, "seek_to").putExtra(EXTRA_POSITION, time);
                sendBroadcast(intent);
            }
            @Override public void onCustomAction(String action, Bundle extras) {
                if ("toggle_mode".equals(action)) sendCommand("toggle_mode");
            }
        });
        mediaSession.setActive(true);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_TAKE_OVER.equals(action)) {
            if (!startNative()) stopSelf();
        } else if (ACTION_HAND_BACK.equals(action)) {
            stopNative();
            PlaybackHandoff.stateFile(this).delete();
            stopForeground(true);
            stopSelf();
        } else if (ACTION_UPDATE.equals(action) && nativePlayback != null) {
            showForeground();  // a late report of the page that was just closed
        } else if (ACTION_UPDATE.equals(action)) {
            title = intent.getStringExtra(EXTRA_TITLE) == null ? "未知标题" : intent.getStringExtra(EXTRA_TITLE);
            artist = intent.getStringExtra(EXTRA_ARTIST) == null ? "未知歌手" : intent.getStringExtra(EXTRA_ARTIST);
            album = intent.getStringExtra(EXTRA_ALBUM) == null ? "" : intent.getStringExtra(EXTRA_ALBUM);
            artwork = intent.getStringExtra(EXTRA_ARTWORK) == null ? "" : intent.getStringExtra(EXTRA_ARTWORK);
            playing = intent.getBooleanExtra(EXTRA_PLAYING, false);
            position = Math.max(0, (long) (intent.getDoubleExtra(EXTRA_POSITION, 0) * 1000));
            duration = Math.max(0, (long) (intent.getDoubleExtra(EXTRA_DURATION, 0) * 1000));
            mode = intent.getStringExtra(EXTRA_MODE) == null ? "sequential" : intent.getStringExtra(EXTRA_MODE);
            updatedAt = SystemClock.elapsedRealtime();
            updateSession();
            showForeground();
            if (!playing && Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_DETACH);
        } else if (action != null && action.startsWith("com.musicdesk.android.CONTROL.")) {
            sendCommand(action.substring("com.musicdesk.android.CONTROL.".length()).toLowerCase());
        }
        return START_STICKY;
    }

    private void updateSession() {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
        Bitmap cover = decodeArtwork(artwork);
        if (cover != null) metadata.putBitmap(MediaMetadata.METADATA_KEY_ART, cover);
        mediaSession.setMetadata(metadata.build());
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO;
        PlaybackState.Builder state = new PlaybackState.Builder().setActions(actions)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position, playing ? 1f : 0f)
                .setBufferedPosition(duration);
        state.addCustomAction(new PlaybackState.CustomAction.Builder("toggle_mode", modeLabel(), modeIcon()).build());
        mediaSession.setPlaybackState(state.build());
    }

    private Bitmap decodeArtwork(String dataUrl) {
        int comma = dataUrl.indexOf(',');
        if (comma < 0 || !dataUrl.substring(0, comma).contains("base64")) return null;
        try {
            byte[] bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int sample = 1;
            while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > 512) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        } catch (IllegalArgumentException ignored) { return null; }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 1, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.ic_stat_music).setContentTitle(title).setContentText(artist)
                .setContentIntent(content).setOnlyAlertOnce(true).setOngoing(playing)
                .setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(action("previous", "上一首", android.R.drawable.ic_media_previous))
                .addAction(action(playing ? "pause" : "play", playing ? "暂停" : "播放",
                        playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play))
                .addAction(action("next", "下一首", android.R.drawable.ic_media_next))
                .addAction(action("toggle_mode", modeLabel(), modeIcon()));
        if (Build.VERSION.SDK_INT >= 24 && !album.isEmpty()) builder.setSubText(album);
        Bitmap cover = decodeArtwork(artwork);
        if (cover != null) builder.setLargeIcon(cover);
        if (Build.VERSION.SDK_INT >= 21) builder.setStyle(new Notification.MediaStyle()
                .setMediaSession(mediaSession.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        return builder.build();
    }

    private String modeLabel() {
        switch (mode) {
            case "repeat-one": return "单曲循环";
            case "repeat-all": return "列表循环";
            case "shuffle": return "随机播放";
            default: return "顺序播放";
        }
    }

    private int modeIcon() {
        switch (mode) {
            case "shuffle": return R.drawable.ic_playback_shuffle;
            case "repeat-one": return R.drawable.ic_playback_repeat_one;
            case "repeat-all": return R.drawable.ic_playback_repeat;
            default: return R.drawable.ic_playback_sequential;
        }
    }

    private Notification.Action action(String command, String label, int icon) {
        Intent intent = new Intent(this, MusicPlaybackService.class)
                .setAction("com.musicdesk.android.CONTROL." + command.toUpperCase());
        PendingIntent pending = PendingIntent.getService(this, command.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(icon, label, pending).build();
    }

    private void sendCommand(String command) {
        if (nativePlayback != null) {
            switch (command) {
                case "play": nativePlayback.play(); break;
                case "pause": nativePlayback.pause(); break;
                case "next": nativePlayback.next(false); break;
                case "previous": nativePlayback.previous(); break;
                case "toggle_mode": nativePlayback.queue.toggleMode(); showNative(); break;
                default: break;
            }
            return;
        }
        Intent intent = new Intent(ACTION_MEDIA_COMMAND).setPackage(getPackageName()).putExtra(EXTRA_COMMAND, command);
        sendBroadcast(intent);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "MusicDesk 播放控制", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("显示当前播放歌曲并提供耳机和通知栏控制");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        remember();
        stopNative();
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
            mediaSession = null;
        }
        super.onDestroy();
    }
}

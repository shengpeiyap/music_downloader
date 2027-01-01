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
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MusicPlaybackService extends Service {
    /** Orders for the native player; the queue itself is too large for an intent and comes as a file. */
    static final String ACTION_PLAY_QUEUE = "com.musicdesk.android.PLAY_QUEUE";
    static final String ACTION_RELOAD_QUEUE = "com.musicdesk.android.RELOAD_QUEUE";
    /** Puts EXTRA_SONG right after EXTRA_AFTER, or first when that is empty. Both are addresses, as the song may change meanwhile. */
    static final String ACTION_MOVE_SONG = "com.musicdesk.android.MOVE_SONG";
    /** EXTRA_SONGS is a JSON array: of songs as in a queue file here, and of addresses for removing. */
    static final String ACTION_PLAY_NEXT = "com.musicdesk.android.PLAY_NEXT";
    static final String ACTION_REMOVE_SONGS = "com.musicdesk.android.REMOVE_SONGS";
    static final String EXTRA_SONGS = "songs";
    static final String EXTRA_SONG = "song";
    static final String EXTRA_AFTER = "after";
    static final String ACTION_RELOAD_EQUALIZER = "com.musicdesk.android.RELOAD_EQUALIZER";
    static final String ACTION_RELOAD_INTERRUPTIONS = "com.musicdesk.android.RELOAD_INTERRUPTIONS";
    static final String ACTION_NATIVE_PLAY = "com.musicdesk.android.NATIVE_PLAY";
    static final String ACTION_NATIVE_PAUSE = "com.musicdesk.android.NATIVE_PAUSE";
    static final String ACTION_NATIVE_SEEK = "com.musicdesk.android.NATIVE_SEEK";
    /** What the buttons of the notification do, from a screen; also works when no player is running. */
    static final String ACTION_CONTROL = "com.musicdesk.android.NATIVE_CONTROL";
    /** Its EXTRA_POSITION is the duration for SleepTimer.set(). */
    static final String ACTION_SLEEP_TIMER = "com.musicdesk.android.SLEEP_TIMER";
    static final String ACTION_NATIVE_STOP = "com.musicdesk.android.NATIVE_STOP";
    /** Sent to the page whenever something changes; the state is JSON in EXTRA_STATE. */
    static final String ACTION_STATE = "com.musicdesk.android.PLAYBACK_STATE";
    static final String EXTRA_STATE = "state";
    private static final List<String> ORDERS = Arrays.asList(ACTION_PLAY_QUEUE, ACTION_RELOAD_QUEUE, ACTION_MOVE_SONG, ACTION_PLAY_NEXT, ACTION_REMOVE_SONGS, ACTION_RELOAD_EQUALIZER,
            ACTION_RELOAD_INTERRUPTIONS, ACTION_SLEEP_TIMER, ACTION_CONTROL,
            ACTION_NATIVE_PLAY, ACTION_NATIVE_PAUSE, ACTION_NATIVE_SEEK, ACTION_NATIVE_STOP);
    private static final long REST_AFTER_PAUSE_MS = 10 * 60_000L;
    private static final long REMEMBER_EVERY_MS = 5_000L;
    /** On a phone short of memory Android may take minutes to start the service again. */
    private static final long COME_BACK_MS = 5 * 60_000L;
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
    private String artist = "";
    private String album = "";
    private String artwork = "";
    private long position;
    private long duration;
    private boolean playing;
    private String mode = "sequential";
    private NativePlayback nativePlayback;
    /** Identifies what is in the actual queue's file, so that the page knows when to read it again. */
    private long order;
    /** The page's last queue that arrived here. */
    private long request;
    private PlaybackQueue savedQueue;
    private int savedChanges;
    /** Paused for long: the player is released, but the media session still takes the headset's buttons. */
    private boolean resting;
    private final SleepTimer sleep = new SleepTimer();
    private final Runnable checkSleep = this::checkSleep;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable rememberRegularly = new Runnable() {
        @Override public void run() {
            remember();
            handler.postDelayed(this, REMEMBER_EVERY_MS);
        }
    };

    /** Returns false when the order needed a running player or a queue and there is none. */
    private boolean obey(Intent intent) {
        long time = intent.getLongExtra(EXTRA_POSITION, 0);
        switch (intent.getAction()) {
            case ACTION_PLAY_QUEUE: return open(readRequest(), 0, null);
            case ACTION_NATIVE_PLAY:
                if (nativePlayback == null) {
                    PlaybackQueue last = readQueue();
                    JSONObject state = PlaybackStore.read(PlaybackStore.stateFile(this));
                    if (last != null && state != null) last.resumeAt(state.optString("uri"), state.optString("mode"));
                    return open(last, time, null);
                }
                nativePlayback.play();
                return true;
            case ACTION_NATIVE_PAUSE:
                if (nativePlayback != null) nativePlayback.pause();
                break;
            case ACTION_NATIVE_SEEK:
                if (nativePlayback != null) nativePlayback.seekTo(time);
                break;
            case ACTION_CONTROL:
                String command = String.valueOf(intent.getStringExtra(EXTRA_COMMAND));
                if (nativePlayback == null && command.startsWith("toggle_")) {
                    changeModeAtRest(command);
                    break;
                }
                if (nativePlayback == null && !openWhereItStopped(null)) return false;
                sendCommand(command);
                break;
            case ACTION_RELOAD_EQUALIZER:
                if (nativePlayback != null) nativePlayback.reloadEqualizer();
                break;
            case ACTION_RELOAD_INTERRUPTIONS:
                if (nativePlayback != null) {
                    nativePlayback.reloadInterruptions();
                    nativePlayback.refresh();
                }
                break;
            case ACTION_SLEEP_TIMER:
                sleep.set(time, System.currentTimeMillis());
                if (nativePlayback != null) showNative(); else tellPage();
                break;
            case ACTION_RELOAD_QUEUE:
                PlaybackQueue queue = readRequest();
                if (queue == null) break;
                if (nativePlayback != null) {
                    nativePlayback.replaceQueue(queue);
                    showNative();
                } else {
                    saveQueue(queue);
                    noteMode(queue.mode());
                }
                break;
            case ACTION_MOVE_SONG:
                PlaybackQueue moving = nativePlayback != null ? nativePlayback.queue() : readQueue();
                String song = intent.getStringExtra(EXTRA_SONG), after = intent.getStringExtra(EXTRA_AFTER);
                if (moving == null || song == null || after == null || !moving.move(song, after)) break;
                if (nativePlayback != null) showNative();
                else {
                    saveQueue(moving);
                    tellPage();
                }
                break;
            case ACTION_PLAY_NEXT:
                PlaybackQueue growing = nativePlayback != null ? nativePlayback.queue() : queueAtRest();
                if (growing == null) break;
                growing.playNext(PlaybackStore.toTracks(intent.getStringExtra(EXTRA_SONGS)));
                if (nativePlayback != null) showNative();
                else {
                    saveQueue(growing);
                    tellPage();
                }
                break;
            case ACTION_REMOVE_SONGS:
                if (removeSongs(PlaybackStore.toAddresses(intent.getStringExtra(EXTRA_SONGS)))) break;
                forgetQueue();
                sendBroadcast(new Intent(ACTION_STATE).setPackage(getPackageName())
                        .putExtra(EXTRA_STATE, "{\"uri\":\"\",\"playing\":false,\"mode\":\"" + mode + "\"}"));
                return false;
            default:
                forgetQueue();
                return false;
        }
        return nativePlayback != null || resting;
    }

    private void forgetQueue() {
        stopNative();
        resting = false;
        sleep.clear();
        PlaybackStore.stateFile(this).delete();
        PlaybackStore.actualQueueFile(this).delete();
        savedQueue = null;
    }

    /** Returns false when the queue would be empty. */
    private boolean removeSongs(java.util.Set<String> uris) {
        if (nativePlayback != null) return nativePlayback.remove(uris);
        PlaybackQueue queue = queueAtRest();
        if (queue == null) return true;
        PlaybackQueue.Removal removal = queue.remove(uris);
        if (removal == PlaybackQueue.Removal.NOTHING_LEFT) return false;
        saveQueue(queue);
        JSONObject state = PlaybackStore.read(PlaybackStore.stateFile(this));
        if (removal != PlaybackQueue.Removal.SAME_SONG && state != null) {
            PlaybackQueue.Track track = queue.current();
            try {
                state.put("uri", track.uri).put("position", 0).put("duration", 0).put("playing", false).remove("interrupted");
                PlaybackStore.write(PlaybackStore.stateFile(this), state.toString());
            } catch (JSONException impossible) { return true; }
            if (resting) {
                title = track.title;
                artist = track.artist;
                album = track.album;
                position = duration = 0;
                nativeUri = track.uri;
                artwork = "";
                loadArtwork(track.uri);
                updateSession();
                showForeground();
            }
        }
        tellPage();
        return true;
    }

    /** The queue while no player is running, at the song where the music stopped. */
    private PlaybackQueue queueAtRest() {
        PlaybackQueue queue = readQueue();
        JSONObject state = PlaybackStore.read(PlaybackStore.stateFile(this));
        if (queue == null || state == null) return null;
        queue.resumeAt(state.optString("uri"), state.optString("mode"));
        return queue;
    }

    private void changeModeAtRest(String command) {
        PlaybackQueue queue = queueAtRest();  // shuffling starts at the current song
        if (queue == null) return;
        if (command.equals("toggle_shuffle")) queue.toggleShuffle(); else queue.toggleRepeat();
        saveQueue(queue);
        noteMode(queue.mode());
        tellPage();
    }

    private boolean open(PlaybackQueue queue, long time, JSONObject interrupted) {
        if (queue == null) return nativePlayback != null;
        stopNative();
        resting = false;
        JSONObject last = sleep.active() ? null : PlaybackStore.read(PlaybackStore.stateFile(this));
        if (last != null) sleep.read(last.optString("sleep"));
        // Whoever starts the music after the timer has run out wants to hear it.
        if (sleep.due(System.currentTimeMillis())) sleep.clear();
        nativePlayback = new NativePlayback(this, queue, time, interrupted, sleep::endsWithSong, this::showNative);
        showNative();
        handler.postDelayed(rememberRegularly, REMEMBER_EVERY_MS);
        return true;
    }

    /** The player may have moved on since the page wrote the queue, so its own last state decides. */
    private boolean openWhereItStopped(JSONObject interrupted) {
        PlaybackQueue queue = readQueue();
        JSONObject state = PlaybackStore.read(PlaybackStore.stateFile(this));
        if (queue == null || state == null) return false;
        double seconds = 0;
        if (queue.resumeAt(state.optString("uri"), state.optString("mode"))) {
            seconds = state.optDouble("position", 0);
            // After the last song, "play" means from its beginning and not its last moment.
            double length = state.optDouble("duration", 0);
            if (length > 0 && seconds > length - 1) seconds = 0;
        }
        return open(queue, (long) (seconds * 1000), interrupted);
    }

    /**
     * Android ended the process to get memory, even though it was showing its notification, and has now
     * started the service again. Music that was playing a moment ago goes on, and music that
     * a call or another app had silenced goes on after that; otherwise wait for "play".
     */
    private boolean comeBack() {
        PlaybackQueue queue = PlaybackStore.enabled(this) ? readQueue() : null;
        JSONObject state = PlaybackStore.read(PlaybackStore.stateFile(this));
        if (queue == null || state == null || !queue.resumeAt(state.optString("uri"), state.optString("mode"))) return false;
        PlaybackQueue.Track track = queue.current();
        title = track.title;
        artist = track.artist;
        album = track.album;
        mode = queue.mode();
        position = (long) (state.optDouble("position", 0) * 1000);
        duration = (long) (state.optDouble("duration", 0) * 1000);
        resting = true;
        updateSession();
        try { showForeground(); }  // before the music: newer Android gives the sound only to visible services
        catch (IllegalStateException notAllowedNow) { return false; }
        nativeUri = track.uri;
        loadArtwork(track.uri);
        try {
            // The clock starts again with the phone, so a state from before that may look newer than now.
            long age = SystemClock.elapsedRealtime() - state.optLong("at");
            boolean recent = age >= 0 && age < COME_BACK_MS;
            // Nobody was there to pause the music when the headset went away.
            boolean wouldSurprise = state.optBoolean("headset") && !NativePlayback.usesHeadset(this);
            JSONObject interrupted = state.optJSONObject("interrupted");
            // A call that began while nobody was there: Android would let the music play over it.
            // A game may keep the voice mode on all day, so only a new one counts.
            if (interrupted == null && !state.optBoolean("voice") && NativePlayback.inVoiceMode(this)) {
                interrupted = new JSONObject().put("call", true);
            }
            // The timer may have run out while nobody was there to stop the music.
            sleep.read(state.optString("sleep"));
            boolean asleep = sleep.due(System.currentTimeMillis());
            if (asleep) sleep.clear();
            if (recent && !wouldSurprise && !asleep && (state.optBoolean("playing") || state.has("interrupted"))) openWhereItStopped(interrupted);
            else {
                // Decided once: it must not start at the next restart either.
                state.remove("interrupted");
                PlaybackStore.write(PlaybackStore.stateFile(this), state.put("playing", false).put("sleep", sleep.toString()).toString());
            }
        } catch (JSONException impossible) { /* stay paused */ }
        return true;
    }

    /** Fades the music out and stops it when the time has come. */
    private void checkSleep() {
        handler.removeCallbacks(checkSleep);
        if (nativePlayback == null) return;
        long now = System.currentTimeMillis();
        if (sleep.due(now)) {
            sleep.clear();
            nativePlayback.pause();  // comes back here through showNative()
            return;
        }
        nativePlayback.fade(sleep.volume(now));
        long wait = sleep.nextCheck(now);
        if (wait >= 0) handler.postDelayed(checkSleep, wait);
    }

    /** Without a player, the state file keeps the timer and the order of the songs for the next one. */
    private void tellPage() {
        if (savedQueue == null) readQueue();  // for its order, when this process has only just started
        JSONObject state = PlaybackStore.read(PlaybackStore.stateFile(this));
        if (state == null) return;
        try {
            PlaybackStore.write(PlaybackStore.stateFile(this), state.put("sleep", sleep.toString()).put("order", order).put("request", request).toString());
            sendBroadcast(new Intent(ACTION_STATE).setPackage(getPackageName())
                    .putExtra(EXTRA_STATE, state.put("playing", false).toString()));
        } catch (JSONException impossible) { /* no timer then */ }
    }

    /** The headset starts the music from the state file, so a mode chosen during a long pause belongs there. */
    private void noteMode(String chosen) {
        JSONObject state = PlaybackStore.read(PlaybackStore.stateFile(this));
        if (state == null) return;
        try { PlaybackStore.write(PlaybackStore.stateFile(this), state.put("mode", chosen).put("order", order).put("request", request).toString()); }
        catch (JSONException impossible) { return; }
        if (!resting) return;
        mode = chosen;
        updateSession();
        showForeground();
    }

    /** What the page asks for. From here on the player counts as having heard of it. */
    private PlaybackQueue readRequest() {
        JSONObject data = PlaybackStore.peek(PlaybackStore.queueFile(this));
        PlaybackQueue queue = PlaybackStore.toQueue(data);
        if (queue == null) return null;
        request = data.optLong("request");
        savedQueue = null;  // even if it is not taken over, the page has to hear what is played instead
        return queue;
    }

    /** The queue as it was last played. Before the first one, or when the file is damaged, the page's. */
    private PlaybackQueue readQueue() {
        JSONObject data = PlaybackStore.read(PlaybackStore.actualQueueFile(this));
        PlaybackQueue queue = PlaybackStore.toQueue(data);
        if (queue == null) return readRequest();
        order = data.optLong("order");
        request = data.optLong("request");
        savedQueue = queue;
        savedChanges = queue.changes();
        return queue;
    }

    private void saveQueue(PlaybackQueue queue) {
        if (queue == savedQueue && queue.changes() == savedChanges) return;
        order = Math.max(order + 1, System.currentTimeMillis());
        try { PlaybackStore.write(PlaybackStore.actualQueueFile(this), PlaybackStore.toJson(queue).put("order", order).put("request", request).toString()); }
        catch (JSONException impossible) { return; }
        savedQueue = queue;
        savedChanges = queue.changes();
    }

    private void stopNative() {
        handler.removeCallbacksAndMessages(null);
        if (nativePlayback != null) nativePlayback.release();
        nativePlayback = null;
        playing = false;
    }

    /**
     * Frees the decoder and the equalizer. The service stays: without a media session the headset could
     * not start the music again, because some phones then hand its buttons to a player of their own.
     */
    private final Runnable rest = () -> {
        remember();
        stopNative();
        resting = true;
    };

    private void end() {
        remember();
        stopNative();
        resting = false;
        stopForeground(true);
        stopSelf();
    }

    private void showNative() {
        if (nativePlayback == null) return;  // called back while it is still being created
        PlaybackQueue.Track track = nativePlayback.queue().current();
        boolean changed = !track.uri.equals(nativeUri);
        title = track.title;
        artist = track.artist;
        album = track.album;
        mode = nativePlayback.queue().mode();
        playing = nativePlayback.isPlaying();
        position = nativePlayback.position();
        duration = nativePlayback.duration();
        if (changed) {
            nativeUri = track.uri;
            artwork = "";
            loadArtwork(track.uri);
        }
        handler.removeCallbacks(rest);
        if (!playing && !nativePlayback.isInterrupted()) handler.postDelayed(rest, REST_AFTER_PAUSE_MS);
        saveQueue(nativePlayback.queue());  // before the page hears of it
        sendBroadcast(new Intent(ACTION_STATE).setPackage(getPackageName()).putExtra(EXTRA_STATE, remember()));
        updateSession();
        showForeground();
        checkSleep();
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
                if (nativePlayback == null && !resting || !uri.equals(nativeUri) || cover.isEmpty()) return;
                artwork = cover;
                updateSession();
                showForeground();
            });
        }, "musicdesk-cover").start();
    }

    /** Android may end the process at any moment, so the place in the song is written down regularly. */
    private String remember() {
        if (nativePlayback == null) return "";
        try {
            String state = new JSONObject()
                    .put("uri", nativePlayback.queue().current().uri).put("position", nativePlayback.position() / 1000.0)
                    .put("duration", nativePlayback.duration() / 1000.0)
                    .put("playing", nativePlayback.isPlaying()).put("mode", nativePlayback.queue().mode())
                    .put("order", order).put("request", request)
                    .put("at", SystemClock.elapsedRealtime()).put("time", System.currentTimeMillis())
                    .put("sleep", sleep.toString())
                    .put("headset", NativePlayback.usesHeadset(this)).put("voice", NativePlayback.inVoiceMode(this))
                    .putOpt("interrupted", nativePlayback.isInterrupted() ? nativePlayback.describeInterruption() : null).toString();
            PlaybackStore.write(PlaybackStore.stateFile(this), state);
            return state;
        } catch (JSONException impossible) { return ""; }
    }

    private void showForeground() {
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(NOTIFICATION_ID, notification);
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // Swiping the app away while the music is paused means that the user is done.
        if (resting || nativePlayback != null && !nativePlayback.isPlaying() && !nativePlayback.isInterrupted()) end();
    }

    @Override public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        artist = Texts.say(this, R.string.local_player);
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
                sendCommand(action);
            }
        });
        mediaSession.setActive(true);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            if (comeBack()) return START_STICKY;
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (action != null && ORDERS.contains(action)) {
            if (!obey(intent)) {
                stopForeground(true);
                stopSelf(startId);  // not when a newer order, such as "play", is already waiting
            }
        } else if (ACTION_UPDATE.equals(action) && nativePlayback != null) {
            showForeground();  // the page played a song of its own a moment ago
        } else if (ACTION_UPDATE.equals(action)) {
            title = intent.getStringExtra(EXTRA_TITLE) == null ? Texts.say(this, R.string.unknown_title) : intent.getStringExtra(EXTRA_TITLE);
            artist = intent.getStringExtra(EXTRA_ARTIST) == null ? Texts.say(this, R.string.unknown_artist) : intent.getStringExtra(EXTRA_ARTIST);
            album = intent.getStringExtra(EXTRA_ALBUM) == null ? "" : intent.getStringExtra(EXTRA_ALBUM);
            artwork = intent.getStringExtra(EXTRA_ARTWORK) == null ? "" : intent.getStringExtra(EXTRA_ARTWORK);
            playing = intent.getBooleanExtra(EXTRA_PLAYING, false);
            position = Math.max(0, (long) (intent.getDoubleExtra(EXTRA_POSITION, 0) * 1000));
            duration = Math.max(0, (long) (intent.getDoubleExtra(EXTRA_DURATION, 0) * 1000));
            mode = intent.getStringExtra(EXTRA_MODE) == null ? "sequential" : intent.getStringExtra(EXTRA_MODE);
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
        state.addCustomAction(new PlaybackState.CustomAction.Builder("toggle_shuffle", shuffleLabel(), shuffleIcon()).build());
        state.addCustomAction(new PlaybackState.CustomAction.Builder("toggle_repeat", repeatLabel(), repeatIcon()).build());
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
                .addAction(action("previous", Texts.say(this, R.string.previous), android.R.drawable.ic_media_previous))
                .addAction(action(playing ? "pause" : "play", Texts.say(this, playing ? R.string.pause : R.string.play),
                        playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play))
                .addAction(action("next", Texts.say(this, R.string.next), android.R.drawable.ic_media_next))
                .addAction(action("toggle_shuffle", shuffleLabel(), shuffleIcon()))
                .addAction(action("toggle_repeat", repeatLabel(), repeatIcon()));
        if (Build.VERSION.SDK_INT >= 24 && !album.isEmpty()) builder.setSubText(album);
        Bitmap cover = decodeArtwork(artwork);
        if (cover != null) builder.setLargeIcon(cover);
        if (Build.VERSION.SDK_INT >= 21) builder.setStyle(new Notification.MediaStyle()
                .setMediaSession(mediaSession.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        return builder.build();
    }

    private String shuffleLabel() { return Texts.say(this, mode.startsWith("shuffle") ? R.string.shuffle_on : R.string.shuffle_off); }

    private int shuffleIcon() {
        return mode.startsWith("shuffle") ? R.drawable.ic_playback_shuffle : R.drawable.ic_playback_shuffle_off;
    }

    private String repeatLabel() {
        return Texts.say(this, mode.endsWith("repeat-one") ? R.string.repeat_one
                : mode.endsWith("repeat-all") ? R.string.repeat_all : R.string.repeat_off);
    }

    private int repeatIcon() {
        return mode.endsWith("repeat-one") ? R.drawable.ic_playback_repeat_one
                : mode.endsWith("repeat-all") ? R.drawable.ic_playback_repeat : R.drawable.ic_playback_repeat_off;
    }

    private Notification.Action action(String command, String label, int icon) {
        Intent intent = new Intent(this, MusicPlaybackService.class)
                .setAction("com.musicdesk.android.CONTROL." + command.toUpperCase());
        PendingIntent pending = PendingIntent.getService(this, command.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(icon, label, pending).build();
    }

    private void sendCommand(String command) {
        if (resting) {
            if ("pause".equals(command) || command.startsWith("toggle_")) return;
            if (!openWhereItStopped(null)) { end(); return; }
            if ("play".equals(command)) return;  // opening starts the music
        }
        if (nativePlayback != null) {
            switch (command) {
                case "play": nativePlayback.play(); break;
                case "pause": nativePlayback.pause(); break;
                case "next": nativePlayback.next(false); break;
                case "previous": nativePlayback.previous(); break;
                case "toggle_shuffle": nativePlayback.queue().toggleShuffle(); showNative(); break;
                case "toggle_repeat": nativePlayback.queue().toggleRepeat(); showNative(); break;
                default: break;
            }
            return;
        }
        Intent intent = new Intent(ACTION_MEDIA_COMMAND).setPackage(getPackageName()).putExtra(EXTRA_COMMAND, command);
        sendBroadcast(intent);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, Texts.say(this, R.string.player_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(Texts.say(this, R.string.player_channel_text));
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

package com.musicdesk.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.json.JSONException;
import org.json.JSONObject;

/** Plays a queue with Android's own player, so that music needs no WebView. Main thread only. */
final class NativePlayback {
    interface Listener {
        void onChanged();
    }

    private static final AudioAttributes MUSIC = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    private static final float DUCKED = 0.2f;
    private static final long WATCH_MS = 2000;
    private static final long ACCEPT_OTHERS_MS = 5000;

    private PlaybackQueue queue;
    private final Context context;
    private final Listener listener;
    private final BooleanSupplier stopAfterSong;
    private float fade = 1;
    private final AudioManager audio;
    private final AudioManager.OnAudioFocusChangeListener focusListener = this::onFocusChange;
    private AudioFocusRequest focusRequest;
    private final int session;
    private final NativeEqualizer equalizer;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) { pause(); }
    };
    private MediaPlayer player;
    private boolean prepared;
    /** What the user asked for; an interruption may still keep the player silent for a while. */
    private boolean wanted;
    private final Interruptions interruptions = new Interruptions();
    private CallWatcher calls;
    private Object modeListener;
    private int quietChecks;
    private int usualOthers;
    /** After a restart during a call: only its end counts, as the game or app itself may go on making sounds. */
    private boolean ignoreOthers;
    private Object playersListener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable watch = this::watch;
    private final Runnable acceptOthers = () -> {
        if (interruptions.focus() == Interruptions.Focus.HELD) usualOthers = otherPlayers();
    };
    private long startAt;
    private int failures;

    /**
     * @param interrupted what describeInterruption() said before Android ended the last player, or null
     * @param stopAfterSong asked when a song has ended
     */
    NativePlayback(Context context, PlaybackQueue queue, long position, JSONObject interrupted, BooleanSupplier stopAfterSong,
                   Listener listener) {
        this.context = context;
        this.queue = queue;
        this.listener = listener;
        this.stopAfterSong = stopAfterSong;
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        IntentFilter noisy = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(unplugged, noisy, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(unplugged, noisy);
        // One session for all songs, so that the equalizer stays in place between them.
        session = audio.generateAudioSessionId();
        equalizer = new NativeEqualizer(session);
        reloadEqualizer();
        reloadInterruptions();
        if (Build.VERSION.SDK_INT >= 31) {
            AudioManager.OnModeChangedListener changed = mode -> { readAudioMode(); apply(); };
            audio.addOnModeChangedListener(context.getMainExecutor(), changed);
            modeListener = changed;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            usualOthers = otherPlayers();
            AudioManager.AudioPlaybackCallback changed = new AudioManager.AudioPlaybackCallback() {
                @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> ignored) { countUsualOthers(); }
            };
            audio.registerAudioPlaybackCallback(changed, handler);
            playersListener = changed;
        }
        readAudioMode();
        if (interrupted == null) wanted = requestFocus();
        else {
            // Asking for the sound now would take it from the call or app that still has it.
            ignoreOthers = interrupted.optBoolean("call");
            usualOthers = interrupted.optInt("others");
            interruptions.goOnWaiting(ignoreOthers);
            wanted = true;
        }
        open(position);
    }

    /** Whether the sound goes to something that only the user hears, or at least chose for the music. */
    static boolean usesHeadset(Context context) {
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (device.getType()) {
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_HEARING_AID:
                case AudioDeviceInfo.TYPE_BLE_HEADSET:
                    return true;
                default:
            }
        }
        return false;
    }

    static boolean inVoiceMode(Context context) {
        int mode = ((AudioManager) context.getSystemService(Context.AUDIO_SERVICE)).getMode();
        return mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_IN_CALL;
    }

    PlaybackQueue queue() { return queue; }

    /** Take over a new order without touching the song, unless the page is behind and means another one. */
    void replaceQueue(PlaybackQueue changed) { if (changed.current().uri.equals(queue.current().uri)) queue = changed; }

    /** Returns false when no song would be left; the music then has to be stopped. */
    boolean remove(java.util.Collection<String> uris) {
        switch (queue.remove(uris)) {
            case NOTHING_LEFT: return false;
            case SAME_SONG: listener.onChanged(); break;
            case FROM_THE_TOP: if (!queue.repeat().equals("repeat-all")) wanted = false;  // that was the end of the queue
            // fall through
            default: open(0);
        }
        return true;
    }

    void reloadEqualizer() { equalizer.apply(PlaybackStore.peek(PlaybackStore.equalizerFile(context))); }

    boolean isPlaying() { return wanted && !isInterrupted(); }
    /** Silent now, but the music goes on by itself afterwards. */
    boolean isInterrupted() { return wanted && interruptions.now() == Interruptions.Act.PAUSE; }
    JSONObject describeInterruption() throws JSONException {
        return new JSONObject().put("call", interruptions.causedByCall()).put("others", usualOthers);
    }
    long position() { return prepared ? player.getCurrentPosition() : startAt; }
    long duration() { return prepared ? Math.max(0, player.getDuration()) : 0; }

    void play() {
        boolean allowed = requestFocus();
        if (allowed) {
            interruptions.overrule();
            ignoreOthers = false;
        }
        wanted = allowed || interruptions.inCall();
        if (wanted && player == null) open(0);
        else apply();
    }

    void pause() {
        wanted = false;
        apply();
    }

    void seekTo(long position) {
        if (prepared) player.seekTo((int) position);
        else startAt = position;
        listener.onChanged();
    }

    /** 1 is the usual volume. A silent player keeps its volume until it starts again, or its last sounds would be loud. */
    void fade(float volume) {
        if (fade == volume) return;
        fade = volume;
        if (prepared && player.isPlaying()) setVolume();
    }

    private void setVolume() {
        float volume = interruptions.now() == Interruptions.Act.DUCK ? DUCKED * fade : fade;
        player.setVolume(volume, volume);
    }

    private void ended() {
        if (stopAfterSong.getAsBoolean()) wanted = false;  // the next song is opened, but waits for "play"
        next(true);
    }

    void next(boolean ended) {
        if (queue.next(ended)) open(0);
        else if (ended) pause();
    }

    void previous() {
        if (position() > 3000) seekTo(0);
        else if (queue.previous()) open(0);
    }

    void release() {
        closePlayer();
        equalizer.release();
        handler.removeCallbacksAndMessages(null);
        if (Build.VERSION.SDK_INT >= 26) audio.unregisterAudioPlaybackCallback((AudioManager.AudioPlaybackCallback) playersListener);
        if (calls != null) calls.stop();
        if (Build.VERSION.SDK_INT >= 31) audio.removeOnModeChangedListener((AudioManager.OnModeChangedListener) modeListener);
        context.unregisterReceiver(unplugged);
        if (Build.VERSION.SDK_INT >= 26) {
            if (focusRequest != null) audio.abandonAudioFocusRequest(focusRequest);
        } else audio.abandonAudioFocus(focusListener);
    }

    private void open(long position) {
        closePlayer();
        startAt = position;
        MediaPlayer opening = new MediaPlayer();
        player = opening;
        opening.setAudioAttributes(MUSIC);
        opening.setAudioSessionId(session);
        // The processor may sleep once the screen is off; only while a song plays does this keep it awake.
        opening.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK);
        opening.setOnPreparedListener(ready -> {
            if (ready != player) return;
            prepared = true;
            failures = 0;
            if (startAt > 0) ready.seekTo((int) startAt);
            apply();
        });
        opening.setOnCompletionListener(done -> { if (done == player) ended(); });
        opening.setOnErrorListener((broken, what, extra) -> {
            if (broken == player) skipBroken();
            return true;
        });
        try {
            opening.setDataSource(context, Uri.parse(queue.current().uri));
            opening.prepareAsync();
        } catch (Exception unreadable) {
            // Not from inside this call: a list of missing files would otherwise recurse.
            new Handler(Looper.getMainLooper()).post(() -> { if (opening == player) skipBroken(); });
        }
        listener.onChanged();
    }

    private void skipBroken() {
        closePlayer();
        // One missing file must not end the music, but a list of missing files must not loop forever.
        if (++failures < queue.size() && queue.next(false)) open(0);
        else pause();
    }

    private void closePlayer() {
        prepared = false;
        if (player != null) player.release();
        player = null;
    }

    private boolean requestFocus() {
        int result;
        if (Build.VERSION.SDK_INT >= 26) {
            if (focusRequest == null) focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(MUSIC).setOnAudioFocusChangeListener(focusListener).build();
            result = audio.requestAudioFocus(focusRequest);
        } else result = audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void onFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) interruptions.focus(Interruptions.Focus.HELD);
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) interruptions.focus(Interruptions.Focus.BRIEF);
        else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            interruptions.focus(Interruptions.Focus.GONE);
            // Android never says when this is over, so a paused song stays paused, and before Android 8
            // there is no way to find out either.
            if (interruptions.whenOthersPlay == Interruptions.Act.PAUSE || Build.VERSION.SDK_INT < 26) wanted = false;
        } else return;  // short sounds: Android lowers the music by itself
        readAudioMode();
        apply();
    }

    void reloadInterruptions() {
        JSONObject rules = PlaybackStore.peek(PlaybackStore.interruptionsFile(context));
        if (rules == null) rules = new JSONObject();
        interruptions.whenRinging = Interruptions.act(rules.optString("ringing"), Interruptions.Act.PLAY);
        interruptions.whenOthersPlay = Interruptions.act(rules.optString("others"), Interruptions.Act.PAUSE);
        if (calls != null) calls.stop();
        interruptions.phone(false, false);
        // The sound system does not mention a muted ringing phone; only the phone itself does.
        calls = interruptions.whenRinging == Interruptions.Act.PLAY ? null : CallWatcher.start(context, (ringing, inCall) -> {
            interruptions.phone(ringing, inCall);
            apply();
        });
    }

    private void readAudioMode() {
        int mode = audio.getMode();
        interruptions.audioMode(mode == AudioManager.MODE_RINGTONE, mode == AudioManager.MODE_IN_CALL,
                mode == AudioManager.MODE_IN_COMMUNICATION);
    }

    void refresh() { apply(); }

    /** Make the player do what the user wants and the interruptions allow. */
    private void apply() {
        Interruptions.Act act = interruptions.now();
        if (prepared) {
            setVolume();
            boolean play = wanted && act != Interruptions.Act.PAUSE;
            if (play && !player.isPlaying()) player.start();
            else if (!play && player.isPlaying()) player.pause();
        }
        handler.removeCallbacks(watch);
        if (wanted && (interruptions.focus() == Interruptions.Focus.GONE || Build.VERSION.SDK_INT < 31)) {
            handler.postDelayed(watch, WATCH_MS);
        }
        listener.onChanged();
    }

    /** For what Android does not report: the end of another app's music, and calls before Android 12. */
    private void watch() {
        Interruptions.Act before = interruptions.now();
        readAudioMode();
        if (interruptions.focus() == Interruptions.Focus.GONE) {
            quietChecks = !interruptions.inCall() && (ignoreOthers || othersAreQuiet()) ? quietChecks + 1 : 0;
            // Twice in a row, because the other app may just be between two songs. Asking for the sound
            // again matters: without it Android would not tell about the next interruption.
            if (quietChecks >= 2) {
                quietChecks = 0;
                if (requestFocus()) {
                    interruptions.focus(Interruptions.Focus.HELD);
                    ignoreOthers = false;
                }
            }
        }
        if (interruptions.now() != before || interruptions.focus() == Interruptions.Focus.HELD) apply();
        else handler.postDelayed(watch, WATCH_MS);
    }

    private boolean othersAreQuiet() { return Build.VERSION.SDK_INT >= 26 && otherPlayers() <= usualOthers; }

    private int otherPlayers() {
        int playing = prepared && player.isPlaying() ? -1 : 0;
        for (AudioPlaybackConfiguration active : audio.getActivePlaybackConfigurations()) {
            int usage = active.getAudioAttributes().getUsage();
            if (usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME || usage == AudioAttributes.USAGE_UNKNOWN) playing++;
        }
        return Math.max(0, playing);
    }

    /**
     * Some apps keep a silent player running all day, so "nobody else plays" may never come true.
     * What counts is how many there are while the music has the sound for itself. A new one is only
     * accepted after a while: it may belong to the app that is about to interrupt.
     */
    private void countUsualOthers() {
        if (interruptions.focus() != Interruptions.Focus.HELD) return;
        int now = otherPlayers();
        handler.removeCallbacks(acceptOthers);
        if (now < usualOthers) usualOthers = now;
        else if (now > usualOthers) handler.postDelayed(acceptOthers, ACCEPT_OTHERS_MS);
    }
}

package com.musicdesk.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

/** Plays a queue with Android's own player, so that music needs no WebView. Main thread only. */
final class NativePlayback {
    interface Listener {
        void onChanged();
    }

    private static final AudioAttributes MUSIC = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    private PlaybackQueue queue;
    private final Context context;
    private final Listener listener;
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
    private boolean wantsToPlay;
    private boolean resumeAfterInterruption;
    private long startAt;
    private int failures;

    NativePlayback(Context context, PlaybackQueue queue, long position, Listener listener) {
        this.context = context;
        this.queue = queue;
        this.listener = listener;
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        IntentFilter noisy = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(unplugged, noisy, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(unplugged, noisy);
        // One session for all songs, so that the equalizer stays in place between them.
        session = audio.generateAudioSessionId();
        equalizer = new NativeEqualizer(session);
        reloadEqualizer();
        wantsToPlay = requestFocus();
        open(position);
    }

    PlaybackQueue queue() { return queue; }

    /** Take over a new order without touching the song, unless the page is behind and means another one. */
    void replaceQueue(PlaybackQueue changed) {
        if (!changed.current().uri.equals(queue.current().uri)) return;
        queue = changed;
        listener.onChanged();
    }

    void reloadEqualizer() { equalizer.apply(PlaybackStore.read(PlaybackStore.equalizerFile(context))); }

    boolean isPlaying() { return wantsToPlay; }
    long position() { return prepared ? player.getCurrentPosition() : startAt; }
    long duration() { return prepared ? Math.max(0, player.getDuration()) : 0; }

    void play() {
        resumeAfterInterruption = false;
        wantsToPlay = requestFocus();
        if (wantsToPlay && player == null) open(0);
        else if (wantsToPlay && prepared) player.start();
        listener.onChanged();
    }

    void pause() {
        resumeAfterInterruption = false;
        hold();
    }

    void seekTo(long position) {
        if (prepared) player.seekTo((int) position);
        else startAt = position;
        listener.onChanged();
    }

    void next(boolean ended) {
        if (queue.next(ended)) open(0);
        else if (ended) hold();
    }

    void previous() {
        if (position() > 3000) seekTo(0);
        else if (queue.previous()) open(0);
    }

    void release() {
        closePlayer();
        equalizer.release();
        context.unregisterReceiver(unplugged);
        if (Build.VERSION.SDK_INT >= 26) {
            if (focusRequest != null) audio.abandonAudioFocusRequest(focusRequest);
        } else audio.abandonAudioFocus(focusListener);
    }

    private void hold() {
        wantsToPlay = false;
        if (prepared && player.isPlaying()) player.pause();
        listener.onChanged();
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
            if (wantsToPlay) ready.start();
            listener.onChanged();
        });
        opening.setOnCompletionListener(done -> { if (done == player) next(true); });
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
        else hold();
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
        if (change == AudioManager.AUDIOFOCUS_LOSS) pause();
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && wantsToPlay) {
            hold();
            resumeAfterInterruption = true;
        } else if (change == AudioManager.AUDIOFOCUS_GAIN && resumeAfterInterruption) play();
    }
}

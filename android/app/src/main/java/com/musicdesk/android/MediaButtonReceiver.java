package com.musicdesk.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.KeyEvent;

/**
 * Headset buttons while no player is running. A paused player ends itself after a while to save memory,
 * and Android may end it too; without this the headset could stop the music but not start it again.
 */
public final class MediaButtonReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) return;
        KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (key == null || key.getAction() != KeyEvent.ACTION_DOWN || key.getRepeatCount() > 0) return;
        int code = key.getKeyCode();
        // Without a player there is nothing to pause or skip, and headsets send "pause" when taken off.
        if (code != KeyEvent.KEYCODE_MEDIA_PLAY && code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                && code != KeyEvent.KEYCODE_HEADSETHOOK) return;
        if (!PlaybackStore.canResume(context)) return;
        Intent resume = new Intent(context, MusicPlaybackService.class).setAction(MusicPlaybackService.ACTION_RESUME);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(resume);
            else context.startService(resume);
        } catch (IllegalStateException notAllowedNow) { /* Android decides; the app itself still works */ }
    }
}

package com.musicdesk.android;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;

/** Reports ringing and running phone calls, but never who is calling. Without the permission it does nothing. */
final class CallWatcher {
    interface Listener { void onCallState(boolean ringing, boolean inCall); }

    private final TelephonyManager phone;
    private final Runnable unregister;

    static boolean allowed(Context context) {
        return context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    /** Returns null when calls cannot be watched. */
    static CallWatcher start(Context context, Listener listener) {
        TelephonyManager phone = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
        if (phone == null || !allowed(context)) return null;
        try { return new CallWatcher(context, phone, listener); }
        catch (RuntimeException refused) { return null; }
    }

    private CallWatcher(Context context, TelephonyManager phone, Listener listener) {
        this.phone = phone;
        unregister = Build.VERSION.SDK_INT >= 31 ? Modern.register(context, phone, listener) : register(listener);
    }

    void stop() { unregister.run(); }

    @SuppressWarnings("deprecation")
    private Runnable register(Listener listener) {
        PhoneStateListener old = new PhoneStateListener() {
            @Override public void onCallStateChanged(int state, String hiddenNumber) { report(listener, state); }
        };
        phone.listen(old, PhoneStateListener.LISTEN_CALL_STATE);
        return () -> phone.listen(old, PhoneStateListener.LISTEN_NONE);
    }

    private static void report(Listener listener, int state) {
        listener.onCallState(state == TelephonyManager.CALL_STATE_RINGING, state == TelephonyManager.CALL_STATE_OFFHOOK);
    }

    /** A class of its own: phones before Android 12 do not know TelephonyCallback and must not load it. */
    private static final class Modern extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        private final Listener listener;
        private Modern(Listener listener) { this.listener = listener; }

        static Runnable register(Context context, TelephonyManager phone, Listener listener) {
            Modern callback = new Modern(listener);
            phone.registerTelephonyCallback(context.getMainExecutor(), callback);
            return () -> phone.unregisterTelephonyCallback(callback);
        }

        @Override public void onCallStateChanged(int state) { report(listener, state); }
    }
}

package com.musicdesk.android;

/** Decides what the music does while a phone rings, a call runs or another app plays. No Android in here. */
final class Interruptions {
    enum Act { PLAY, DUCK, PAUSE }
    /** HELD: nobody else wants to be heard. BRIEF: Android will tell when it is over. GONE: it will not. */
    enum Focus { HELD, BRIEF, GONE }

    Act whenRinging = Act.PLAY;
    Act whenOthersPlay = Act.PAUSE;
    private Focus focus = Focus.HELD;
    private boolean ringMode, callMode, voiceMode, phoneRings, phoneCall, ringOverruled;

    /** What the sound system says; it stays silent about a ringing phone that is muted. */
    void audioMode(boolean ringing, boolean inCall, boolean inVoiceChat) {
        ringMode = ringing;
        callMode = inCall;
        voiceMode = inVoiceChat;
        forgetOldRing();
    }

    /** What the phone itself says; needs the user's permission. */
    void phone(boolean ringing, boolean inCall) {
        phoneRings = ringing;
        phoneCall = inCall;
        forgetOldRing();
    }

    void focus(Focus now) { focus = now; }
    Focus focus() { return focus; }

    /** The user pressed play although the phone rings. */
    void overrule() {
        focus = Focus.HELD;
        ringOverruled = ringMode || phoneRings;
    }

    boolean inCall() {
        // Games keep the voice mode on all the time; it is a call only when it also asks for the sound.
        return callMode || phoneCall || (voiceMode && focus != Focus.HELD);
    }

    Act now() {
        if (inCall()) return Act.PAUSE;
        if ((ringMode || phoneRings) && !ringOverruled) return whenRinging;
        return focus == Focus.HELD ? Act.PLAY : whenOthersPlay;
    }

    static Act act(String name, Act otherwise) {
        for (Act act : Act.values()) if (act.name().equalsIgnoreCase(name)) return act;
        return otherwise;
    }

    private void forgetOldRing() { if (!ringMode && !phoneRings) ringOverruled = false; }
}

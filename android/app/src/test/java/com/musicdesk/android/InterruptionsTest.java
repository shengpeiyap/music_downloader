package com.musicdesk.android;

import static com.musicdesk.android.Interruptions.Act.DUCK;
import static com.musicdesk.android.Interruptions.Act.PAUSE;
import static com.musicdesk.android.Interruptions.Act.PLAY;
import static org.junit.Assert.assertEquals;

import com.musicdesk.android.Interruptions.Focus;
import org.junit.Test;

public class InterruptionsTest {
    private final Interruptions state = new Interruptions();

    @Test public void defaultsKeepPlayingWhileRingingAndPauseForOthers() {
        state.phone(true, false);
        assertEquals(PLAY, state.now());
        state.phone(false, false);
        state.focus(Focus.BRIEF);
        assertEquals(PAUSE, state.now());
        state.focus(Focus.HELD);
        assertEquals(PLAY, state.now());
    }

    @Test public void ringingFollowsItsOwnRuleEvenWhenTheRingtoneTakesTheSound() {
        state.whenRinging = DUCK;
        state.focus(Focus.BRIEF);
        state.audioMode(true, false, false);
        assertEquals(DUCK, state.now());
    }

    @Test public void anAnsweredCallAlwaysPauses() {
        state.whenOthersPlay = PLAY;
        state.phone(true, false);
        state.phone(false, true);
        assertEquals(PAUSE, state.now());
        state.phone(false, false);
        state.audioMode(false, true, false);
        assertEquals(PAUSE, state.now());
        state.audioMode(false, false, true);
        state.focus(Focus.BRIEF);
        assertEquals(PAUSE, state.now());
    }

    @Test public void aGameWithVoiceChatIsNoCall() {
        state.audioMode(false, false, true);
        assertEquals(PLAY, state.now());
    }

    @Test public void playOverrulesOnlyThisRing() {
        state.whenRinging = PAUSE;
        state.phone(true, false);
        assertEquals(PAUSE, state.now());
        state.overrule();
        assertEquals(PLAY, state.now());
        state.phone(false, false);
        state.phone(true, false);
        assertEquals(PAUSE, state.now());
    }

    @Test public void unknownRulesFallBack() {
        assertEquals(DUCK, Interruptions.act("duck", PLAY));
        assertEquals(PLAY, Interruptions.act("", PLAY));
    }
}

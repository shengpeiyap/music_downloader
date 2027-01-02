package com.musicdesk.android;

import android.content.Context;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.Locale;

/** The lyrics in "now playing", in the place of the cover: follow the song, and a tap on a line goes there. */
final class LyricsPanel {
    /** After a look around the lyrics go back to the line being sung. */
    private static final long LOOK_AROUND_MS = 4000;
    private static final int SCROLL_MS = 350;

    private final NativeShell shell;
    private final Ui ui;
    final LinearLayout view;
    private final ListView list;
    private final TextView message, translation, shiftState;
    private final LinearLayout bar, timing;
    private Lyrics lyrics = Lyrics.NONE;
    private String key = "", timingKey = "";
    /** Shown this much later than written; below zero for earlier. */
    private int shift;
    private int current = -1;
    private boolean translate, lookingAround, touching;
    private long followAgain;

    LyricsPanel(NativeShell shell, Ui ui) {
        this.shell = shell;
        this.ui = ui;
        view = ui.stack(LinearLayout.VERTICAL);
        translation = ui.button(R.string.translation, false, shell::toggleTranslation);
        timing = ui.stack(LinearLayout.HORIZONTAL);
        timing.addView(shiftButton(R.string.lyrics_minus, R.string.lyrics_earlier, -LyricsTiming.STEP_MS));
        shiftState = ui.text(13, Ui.MUTED, false);
        shiftState.setGravity(Gravity.CENTER);
        shiftState.setMinHeight(ui.dp(Ui.TOUCH));
        shiftState.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        shiftState.setBackground(ui.touchable(ui.box(0, 12)));
        shiftState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        timing.addView(shiftState);
        timing.addView(shiftButton(R.string.lyrics_plus, R.string.lyrics_later, LyricsTiming.STEP_MS));
        // With large letters the two do not fit next to each other.
        boolean large = ui.context.getResources().getConfiguration().fontScale > 1.15f;
        bar = ui.stack(large ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        bar.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        bar.addView(timing);
        if (!large) bar.addView(new View(ui.context), ui.size(0, 1, 1));
        bar.addView(translation, ui.size(Ui.WRAP, Ui.WRAP, 0));
        view.addView(bar, ui.size(Ui.FILL, Ui.WRAP, 0));

        FrameLayout place = new FrameLayout(ui.context);
        list = new ListView(ui.context);
        list.setDivider(null);
        list.setSelector(ui.touchable(ui.box(0, 12)));
        list.setVerticalScrollBarEnabled(false);
        list.setVerticalFadingEdgeEnabled(true);
        list.setFadingEdgeLength(ui.dp(40));
        list.setClipToPadding(false);
        list.setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(64));
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, row, line, id) -> {
            lookingAround = false;
            shell.playFrom(Math.max(0, lyrics.lines.get(line).time + shift / 1000.0));
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView scrolled, int state) {
                // Its own scrolling only ever reports "fling" and "idle".
                if (state == SCROLL_STATE_TOUCH_SCROLL) lookingAround = touching = true;
                else if (state == SCROLL_STATE_IDLE) {
                    touching = false;
                    followAgain = SystemClock.elapsedRealtime() + LOOK_AROUND_MS;
                }
            }
            @Override public void onScroll(AbsListView scrolled, int first, int visible, int all) { }
        });
        // Shown for the first time, or the phone was turned.
        list.addOnLayoutChangeListener((changed, left, top, end, bottom, oldLeft, oldTop, oldEnd, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop && bottom > top) list.post(() -> follow(true));
        });
        place.addView(list);
        message = ui.text(15, Ui.MUTED, false);
        message.setGravity(Gravity.CENTER);
        message.setPadding(ui.dp(32), 0, ui.dp(32), 0);
        place.addView(message, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        view.addView(place, ui.size(Ui.FILL, 0, 1));
        say(0);
    }

    private void say(int text) {
        message.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
        if (text != 0) message.setText(ui.say(text));
    }

    /** Returns whether these lyrics still have to be read. Nothing of the song before stays visible meanwhile. */
    boolean expect(String newKey) {
        if (newKey.equals(key)) return false;
        key = newKey;
        show(Lyrics.NONE);
        say(R.string.lyrics_reading);
        return true;
    }

    private TextView shiftButton(int text, int meaning, int by) {
        TextView button = ui.button(text, false, () -> shift(LyricsTiming.moved(shift, by)));
        button.setContentDescription(ui.say(meaning));
        return button;
    }

    private void shift(int wanted) {
        if (!LyricsTimingStore.get(ui.context).set(timingKey, wanted)) {
            shell.say(ui.say(R.string.not_saved));
            return;
        }
        shift = wanted;
        followAgain = 0;  // the change is seen at the line being sung
        showShift();
        shell.lyricsMoved();
    }

    private void showShift() {
        String seconds = String.format(Locale.ROOT, "%.1f", Math.abs(shift) / 1000.0);
        String state = shift == 0 ? ui.say(R.string.lyrics_timing) : ui.say(shift < 0 ? R.string.lyrics_are_earlier : R.string.lyrics_are_later, seconds);
        shiftState.setText(shift == 0 ? state : state + " \u2715");
        shiftState.setContentDescription(shift == 0 ? state : state + ui.say(R.string.lyrics_timing_reset));
        shiftState.setTextColor(shift == 0 ? Ui.MUTED : Ui.GREEN);
        shiftState.setOnClickListener(shift == 0 ? null : tapped -> shift(0));
        shiftState.setClickable(shift != 0);
    }

    /**
     * @param text "" when the song has none, null when it could not be read
     * @param path of the song, "" when it is not in the library
     */
    void showText(String text, String uri, String path) {
        timingKey = text == null ? "" : LyricsTiming.key(uri, path, text);
        show(text == null ? Lyrics.NONE : new Lyrics(text));
        say(text == null ? R.string.lyrics_unreadable : lyrics.lines.isEmpty() ? R.string.lyrics_none : 0);
        if (text == null) key = "";  // opening them again tries again
    }

    private void show(Lyrics shown) {
        lyrics = shown;
        shift = lyrics.timed ? LyricsTimingStore.get(ui.context).of(timingKey) : 0;
        showShift();
        timing.setVisibility(lyrics.timed ? View.VISIBLE : View.GONE);
        current = -1;
        lookingAround = touching = false;
        translation.setVisibility(lyrics.translated() ? View.VISIBLE : View.GONE);
        rows.notifyDataSetChanged();
        list.setSelection(0);
    }

    void setTranslate(boolean on) {
        translation.setText(ui.say(on ? R.string.translation_on : R.string.translation_off));
        translation.setTextColor(on ? Ui.GREEN : Ui.MUTED);
        if (on == translate) return;
        translate = on;
        rows.notifyDataSetChanged();
        list.post(() -> follow(true));  // the lines have other heights now
    }

    void showTime(double seconds) {
        int line = lyrics.at(seconds - shift / 1000.0);
        boolean back = lookingAround && !touching && SystemClock.elapsedRealtime() >= followAgain;
        if (back) lookingAround = false;
        if (line == current && !back) return;
        // Only the two lines that change: a full refresh would take away a tap that is going on.
        int before = current;
        current = line;
        paintLine(before);
        paintLine(line);
        follow(false);
    }

    double untilNext(double seconds) { return lyrics.untilNext(seconds - shift / 1000.0); }

    private void follow(boolean atOnce) {
        // A screen reader moves through the lines itself.
        if (lookingAround || !lyrics.timed || list.getHeight() == 0
                || ((AccessibilityManager) ui.context.getSystemService(Context.ACCESSIBILITY_SERVICE)).isTouchExplorationEnabled()) return;
        int line = Math.max(0, current);
        View row = list.getChildAt(line - list.getFirstVisiblePosition());
        int from = list.getHeight() * 2 / 5 - (row == null ? ui.dp(28) : row.getHeight() / 2) - list.getPaddingTop();
        boolean far = Math.abs(line - list.getFirstVisiblePosition()) > 20;
        if (atOnce || far) list.setSelectionFromTop(line, from);
        else list.smoothScrollToPositionFromTop(line, from, SCROLL_MS);
    }

    private void paintLine(int line) {
        View row = list.getChildAt(line - list.getFirstVisiblePosition());
        if (line >= 0 && row != null) paint((LinearLayout) row, line);
    }

    private void paint(LinearLayout row, int line) {
        int color = !lyrics.timed ? Ui.TEXT : line == current ? Ui.GREEN : Ui.MUTED;
        ((TextView) row.getChildAt(0)).setTextColor(color);
        ((TextView) row.getChildAt(1)).setTextColor(color);
    }

    private final BaseAdapter rows = new BaseAdapter() {
        @Override public int getCount() { return lyrics.lines.size(); }
        @Override public Object getItem(int line) { return lyrics.lines.get(line); }
        @Override public long getItemId(int line) { return line; }
        @Override public boolean areAllItemsEnabled() { return lyrics.timed; }
        @Override public boolean isEnabled(int line) { return lyrics.timed; }

        @Override public View getView(int place, View old, ViewGroup parent) {
            LinearLayout row = (LinearLayout) old;
            if (row == null) {
                row = ui.stack(LinearLayout.VERTICAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(ui.dp(Ui.TOUCH));
                row.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
                row.addView(ui.text(20, Ui.TEXT, true));
                row.addView(ui.text(15, Ui.TEXT, false));
            }
            Lyrics.Line line = lyrics.lines.get(place);
            ((TextView) row.getChildAt(0)).setText(line.text);
            TextView below = (TextView) row.getChildAt(1);
            below.setVisibility(translate && !line.translations.isEmpty() ? View.VISIBLE : View.GONE);
            below.setText(TextUtils.join("\n", line.translations));
            paint(row, place);
            return row;
        }
    };
}

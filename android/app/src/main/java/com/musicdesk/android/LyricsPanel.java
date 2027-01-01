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

/** The lyrics in "now playing", in the place of the cover: follow the song, and a tap on a line goes there. */
final class LyricsPanel {
    /** After a look around the lyrics go back to the line being sung. */
    private static final long LOOK_AROUND_MS = 4000;
    private static final int SCROLL_MS = 350;

    private final NativeShell shell;
    private final Ui ui;
    final LinearLayout view;
    private final ListView list;
    private final TextView message, translation;
    private Lyrics lyrics = Lyrics.NONE;
    private String key = "";
    private int current = -1;
    private boolean translate, lookingAround, touching;
    private long followAgain;

    LyricsPanel(NativeShell shell, Ui ui) {
        this.shell = shell;
        this.ui = ui;
        view = ui.stack(LinearLayout.VERTICAL);
        translation = ui.button(R.string.translation, false, shell::toggleTranslation);
        LinearLayout.LayoutParams right = ui.size(Ui.WRAP, Ui.WRAP, 0);
        right.gravity = Gravity.END;
        right.rightMargin = ui.dp(20);
        view.addView(translation, right);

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
            shell.playFrom(lyrics.lines.get(line).time);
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

    /** @param text "" when the song has none, null when it could not be read */
    void showText(String text) {
        show(text == null ? Lyrics.NONE : new Lyrics(text));
        say(text == null ? R.string.lyrics_unreadable : lyrics.lines.isEmpty() ? R.string.lyrics_none : 0);
        if (text == null) key = "";  // opening them again tries again
    }

    private void show(Lyrics shown) {
        lyrics = shown;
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
        int line = lyrics.at(seconds);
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

    double untilNext(double seconds) { return lyrics.untilNext(seconds); }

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

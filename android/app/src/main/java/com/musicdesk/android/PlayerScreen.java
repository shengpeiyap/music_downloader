package com.musicdesk.android;

import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;

/** "Now playing" over the whole screen. Buttons only send orders; what they look like follows the player's reports. */
final class PlayerScreen {
    private static final int[] SLEEP_MINUTES = {15, 30, 60};

    private final NativeShell shell;
    private final Ui ui;
    final LinearLayout view;
    private final LinearLayout halves, lower;
    private final ImageView cover;
    private final TextView heading, title, artist, passed, length;
    private final ImageButton sleep, more, heart, shuffle, play, repeat;
    private final View shuffleDot, repeatDot;
    private final SeekBar seek;
    private final FrameLayout stage;
    private final TextView words;
    final LyricsPanel lyrics;
    private boolean dragging;

    PlayerScreen(NativeShell shell, Ui ui) {
        this.shell = shell;
        this.ui = ui;
        view = ui.stack(LinearLayout.VERTICAL);
        view.setBackgroundColor(Ui.BACKGROUND);
        // Taps must not reach the list below. Being clickable would do that too, but then a finger on an empty
        // place counts as pressing everything that is no button, and the dot of the progress bar jumps.
        view.setOnTouchListener((touched, event) -> true);

        LinearLayout top = ui.stack(LinearLayout.HORIZONTAL);
        top.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        ImageButton collapse = ui.icon(R.drawable.ic_ui_collapse, Ui.TEXT, shell::closePlayer);
        collapse.setContentDescription(ui.say(R.string.collapse));
        top.addView(collapse, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        top.addView(new View(ui.context), ui.size(Ui.TOUCH, 1, 0));  // keeps the heading in the middle
        heading = ui.line(15, Ui.MUTED, true);
        heading.setGravity(Gravity.CENTER);
        top.addView(heading, ui.size(0, Ui.WRAP, 1));
        sleep = ui.icon(R.drawable.ic_ui_sleep, Ui.TEXT, this::showSleepMenu);
        top.addView(sleep, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        more = ui.icon(R.drawable.ic_ui_more, Ui.TEXT, this::showMenu);
        more.setContentDescription(ui.say(R.string.song_menu));
        top.addView(more, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        view.addView(top, ui.size(Ui.FILL, 56, 0));

        halves = new LinearLayout(ui.context);
        cover = ui.cover(16);
        stage = new FrameLayout(ui.context);
        stage.setPadding(ui.dp(32), ui.dp(8), ui.dp(32), ui.dp(8));
        stage.addView(cover, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL, Gravity.CENTER));
        lyrics = new LyricsPanel(shell, ui);
        FrameLayout upper = new FrameLayout(ui.context);
        upper.addView(stage);
        upper.addView(lyrics.view);
        halves.addView(upper);

        lower = ui.stack(LinearLayout.VERTICAL);
        lower.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout name = ui.stack(LinearLayout.HORIZONTAL);
        name.setPadding(ui.dp(12), ui.dp(8), 0, ui.dp(8));
        LinearLayout names = ui.stack(LinearLayout.VERTICAL);
        title = ui.text(22, Ui.TEXT, true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        artist = ui.line(15, Ui.MUTED, false);
        names.addView(title);
        names.addView(artist);
        name.addView(names, ui.size(0, Ui.WRAP, 1));
        heart = ui.icon(R.drawable.ic_ui_heart, Ui.TEXT, () -> shell.toggleFavorite(shell.currentUri()));
        name.addView(heart, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        lower.addView(name);

        seek = new SeekBar(ui.context);
        seek.setMinimumHeight(ui.dp(Ui.TOUCH));
        seek.setProgressTintList(ColorStateList.valueOf(Ui.GREEN));
        seek.setThumbTintList(ColorStateList.valueOf(Ui.GREEN));
        seek.setContentDescription(ui.say(R.string.position));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean byUser) {
                if (!byUser) return;
                passed.setText(ShownPlayback.clock(value / 1000.0));
                if (!dragging) shell.seek(value / 1000.0);  // moved with the keys of a screen reader
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                shell.seek(bar.getProgress() / 1000.0);
            }
        });
        lower.addView(seek, ui.size(Ui.FILL, Ui.TOUCH, 0));
        LinearLayout times = ui.stack(LinearLayout.HORIZONTAL);
        times.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        passed = ui.line(13, Ui.MUTED, false);
        length = ui.line(13, Ui.MUTED, false);
        times.addView(passed, ui.size(0, Ui.WRAP, 1));
        times.addView(length);
        lower.addView(times);

        LinearLayout keys = ui.stack(LinearLayout.HORIZONTAL);
        keys.setPadding(0, ui.dp(8), 0, 0);
        shuffle = ui.icon(R.drawable.ic_ui_shuffle, Ui.TEXT, () -> shell.control("toggle_shuffle"));
        shuffleDot = addKey(keys, shuffle, true);
        ImageButton previous = ui.icon(R.drawable.ic_ui_previous, Ui.TEXT, () -> shell.control("previous"));
        previous.setContentDescription(ui.say(R.string.previous));
        addKey(keys, previous, false);
        play = ui.icon(R.drawable.ic_ui_play, Ui.ON_GREEN, shell::togglePlaying);
        play.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000), ui.box(Ui.GREEN, 36), null));
        play.setPadding(ui.dp(19), ui.dp(19), ui.dp(19), ui.dp(19));
        play.setScaleType(ImageView.ScaleType.FIT_CENTER);
        keys.addView(play, ui.size(72, 72, 0));
        ImageButton next = ui.icon(R.drawable.ic_ui_next, Ui.TEXT, () -> shell.control("next"));
        next.setContentDescription(ui.say(R.string.next));
        addKey(keys, next, false);
        repeat = ui.icon(R.drawable.ic_ui_repeat, Ui.TEXT, () -> shell.control("toggle_repeat"));
        repeatDot = addKey(keys, repeat, true);
        lower.addView(keys, ui.size(Ui.FILL, Ui.WRAP, 0));

        // Not among the keys: with a sixth one the play button would not be in the middle.
        LinearLayout below = ui.stack(LinearLayout.HORIZONTAL);
        words = ui.button(R.string.lyrics, false, shell::toggleLyrics);
        below.addView(words);
        below.addView(new View(ui.context), ui.size(24, 1, 0));
        TextView queue = ui.button(R.string.queue, false, shell::openQueue);
        color(queue, R.drawable.ic_ui_queue, Ui.MUTED);
        below.addView(queue);
        lower.addView(below, centered());
        halves.addView(lower);
        view.addView(halves, ui.size(Ui.FILL, 0, 1));
        arrange(ui.context.getResources().getConfiguration());
    }

    /** Each key takes an equal share; a switched-on mode also gets a dot, so that colour is not the only sign. */
    private View addKey(LinearLayout keys, ImageButton key, boolean mode) {
        FrameLayout place = new FrameLayout(ui.context);
        place.addView(key, new FrameLayout.LayoutParams(ui.dp(Ui.TOUCH), ui.dp(56), Gravity.CENTER));
        View dot = new View(ui.context);
        dot.setBackground(ui.box(Ui.GREEN, 2));
        dot.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams where = new FrameLayout.LayoutParams(ui.dp(4), ui.dp(4), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        where.bottomMargin = ui.dp(6);
        if (mode) place.addView(dot, where);
        keys.addView(place, ui.size(0, 56, 1));
        return dot;
    }

    private void color(TextView button, int picture, int color) {
        button.setTextColor(color);
        android.graphics.drawable.Drawable sign = ui.context.getDrawable(picture).mutate();
        sign.setTint(color);
        sign.setBounds(0, 0, ui.dp(20), ui.dp(20));
        button.setCompoundDrawablesRelative(sign, null, null, null);
        button.setCompoundDrawablePadding(ui.dp(8));
    }

    void showLyrics(boolean on) {
        stage.setVisibility(on ? View.GONE : View.VISIBLE);
        lyrics.view.setVisibility(on ? View.VISIBLE : View.GONE);
        color(words, R.drawable.ic_ui_lyrics, on ? Ui.GREEN : Ui.MUTED);
        words.setSelected(on);
    }

    private LinearLayout.LayoutParams centered() {
        LinearLayout.LayoutParams size = ui.size(Ui.WRAP, Ui.WRAP, 0);
        size.gravity = Gravity.CENTER_HORIZONTAL;
        return size;
    }

    /** Lying on its side, the phone shows the cover next to the controls, which so stay visible. */
    void arrange(Configuration screen) {
        boolean wide = screen.orientation == Configuration.ORIENTATION_LANDSCAPE;
        lower.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(wide ? 0 : 12));
        title.setMaxLines(wide ? 1 : 2);  // there is no room for more
        halves.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        halves.getChildAt(0).setLayoutParams(wide ? ui.size(0, Ui.FILL, 2) : ui.size(Ui.FILL, 0, 1));
        halves.getChildAt(1).setLayoutParams(wide ? ui.size(0, Ui.FILL, 3) : ui.size(Ui.FILL, Ui.WRAP, 0));
    }

    void showSong(String uri, String songTitle, String songArtist, boolean favorite) {
        title.setText(songTitle);
        artist.setText(songArtist);
        shell.covers().showLarge(cover, uri);
        ui.label(heart, favorite ? R.drawable.ic_ui_heart_full : R.drawable.ic_ui_heart, favorite ? Ui.GREEN : Ui.TEXT,
                favorite ? R.string.remove_favorite : R.string.add_favorite);
    }

    void showState(ShownPlayback playback) {
        ui.label(play, playback.playing() ? R.drawable.ic_ui_pause : R.drawable.ic_ui_play, Ui.ON_GREEN,
                playback.playing() ? R.string.pause : R.string.play);
        ui.label(shuffle, R.drawable.ic_ui_shuffle, playback.shuffle() ? Ui.GREEN : Ui.TEXT,
                playback.shuffle() ? R.string.shuffle_on : R.string.shuffle_off);
        shuffleDot.setVisibility(playback.shuffle() ? View.VISIBLE : View.INVISIBLE);
        boolean repeats = playback.repeatsAll() || playback.repeatsOne();
        ui.label(repeat, playback.repeatsOne() ? R.drawable.ic_ui_repeat_one : R.drawable.ic_ui_repeat, repeats ? Ui.GREEN : Ui.TEXT,
                playback.repeatsOne() ? R.string.repeat_one : repeats ? R.string.repeat_all : R.string.repeat_off);
        repeatDot.setVisibility(repeats ? View.VISIBLE : View.INVISIBLE);
        showTime(playback);
    }

    void showTime(ShownPlayback playback) {
        int left = shell.sleepMinutes();
        heading.setText(left == 0 ? ui.say(playback.playing() ? R.string.now_playing : R.string.paused) : left < 0 ? ui.say(R.string.sleep_song) : ui.say(R.string.sleep_minutes, left));
        ui.label(sleep, R.drawable.ic_ui_sleep, left == 0 ? Ui.TEXT : Ui.GREEN, R.string.sleep_timer);
        length.setText(ShownPlayback.clock(playback.duration()));
        double seconds = playback.position(System.currentTimeMillis());
        lyrics.showTime(seconds);
        if (dragging) return;
        seek.setMax((int) (playback.duration() * 1000));
        seek.setProgress((int) (seconds * 1000));
        passed.setText(ShownPlayback.clock(seconds));
    }

    private void showMenu() {
        PopupMenu menu = new PopupMenu(ui.context, more);
        Ui.add(menu, ui.say(R.string.song_details), shell::showDetails);
        LibraryIndex.Song song = shell.song(shell.currentUri());
        if (song != null) {  // it may have left the library while it plays
            Ui.add(menu, ui.say(R.string.add_to_playlist), () -> shell.addToPlaylist(java.util.Collections.singletonList(song)));
            Ui.add(menu, ui.say(R.string.hide), () -> shell.hide(java.util.Collections.singletonList(song)));
            Ui.add(menu, ui.red(R.string.delete_file), () -> shell.askToDelete(song));
        }
        menu.show();
    }

    private void showSleepMenu() {
        PopupMenu menu = new PopupMenu(ui.context, sleep);
        Menu choices = menu.getMenu();
        choices.add(0, -2, 0, ui.say(R.string.sleep_timer)).setEnabled(false);
        choices.add(0, 0, 0, ui.say(R.string.sleep_off));
        for (int minutes : SLEEP_MINUTES) choices.add(0, minutes, 0, ui.say(R.string.sleep_minutes, minutes));
        choices.add(0, -1, 0, ui.say(R.string.sleep_song));
        menu.setOnMenuItemClickListener(item -> {
            shell.setSleepTimer(item.getItemId());
            return true;
        });
        menu.show();
    }
}

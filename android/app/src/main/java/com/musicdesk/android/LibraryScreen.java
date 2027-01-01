package com.musicdesk.android;

import android.content.res.Configuration;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The songs of the phone with search and categories. Everything it shows comes from the shell. */
final class LibraryScreen {
    private static final int[] DAYS = {7, 14, 30, 90};

    private final NativeShell shell;
    private final Ui ui;
    final LinearLayout view;
    private final LinearLayout head;
    private final FrameLayout body;
    private final EditText search;
    private final TextView count, days, playAll;
    private final ListView list;
    private final LinearLayout empty;
    private final TextView emptyTitle, emptyText;
    private final View emptyButtons;
    private final Map<LibraryView.Category, TextView> chips = new EnumMap<>(LibraryView.Category.class);
    private LibraryView.Category category = LibraryView.Category.SONGS;
    private List<LibraryIndex.Song> shown = Collections.emptyList();

    LibraryScreen(NativeShell shell, Ui ui) {
        this.shell = shell;
        this.ui = ui;
        view = ui.stack(LinearLayout.VERTICAL);

        head = ui.stack(LinearLayout.VERTICAL);
        LinearLayout top = ui.stack(LinearLayout.HORIZONTAL);
        top.setPadding(ui.dp(16), 0, ui.dp(4), 0);
        TextView heading = ui.line(24, Ui.TEXT, true);
        heading.setText(ui.say(R.string.library));
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        top.addView(heading, ui.size(0, Ui.WRAP, 1));
        ImageButton add = ui.icon(R.drawable.ic_ui_add, Ui.TEXT, shell::chooseFolder);
        add.setContentDescription(ui.say(R.string.add_music));
        top.addView(add, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        head.addView(top, ui.size(Ui.FILL, 56, 0));

        search = new EditText(ui.context);
        search.setHint(ui.say(R.string.search_hint));
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setBackground(ui.box(Ui.PANEL, 12, Ui.LINE));
        search.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        android.graphics.drawable.Drawable glass = ui.context.getDrawable(R.drawable.ic_ui_search).mutate();
        glass.setTint(Ui.MUTED);
        glass.setBounds(0, 0, ui.dp(20), ui.dp(20));
        search.setCompoundDrawablesRelative(glass, null, null, null);
        search.setCompoundDrawablePadding(ui.dp(10));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) { refresh(true); }
        });
        LinearLayout.LayoutParams searchSize = ui.size(Ui.FILL, Ui.TOUCH, 0);
        searchSize.setMargins(ui.dp(16), 0, ui.dp(16), 0);
        head.addView(search, searchSize);

        LinearLayout row = ui.stack(LinearLayout.HORIZONTAL);
        row.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), 0);
        addChip(row, LibraryView.Category.SONGS, R.string.songs);
        addChip(row, LibraryView.Category.FAVORITES, R.string.favorites);
        addChip(row, LibraryView.Category.RECENT, R.string.recently_added);
        HorizontalScrollView chipRow = new HorizontalScrollView(ui.context);
        chipRow.setHorizontalScrollBarEnabled(false);
        chipRow.addView(row);
        head.addView(chipRow, ui.size(Ui.FILL, Ui.WRAP, 0));

        LinearLayout summary = ui.stack(LinearLayout.HORIZONTAL);
        summary.setPadding(ui.dp(16), 0, ui.dp(8), 0);
        count = ui.line(14, Ui.MUTED, false);
        summary.addView(count);
        days = ui.button(R.string.last_days, false, this::chooseDays);
        days.setTextSize(14);
        summary.addView(days);
        summary.addView(new View(ui.context), ui.size(0, 1, 1));
        playAll = ui.button(R.string.play_all, false, () -> shell.playAll(shown));
        playAll.setTextSize(14);
        summary.addView(playAll);
        summary.setMinimumHeight(ui.dp(Ui.TOUCH));
        head.addView(summary, ui.size(Ui.FILL, Ui.WRAP, 0));

        body = new FrameLayout(ui.context);
        list = new ListView(ui.context);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setDrawSelectorOnTop(true);  // the current song's row has a colour that would cover it
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, item, place, id) -> {
            if (shown.get(place).uri.equals(shell.currentUri())) shell.openPlayer();
            else shell.play(shown, place);
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) { if (state == SCROLL_STATE_TOUCH_SCROLL) shell.hideKeyboard(); }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) { }
        });
        body.addView(list);

        empty = ui.stack(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(ui.dp(32), 0, ui.dp(32), 0);
        emptyTitle = ui.text(18, Ui.TEXT, true);
        emptyText = ui.text(15, Ui.MUTED, false);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(0, ui.dp(6), 0, ui.dp(20));
        LinearLayout buttons = ui.stack(LinearLayout.VERTICAL);
        buttons.setGravity(Gravity.CENTER);
        buttons.addView(ui.button(R.string.choose_folder, true, shell::chooseFolder));
        buttons.addView(ui.button(R.string.go_download, false, () -> shell.open(NativeShell.Tab.DOWNLOAD)));
        emptyButtons = buttons;
        empty.addView(emptyTitle);
        empty.addView(emptyText);
        empty.addView(buttons);
        body.addView(empty);
        view.addView(head);
        view.addView(body);
        arrange(ui.context.getResources().getConfiguration());
        showCategory();
    }

    /** On its side the phone is too low for the list to stand below the search field, so it stands beside it. */
    void arrange(Configuration screen) {
        boolean wide = screen.orientation == Configuration.ORIENTATION_LANDSCAPE;
        view.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        head.setLayoutParams(wide ? ui.size(0, Ui.WRAP, 2) : ui.size(Ui.FILL, Ui.WRAP, 0));
        body.setLayoutParams(wide ? ui.size(0, Ui.FILL, 3) : ui.size(Ui.FILL, 0, 1));
    }

    private void addChip(LinearLayout row, LibraryView.Category of, int name) {
        TextView chip = ui.text(14, Ui.MUTED, false);
        chip.setText(ui.say(name));
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(ui.dp(Ui.TOUCH));
        StateListDrawable look = new StateListDrawable();
        look.addState(new int[]{android.R.attr.state_selected}, ui.box(Ui.GREEN, 10));
        look.addState(new int[0], ui.box(Ui.CHIP, 10));
        // The coloured part is lower than the part that can be tapped.
        chip.setBackground(new android.graphics.drawable.InsetDrawable(look, ui.dp(4), ui.dp(7), ui.dp(4), ui.dp(7)));
        chip.setPadding(ui.dp(17), 0, ui.dp(17), 0);
        chip.setOnClickListener(tapped -> {
            category = of;
            showCategory();
            refresh(true);
        });
        Ui.asButton(chip);
        chips.put(of, chip);
        row.addView(chip);
    }

    private void showCategory() {
        for (Map.Entry<LibraryView.Category, TextView> chip : chips.entrySet()) {
            boolean on = chip.getKey() == category;
            chip.getValue().setSelected(on);
            chip.getValue().setTextColor(on ? Ui.ON_GREEN : Ui.MUTED);
        }
        days.setVisibility(category == LibraryView.Category.RECENT ? View.VISIBLE : View.GONE);
        days.setText(ui.say(R.string.last_days, shell.recentDays()));
    }

    private void chooseDays() {
        PopupMenu menu = new PopupMenu(ui.context, days);
        for (int choice : DAYS) menu.getMenu().add(0, choice, 0, ui.say(R.string.last_days, choice));
        menu.setOnMenuItemClickListener(item -> {
            shell.setRecentDays(item.getItemId());
            showCategory();
            refresh(true);
            return true;
        });
        menu.show();
    }

    /** Back leaves the search first. Returns false when there was none. */
    boolean clearSearch() {
        if (search.length() == 0) return false;
        search.setText("");
        search.clearFocus();
        shell.hideKeyboard();
        return true;
    }

    /** @param fromTop another list than before, as opposed to the same one with changes */
    void refresh(boolean fromTop) {
        String words = search.getText().toString();
        shown = LibraryView.pick(shell.songs(), category, shell.favorites(), shell.recentDays(), System.currentTimeMillis(), words);
        rows.notifyDataSetChanged();
        if (fromTop) list.setSelection(0);
        count.setText(shell.searching() ? ui.say(R.string.scanning) : ui.say(R.string.song_count, shown.size()));
        playAll.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        list.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        if (!shown.isEmpty()) return;
        boolean noSongs = shell.songs().isEmpty(), waiting = noSongs && shell.searching();
        emptyTitle.setText(ui.say(waiting ? R.string.scanning : noSongs ? R.string.empty_title
                : !words.trim().isEmpty() ? R.string.no_match
                : category == LibraryView.Category.FAVORITES ? R.string.no_favorites : R.string.no_recent));
        emptyText.setText(noSongs && !waiting ? ui.say(shell.accessLost() ? R.string.no_access : R.string.empty_text) : "");
        emptyButtons.setVisibility(noSongs && !waiting ? View.VISIBLE : View.GONE);
    }

    /** Another song is current now, or a heart was changed. */
    void refreshRows() { rows.notifyDataSetChanged(); }

    private static final class Row {
        ImageView cover;
        TextView title, artist;
        ImageButton heart;
    }

    private final BaseAdapter rows = new BaseAdapter() {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int place) { return shown.get(place); }
        @Override public long getItemId(int place) { return place; }

        @Override public View getView(int place, View old, ViewGroup parent) {
            View view = old == null ? create() : old;
            Row row = (Row) view.getTag();
            LibraryIndex.Song song = shown.get(place);
            boolean current = song.uri.equals(shell.currentUri());
            row.title.setText(song.title);
            row.title.setTextColor(current ? Ui.GREEN : Ui.TEXT);
            row.artist.setText(LibraryView.credits(song.artist, song.album, ui.say(R.string.unknown_artist)));
            view.setBackgroundColor(current ? Ui.CURRENT : 0);
            shell.covers().showSmall(row.cover, song);
            boolean favorite = shell.favorites().contains(song.uri);
            ui.label(row.heart, favorite ? R.drawable.ic_ui_heart_full : R.drawable.ic_ui_heart, favorite ? Ui.GREEN : Ui.MUTED,
                    favorite ? R.string.remove_favorite : R.string.add_favorite);
            row.heart.setOnClickListener(tapped -> shell.toggleFavorite(song.uri));
            return view;
        }

        private View create() {
            Row row = new Row();
            LinearLayout view = ui.stack(LinearLayout.HORIZONTAL);
            view.setMinimumHeight(ui.dp(64));
            view.setPadding(ui.dp(16), ui.dp(6), ui.dp(12), ui.dp(6));
            row.cover = ui.cover(8);
            view.addView(row.cover, ui.size(48, 48, 0));
            LinearLayout names = ui.stack(LinearLayout.VERTICAL);
            names.setPadding(ui.dp(12), 0, ui.dp(4), 0);
            row.title = ui.line(16, Ui.TEXT, true);
            row.artist = ui.line(14, Ui.MUTED, false);
            names.addView(row.title);
            names.addView(row.artist);
            view.addView(names, ui.size(0, Ui.WRAP, 1));
            row.heart = ui.icon(R.drawable.ic_ui_heart, Ui.MUTED, () -> { });
            row.heart.setFocusable(false);  // otherwise the list would not get taps on the row
            view.addView(row.heart, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
            view.setTag(row);
            return view;
        }
    };
}

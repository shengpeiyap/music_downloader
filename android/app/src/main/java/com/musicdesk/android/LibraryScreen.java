package com.musicdesk.android;

import android.content.res.Configuration;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The songs of the phone with search and categories. Everything it shows comes from the shell. */
final class LibraryScreen {
    private static final int[] DAYS = {7, 14, 30, 90};

    private final NativeShell shell;
    private final Ui ui;
    final LinearLayout view;
    private final LinearLayout head;
    private final LinearLayout column;
    private final EditText search;
    private final TextView count, days, sort, newPlaylist, playInOrder, playShuffled;
    private final LinearLayout summary;
    private final DragList list;
    private final LinearLayout empty;
    private final TextView emptyTitle, emptyText;
    private final View emptyButtons, emptyAdd;
    private final Map<LibraryView.Category, TextView> chips = new EnumMap<>(LibraryView.Category.class);
    private LibraryView.Category category = LibraryView.Category.SONGS;
    private List<LibraryIndex.Song> shown = Collections.emptyList();
    private List<LibraryView.Group> groups = Collections.emptyList();
    /** The key of the playlist, artist, album or folder whose songs are shown, or null. */
    private String group;
    private String wordsBefore = "";
    private Parcelable placeBefore;
    /** In the order of choosing, which becomes the order of playing; null while not selecting. */
    private LinkedHashSet<String> chosen;
    /** The playlist that songs are being chosen for, or null. */
    private String target;
    private final Sweep sweep = new Sweep();
    /** Where the list stood when Android closed the app, until the songs are there again. */
    private int returnPlace = -1, returnTop;

    private final LinearLayout top, selectTop, selectBar;
    private final ImageButton add;
    private final ImageButton leaveGroup;
    private final TextView heading, chosenCount;
    private final View chipRow, hideChosen, removeChosen, addChosen;

    LibraryScreen(NativeShell shell, Ui ui) {
        this.shell = shell;
        this.ui = ui;
        view = ui.stack(LinearLayout.VERTICAL);

        head = ui.stack(LinearLayout.VERTICAL);
        top = ui.stack(LinearLayout.HORIZONTAL);
        leaveGroup = ui.icon(R.drawable.ic_ui_back, Ui.TEXT, this::closeGroup);
        leaveGroup.setContentDescription(ui.say(R.string.back));
        top.addView(leaveGroup, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        heading = ui.line(24, Ui.TEXT, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        top.addView(heading, ui.size(0, Ui.WRAP, 1));
        add = ui.icon(R.drawable.ic_ui_add, Ui.TEXT, () -> { if (inPlaylist()) showPlaylistMenu(add(), group); else showAddMenu(); });
        top.addView(add, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        head.addView(top, ui.size(Ui.FILL, 56, 0));

        selectTop = ui.stack(LinearLayout.HORIZONTAL);
        selectTop.setPadding(ui.dp(4), 0, ui.dp(8), 0);
        ImageButton stop = ui.icon(R.drawable.ic_ui_close, Ui.TEXT, this::stopSelecting);
        stop.setContentDescription(ui.say(R.string.stop_selecting));
        selectTop.addView(stop, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        chosenCount = ui.line(18, Ui.TEXT, true);
        chosenCount.setPadding(ui.dp(8), 0, 0, 0);
        chosenCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        selectTop.addView(chosenCount, ui.size(0, Ui.WRAP, 1));
        selectTop.addView(ui.button(R.string.select_all, false, this::chooseAll));
        head.addView(selectTop, ui.size(Ui.FILL, 56, 0));

        search = new EditText(ui.context);
        search.setHint(ui.say(R.string.search_hint));
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setBackground(ui.box(Ui.PANEL, 12, Ui.LINE));
        search.setPaddingRelative(ui.dp(14), 0, ui.dp(Ui.TOUCH), 0);
        android.graphics.drawable.Drawable glass = ui.context.getDrawable(R.drawable.ic_ui_search).mutate();
        glass.setTint(Ui.MUTED);
        glass.setBounds(0, 0, ui.dp(20), ui.dp(20));
        search.setCompoundDrawablesRelative(glass, null, null, null);
        search.setCompoundDrawablePadding(ui.dp(10));
        ImageButton clear = ui.icon(R.drawable.ic_ui_close, Ui.MUTED, () -> search.setText(""));
        clear.setContentDescription(ui.say(R.string.clear_search));
        clear.setVisibility(View.GONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                clear.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
                refresh(true);
            }
        });
        LinearLayout.LayoutParams searchSize = ui.size(Ui.FILL, Ui.TOUCH, 0);
        searchSize.setMargins(ui.dp(16), 0, ui.dp(16), 0);
        FrameLayout field = new FrameLayout(ui.context);
        field.addView(search);
        field.addView(clear, new FrameLayout.LayoutParams(ui.dp(Ui.TOUCH), ui.dp(Ui.TOUCH), android.view.Gravity.END));
        head.addView(field, searchSize);

        LinearLayout row = ui.stack(LinearLayout.HORIZONTAL);
        row.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), 0);
        addChip(row, LibraryView.Category.SONGS, R.string.songs);
        addChip(row, LibraryView.Category.PLAYLISTS, R.string.playlists);
        addChip(row, LibraryView.Category.FAVORITES, R.string.favorites);
        addChip(row, LibraryView.Category.ARTISTS, R.string.artists);
        addChip(row, LibraryView.Category.ALBUMS, R.string.albums);
        addChip(row, LibraryView.Category.FOLDERS, R.string.folders);
        addChip(row, LibraryView.Category.RECENT, R.string.recently_added);
        HorizontalScrollView sliding = new HorizontalScrollView(ui.context);
        sliding.setHorizontalScrollBarEnabled(false);
        sliding.setHorizontalFadingEdgeEnabled(true);  // shows that there is more to the side
        sliding.setFadingEdgeLength(ui.dp(24));
        sliding.addView(row);
        chipRow = sliding;
        head.addView(sliding, ui.size(Ui.FILL, Ui.WRAP, 0));

        summary = ui.stack(LinearLayout.HORIZONTAL);
        summary.setPadding(ui.dp(16), 0, ui.dp(8), 0);
        count = ui.line(14, Ui.MUTED, false);
        summary.addView(count);
        days = ui.button(R.string.last_days, false, this::chooseDays);
        days.setTextSize(14);
        summary.addView(days);
        sort = ui.button(R.string.by_title, false, this::chooseOrder);
        sort.setTextSize(14);
        sort.setSingleLine(true);
        summary.addView(sort);
        summary.addView(new View(ui.context), ui.size(0, 1, 1));
        newPlaylist = ui.button(R.string.new_playlist, false, () -> shell.playlists().create(this::openGroup));
        newPlaylist.setTextSize(14);
        summary.addView(newPlaylist);
        playInOrder = addPlay(R.drawable.ic_ui_play, R.string.play_in_order, false);
        playShuffled = addPlay(R.drawable.ic_ui_shuffle, R.string.play_shuffled, true);
        summary.addOnLayoutChangeListener((view, left, t, right, b, oldLeft, ot, oldRight, ob) -> {
            if (right - left != oldRight - oldLeft) view.post(this::fitSummary);
        });
        summary.setMinimumHeight(ui.dp(Ui.TOUCH));
        head.addView(summary, ui.size(Ui.FILL, Ui.WRAP, 0));

        column = ui.stack(LinearLayout.VERTICAL);
        FrameLayout body = new FrameLayout(ui.context);
        list = new DragList(ui, new DragList.Rows() {
            @Override public boolean movable() { return sortable(); }
            @Override public void move(int from, int to) { shown.add(to, shown.remove(from)); }
            @Override public void dropped(int place) { place(place); }
            @Override public void handleTapped(View row, int place) { showMenu(((Row) row.getTag()).more, shown.get(place)); }
        });
        list.setVerticalScrollBarEnabled(false);
        list.setDrawSelectorOnTop(true);  // the current song's row has a colour that would cover it
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, item, place, id) -> {
            if (listsGroups()) openGroup(groups.get(place).key);
            else if (chosen != null) choose(shown.get(place).uri);
            else if (shown.get(place).uri.equals(shell.currentUri())) shell.openPlayer();
            else shell.play(shown, place);
        });
        // The list itself gives the short buzz, and takes a finger that moves for scrolling.
        list.setOnItemLongClickListener((parent, item, place, id) -> {
            if (listsGroups()) return false;
            sweep.start(place);
            return true;
        });
        list.setOnTouchListener(sweep);
        ScrollThumb thumb = new ScrollThumb(ui, list);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            private int state;
            @Override public void onScrollStateChanged(AbsListView view, int state) {
                this.state = state;
                if (state == SCROLL_STATE_TOUCH_SCROLL) shell.hideKeyboard();
            }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) { thumb.follow(state); }
        });
        body.addView(list);
        body.addView(thumb, new FrameLayout.LayoutParams(ui.dp(ScrollThumb.WIDTH), Ui.FILL, Gravity.END));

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
        emptyAdd = ui.button(R.string.add_songs, true, () -> chooseFor(group));
        empty.addView(emptyTitle);
        empty.addView(emptyText);
        empty.addView(buttons);
        empty.addView(emptyAdd, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        body.addView(empty);
        column.addView(body, ui.size(Ui.FILL, 0, 1));
        selectBar = ui.stack(LinearLayout.HORIZONTAL);
        selectBar.setBackgroundColor(Ui.RAISED);
        selectBar.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        addChoice(R.string.play_chosen, shell::playAll);
        addChoice(R.string.play_next, shell::playNext);
        addChoice(R.string.add_to_playlist, shell::addToPlaylist);
        hideChosen = addChoice(R.string.hide, shell::hide);
        removeChosen = addChoice(R.string.remove_from_playlist, songs -> shell.playlists().remove(group, songs));
        addChosen = ui.button(R.string.add_songs, false, () -> {
            List<LibraryIndex.Song> songs = chosenSongs();
            String into = target;
            stopSelecting();
            shell.playlists().add(into, songs);
        });
        selectBar.addView(addChosen, ui.size(0, Ui.WRAP, 1));
        column.addView(selectBar, ui.size(Ui.FILL, Ui.WRAP, 0));
        view.addView(head);
        view.addView(column);
        arrange(ui.context.getResources().getConfiguration());
        showCategory();
    }

    /** On its side the phone is too low for the list to stand below the search field, so it stands beside it. */
    void arrange(Configuration screen) {
        boolean wide = screen.orientation == Configuration.ORIENTATION_LANDSCAPE;
        view.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        head.setLayoutParams(wide ? ui.size(0, Ui.WRAP, 2) : ui.size(Ui.FILL, Ui.WRAP, 0));
        column.setLayoutParams(wide ? ui.size(0, Ui.FILL, 3) : ui.size(Ui.FILL, 0, 1));
    }

    private TextView addPlay(int picture, int name, boolean shuffled) {
        TextView button = ui.button(name, false, () -> shell.playAll(shown, shuffled));
        button.setTextSize(14);
        button.setSingleLine(true);
        button.setContentDescription(ui.say(name));
        android.graphics.drawable.Drawable icon = ui.context.getDrawable(picture).mutate();
        icon.setTint(Ui.GREEN);
        icon.setBounds(0, 0, ui.dp(20), ui.dp(20));
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setMinWidth(ui.dp(Ui.TOUCH));
        button.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6));
        summary.addView(button);
        return button;
    }

    /** With large letters or long words only the pictures of the two play buttons fit. */
    private void fitSummary() {
        showPlayNames(true);
        int any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        summary.measure(any, any);
        if (summary.getWidth() > 0 && summary.getMeasuredWidth() > summary.getWidth()) showPlayNames(false);
        summary.requestLayout();
    }

    private void showPlayNames(boolean on) {
        playInOrder.setText(on ? ui.say(R.string.in_order) : "");
        playShuffled.setText(on ? ui.say(R.string.shuffled) : "");
        for (TextView button : new TextView[]{playInOrder, playShuffled}) button.setCompoundDrawablePadding(ui.dp(on ? 5 : 0));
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
            group = null;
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

    // ---- Order ----

    /** Lists of names, albums and new songs have an order of their own. */
    private void showOrder() {
        sort.setVisibility(listsGroups() || shown.isEmpty() || category == LibraryView.Category.PLAYLISTS || category == LibraryView.Category.RECENT
                || category == LibraryView.Category.ALBUMS ? View.GONE : View.VISIBLE);
        boolean reversed = shell.orderReversed(), down = reversed != (shell.order() == LibraryView.Order.ADDED);
        String name = ui.say(nameOf(shell.order()));
        sort.setText(name + (down ? " ↓" : " ↑"));
        sort.setContentDescription(ui.say(R.string.sorted_by, name) + (reversed ? ", " + ui.say(reversedName(shell.order())) : ""));
    }

    private static int nameOf(LibraryView.Order order) {
        return order == LibraryView.Order.ARTIST ? R.string.by_artist : order == LibraryView.Order.ADDED ? R.string.by_added : R.string.by_title;
    }

    private static int reversedName(LibraryView.Order order) { return order == LibraryView.Order.ADDED ? R.string.oldest_first : R.string.from_z; }

    private void chooseOrder() {
        PopupMenu menu = new PopupMenu(ui.context, sort);
        for (LibraryView.Order each : LibraryView.Order.values()) {
            menu.getMenu().add(1, each.ordinal(), 0, ui.say(nameOf(each))).setChecked(each == shell.order());
        }
        menu.getMenu().setGroupCheckable(1, true, true);
        menu.getMenu().add(2, -1, 0, ui.say(reversedName(shell.order()))).setCheckable(true).setChecked(shell.orderReversed());
        menu.setOnMenuItemClickListener(item -> {
            if (item.getGroupId() == 2) shell.setOrder(shell.order(), !shell.orderReversed());
            else shell.setOrder(LibraryView.Order.values()[item.getItemId()], false);
            refresh(true);
            return true;
        });
        menu.show();
    }

    // ---- Artists, albums and folders ----

    private boolean listsGroups() { return category.grouped() && group == null; }

    private boolean inPlaylist() { return category == LibraryView.Category.PLAYLISTS && group != null; }

    /** Not among the results of a search: the songs in between would not be seen. */
    private boolean sortable() { return inPlaylist() && chosen == null && search.length() == 0; }

    private ImageButton add() { return add; }

    /** The song that is now at this place stays there. */
    private void place(int at) { shell.playlists().move(group, shown.get(at), at == 0 ? null : shown.get(at - 1)); }

    private void showPlaylistMenu(View button, String id) {
        PopupMenu menu = new PopupMenu(ui.context, button);
        Ui.add(menu, ui.say(R.string.add_songs), () -> chooseFor(id));
        Ui.add(menu, ui.say(R.string.rename_playlist), () -> shell.playlists().rename(id));
        Ui.add(menu, ui.red(R.string.delete_playlist), () -> shell.playlists().delete(id));
        menu.show();
    }

    /** Goes to all songs to pick some, and comes back to the playlist afterwards. */
    private void chooseFor(String id) {
        target = id;
        category = LibraryView.Category.SONGS;
        group = null;
        search.setText("");
        chosen = new LinkedHashSet<>();
        showCategory();
        refresh(true);
        showSelecting();
    }

    private void openGroup(String key) {
        placeBefore = list.onSaveInstanceState();
        wordsBefore = search.getText().toString();
        group = key;
        search.setText("");  // they found the group; inside it they would hide songs
        shell.hideKeyboard();
        refresh(true);
    }

    private void closeGroup() {
        group = null;
        search.setText(wordsBefore);
        refresh(false);
        if (placeBefore != null) list.onRestoreInstanceState(placeBefore);
    }

    // ---- Selecting ----

    boolean selecting() { return chosen != null; }

    /** After a long press the finger can slide on over more songs without being lifted. */
    private final class Sweep implements View.OnTouchListener, Runnable {
        private int from = -1, to;
        private boolean on, moved;
        private float fingerY, startY;
        private Set<String> before;

        void start(int place) {
            before = chosen == null ? Collections.emptySet() : new LinkedHashSet<>(chosen);
            choose(shown.get(place).uri);
            on = chosen.contains(shown.get(place).uri);
            from = to = place;
            View row = list.getChildAt(place - list.getFirstVisiblePosition());
            moved = false;
            fingerY = startY = row == null ? list.getHeight() / 2f : row.getTop() + row.getHeight() / 2f;
            list.postOnAnimation(this);
        }

        void stop() { from = -1; }

        @Override public boolean onTouch(View touched, MotionEvent event) {
            if (from < 0) return false;
            if (event.getActionMasked() != MotionEvent.ACTION_MOVE) {
                stop();
                return false;  // the list has to hear that the finger is gone
            }
            fingerY = event.getY();
            moved |= Math.abs(fingerY - startY) > ui.dp(32);  // out of the first row
            if (moved) reach();
            return true;
        }

        private void reach() {
            if (list.getChildCount() == 0) return;
            int y = Math.max(0, Math.min(list.getHeight() - 1, (int) fingerY));
            int place = list.pointToPosition(list.getWidth() / 2, y);
            if (place == ListView.INVALID_POSITION) place = list.getLastVisiblePosition();  // below the last song
            if (place == to || place >= shown.size()) return;
            to = place;
            chosen = LibraryView.sweep(before, shown, from, to, on);
            showSelecting();
        }

        /** Near the edges the list moves on by itself. */
        @Override public void run() {
            if (from < 0) return;
            float edge = ui.dp(56), above = edge - fingerY, below = fingerY - (list.getHeight() - edge);
            float by = above > 0 ? -above : Math.max(0, below);
            // Only once the finger has moved: the first song may itself be at the edge.
            if (by != 0 && moved) {
                list.scrollListBy(Math.round(Math.max(-edge, Math.min(edge, by)) / 5));
                reach();
            }
            list.postOnAnimation(this);
        }
    }

    private void choose(String uri) {
        if (chosen == null) chosen = new LinkedHashSet<>();
        if (!chosen.remove(uri)) chosen.add(uri);
        showSelecting();
    }

    /** Takes the choice back when all shown songs have it already. Songs of other categories stay chosen. */
    private void chooseAll() {
        List<String> all = new ArrayList<>();
        for (LibraryIndex.Song song : shown) all.add(song.uri);
        if (chosen.containsAll(all)) chosen.removeAll(all);
        else chosen.addAll(all);
        showSelecting();
    }

    /** Returns false when nothing was being selected. */
    boolean stopSelecting() {
        sweep.stop();
        if (chosen == null) return false;
        chosen = null;
        if (target != null) {
            category = LibraryView.Category.PLAYLISTS;
            group = target;
            target = null;
            placeBefore = null;
            wordsBefore = "";
            search.setText("");
            showCategory();
            refresh(true);
        }
        showSelecting();
        return true;
    }

    private void showSelecting() {
        showTop();
        if (chosen != null) {
            chosenCount.setText(ui.say(R.string.chosen_songs, chosen.size()));
            for (int i = 0; i < selectBar.getChildCount(); i++) {
                selectBar.getChildAt(i).setEnabled(!chosen.isEmpty());
                selectBar.getChildAt(i).setAlpha(chosen.isEmpty() ? .4f : 1);
            }
        }
        rows.notifyDataSetChanged();
        shell.arrange();
    }

    private interface Use { void of(List<LibraryIndex.Song> songs); }

    private List<LibraryIndex.Song> chosenSongs() {
        List<LibraryIndex.Song> songs = new ArrayList<>();
        for (String uri : chosen) if (shell.song(uri) != null) songs.add(shell.song(uri));
        return songs;
    }

    private View addChoice(int name, Use use) {
        TextView button = ui.button(name, false, () -> {
            List<LibraryIndex.Song> songs = chosenSongs();
            stopSelecting();
            use.of(songs);
        });
        button.setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6));
        selectBar.addView(button, ui.size(0, Ui.WRAP, 1));
        return button;
    }

    private void showTop() {
        boolean inGroup = group != null;
        top.setVisibility(chosen == null ? View.VISIBLE : View.GONE);
        selectTop.setVisibility(chosen != null ? View.VISIBLE : View.GONE);
        selectBar.setVisibility(chosen != null ? View.VISIBLE : View.GONE);
        leaveGroup.setVisibility(inGroup ? View.VISIBLE : View.GONE);
        top.setPadding(ui.dp(inGroup ? 4 : 16), 0, ui.dp(4), 0);
        chipRow.setVisibility(inGroup ? View.GONE : View.VISIBLE);
        ui.label(add, inPlaylist() ? R.drawable.ic_ui_more : R.drawable.ic_ui_add, Ui.TEXT, inPlaylist() ? R.string.playlist_menu : R.string.add_music);
        for (int i = 0; i < selectBar.getChildCount(); i++) selectBar.getChildAt(i).setVisibility(target == null ? View.VISIBLE : View.GONE);
        addChosen.setVisibility(target == null ? View.GONE : View.VISIBLE);
        if (target != null) return;
        hideChosen.setVisibility(inPlaylist() ? View.GONE : View.VISIBLE);
        removeChosen.setVisibility(inPlaylist() ? View.VISIBLE : View.GONE);
    }

    private String nameOf(LibraryView.Group of) {
        return !of.name.isEmpty() ? of.name : ui.say(category == LibraryView.Category.ARTISTS ? R.string.unknown_artist
                : category == LibraryView.Category.ALBUMS ? R.string.unknown_album : R.string.phone_storage);
    }

    /** Back leaves the search first and then the group. Returns false when there was neither. */
    boolean back() {
        if (search.length() == 0) {
            if (group == null) return false;
            closeGroup();
            return true;
        }
        search.setText("");
        search.clearFocus();
        shell.hideKeyboard();
        return true;
    }

    /** @param fromTop another list than before, as opposed to the same one with changes */
    void refresh(boolean fromTop) {
        sweep.stop();  // it counts places, which may change now
        list.letGo();  // and so does a song on its way
        int missing = 0;
        String words = search.getText().toString();
        List<LibraryIndex.Song> among = category == LibraryView.Category.RECENT ? shell.songs() : shell.arranged();
        if (category.grouped()) {
            groups = shell.groups(category, group == null ? words : "");
            LibraryView.Group open = null;
            for (LibraryView.Group each : groups) if (each.key.equals(group)) open = each;
            if (open == null) {
                // Its last song is gone, unless the songs are only still being read.
                if (returnPlace < 0 || !shell.songs().isEmpty()) group = null;
            } else {
                among = inPlaylist() ? open.songs : category == LibraryView.Category.ALBUMS ? LibraryView.byTrack(open.songs) : shell.arrange(open.songs);
                missing = open.missing;
                heading.setText(nameOf(open));
            }
        }
        if (group == null) heading.setText(ui.say(R.string.library));
        boolean grouped = listsGroups();
        shown = grouped ? Collections.emptyList()
                : LibraryView.pick(among, category, shell.favorites(), shell.recentDays(), System.currentTimeMillis(), words);
        if (chosen != null && !shell.songs().isEmpty() && chosen.removeIf(uri -> shell.song(uri) == null)) showSelecting();
        showTop();
        showOrder();
        boolean nothing = grouped ? groups.isEmpty() : shown.isEmpty();
        rows.notifyDataSetChanged();
        if (returnPlace >= 0 && !shell.songs().isEmpty()) {
            list.setSelectionFromTop(Math.min(returnPlace, rows.getCount() - 1), returnTop);
            returnPlace = -1;
        } else if (fromTop) list.setSelection(0);
        count.setText(shell.searching() ? ui.say(R.string.scanning) : grouped ? ui.say(category == LibraryView.Category.PLAYLISTS ? R.string.playlist_count
                : category == LibraryView.Category.ARTISTS ? R.string.artist_count : category == LibraryView.Category.ALBUMS ? R.string.album_count : R.string.folder_count, groups.size())
                : ui.say(R.string.song_count, shown.size()) + (missing == 0 ? "" : " · " + ui.say(R.string.missing_songs, missing)));
        newPlaylist.setVisibility(grouped && category == LibraryView.Category.PLAYLISTS ? View.VISIBLE : View.GONE);
        playInOrder.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        playShuffled.setVisibility(playInOrder.getVisibility());
        fitSummary();
        list.setVisibility(nothing ? View.GONE : View.VISIBLE);
        empty.setVisibility(nothing ? View.VISIBLE : View.GONE);
        if (!nothing) return;
        boolean noSongs = shell.songs().isEmpty(), waiting = noSongs && shell.searching();
        emptyTitle.setText(ui.say(waiting ? R.string.scanning : noSongs ? R.string.empty_title
                : !words.trim().isEmpty() ? R.string.no_match
                : inPlaylist() ? missing > 0 ? R.string.no_song_shown : R.string.empty_playlist : category == LibraryView.Category.PLAYLISTS ? R.string.no_playlists
                : category == LibraryView.Category.FAVORITES ? R.string.no_favorites : R.string.no_recent));
        boolean simple = !noSongs && words.trim().isEmpty();
        emptyText.setText(noSongs && !waiting ? ui.say(shell.accessLost() ? R.string.no_access : R.string.empty_text)
                : simple && missing > 0 ? ui.say(R.string.missing_songs_text) : simple && category == LibraryView.Category.PLAYLISTS && !inPlaylist()
                ? ui.say(R.string.no_playlists_text) : "");
        emptyAdd.setVisibility(simple && inPlaylist() ? View.VISIBLE : View.GONE);
        emptyButtons.setVisibility(noSongs && !waiting ? View.VISIBLE : View.GONE);
    }

    /** Another song is current now, or a heart was changed. */
    void refreshRows() { rows.notifyDataSetChanged(); }

    private static final class Row {
        ImageView cover;
        TextView title, artist;
        ImageView heart;
        ImageButton more;
    }

    private void showMenu(View button, LibraryIndex.Song song) {
        PopupMenu menu = new PopupMenu(ui.context, button);
        boolean favorite = shell.favorites().contains(song.uri);
        Ui.add(menu, ui.say(R.string.play_next), () -> shell.playNext(Collections.singletonList(song)));
        if (inPlaylist()) {
            int at = shown.indexOf(song);
            if (sortable() && at > 0) Ui.add(menu, ui.say(R.string.move_up), () -> shift(song, -1));
            if (sortable() && at + 1 < shown.size()) Ui.add(menu, ui.say(R.string.move_down), () -> shift(song, 1));
            String from = group;
            Ui.add(menu, ui.say(R.string.remove_from_playlist), () -> shell.playlists().remove(from, Collections.singletonList(song)));
        }
        Ui.add(menu, ui.say(favorite ? R.string.remove_favorite : R.string.add_favorite), () -> shell.toggleFavorite(song.uri));
        Ui.add(menu, ui.say(R.string.add_to_playlist), () -> shell.addToPlaylist(Collections.singletonList(song)));
        Ui.add(menu, ui.say(R.string.select_songs), () -> choose(song.uri));
        Ui.add(menu, ui.say(R.string.hide), () -> shell.hide(Collections.singletonList(song)));
        Ui.add(menu, ui.say(R.string.song_details), () -> shell.showDetails(song.uri));
        // Away from hiding, and red, because it cannot be undone.
        Ui.add(menu, ui.red(R.string.delete_file), () -> shell.askToDelete(song));
        menu.show();
    }

    private void shift(LibraryIndex.Song song, int by) {
        int from = shown.indexOf(song), to = from + by;  // the list may have changed while the menu was open
        if (!sortable() || from < 0 || to < 0 || to >= shown.size()) return;
        shown.add(to, shown.remove(from));
        place(to);
    }

    private void showAddMenu() {
        PopupMenu menu = new PopupMenu(ui.context, add);
        Ui.add(menu, ui.say(R.string.choose_folder), shell::chooseFolder);
        Ui.add(menu, ui.say(R.string.find_music), shell::findMusic);
        Ui.add(menu, ui.say(R.string.go_download), () -> shell.open(NativeShell.Tab.DOWNLOAD));
        menu.show();
    }

    // ---- Coming back after Android closed the app ----

    void save(Bundle place) {
        place.putString("category", category.name());
        place.putString("group", group);
        place.putString("words", search.getText().toString());
        place.putString("words-before", wordsBefore);
        place.putParcelable("place-before", placeBefore);
        View row = list.getChildAt(0);
        // Closed again before the songs were there, it still has to come back to the same place.
        place.putInt("place", returnPlace >= 0 || row == null ? returnPlace : list.getFirstVisiblePosition());
        place.putInt("top", returnPlace >= 0 || row == null ? returnTop : row.getTop());
    }

    void restore(Bundle place) {
        try { category = LibraryView.Category.valueOf(place.getString("category", "")); }
        catch (IllegalArgumentException unknown) { return; }
        returnPlace = Math.max(0, place.getInt("place"));
        returnTop = place.getInt("top");
        group = place.getString("group");
        wordsBefore = place.getString("words-before", "");
        placeBefore = place.getParcelable("place-before");
        search.setText(place.getString("words", ""));
        showCategory();
        refresh(false);
    }

    private final BaseAdapter rows = new BaseAdapter() {
        @Override public int getCount() { return listsGroups() ? groups.size() : shown.size(); }
        @Override public Object getItem(int place) { return listsGroups() ? groups.get(place) : shown.get(place); }
        @Override public long getItemId(int place) { return place; }

        @Override public View getView(int place, View old, ViewGroup parent) {
            View view = old == null ? create() : old;
            Row row = (Row) view.getTag();
            row.more.setVisibility(listsGroups() && category != LibraryView.Category.PLAYLISTS ? View.GONE : View.VISIBLE);
            view.setAlpha(list.hides(place) ? 0 : 1);
            if (listsGroups()) {
                LibraryView.Group of = groups.get(place);
                row.title.setText(nameOf(of));
                row.title.setTextColor(Ui.TEXT);
                row.artist.setText(ui.say(R.string.song_count, of.songs.size()));
                row.heart.setVisibility(View.GONE);
                view.setBackgroundColor(0);
                if (of.songs.isEmpty()) shell.covers().showLarge(row.cover, "");
                else shell.covers().showSmall(row.cover, of.songs.get(0));
                ui.label(row.more, R.drawable.ic_ui_more, Ui.MUTED, R.string.playlist_menu);
                row.more.setOnClickListener(tapped -> showPlaylistMenu(tapped, of.key));
                return view;
            }
            LibraryIndex.Song song = shown.get(place);
            boolean current = song.uri.equals(shell.currentUri());
            row.title.setText(song.title);
            row.title.setTextColor(current ? Ui.GREEN : Ui.TEXT);
            row.artist.setText(LibraryView.credits(song.artist, song.album, ui.say(R.string.unknown_artist)));
            view.setBackgroundColor(current ? Ui.CURRENT : 0);
            shell.covers().showSmall(row.cover, song);
            boolean favorite = shell.favorites().contains(song.uri);
            row.heart.setVisibility(favorite ? View.VISIBLE : View.GONE);
            boolean picked = chosen != null && chosen.contains(song.uri);
            if (picked) view.setBackgroundColor(Ui.CURRENT);
            ui.label(row.more, sortable() ? R.drawable.ic_ui_drag : chosen == null ? R.drawable.ic_ui_more : picked ? R.drawable.ic_ui_checked : R.drawable.ic_ui_circle,
                    picked ? Ui.GREEN : Ui.MUTED, sortable() ? R.string.move_song : chosen == null ? R.string.song_menu : picked ? R.string.chosen : R.string.not_chosen);
            // While selecting, the row takes the finger, so that it can slide on from the circles too.
            row.more.setOnClickListener(chosen == null ? tapped -> showMenu(tapped, song) : null);
            row.more.setClickable(chosen == null);
            return view;
        }

        private View create() {
            Row row = new Row();
            LinearLayout view = ui.stack(LinearLayout.HORIZONTAL);
            view.setMinimumHeight(ui.dp(64));
            view.setPadding(ui.dp(16), ui.dp(6), ui.dp(8), ui.dp(6));
            row.cover = ui.cover(8);
            view.addView(row.cover, ui.size(48, 48, 0));
            LinearLayout names = ui.stack(LinearLayout.VERTICAL);
            names.setPadding(ui.dp(12), 0, ui.dp(4), 0);
            row.title = ui.line(16, Ui.TEXT, true);
            row.artist = ui.line(14, Ui.MUTED, false);
            names.addView(row.title);
            LinearLayout below = ui.stack(LinearLayout.HORIZONTAL);
            row.heart = new ImageView(ui.context);
            ui.label(row.heart, R.drawable.ic_ui_heart_full, Ui.GREEN, R.string.favorite);
            LinearLayout.LayoutParams heartSize = ui.size(13, 13, 0);
            heartSize.setMarginEnd(ui.dp(5));
            below.addView(row.heart, heartSize);
            below.addView(row.artist, ui.size(0, Ui.WRAP, 1));
            names.addView(below);
            view.addView(names, ui.size(0, Ui.WRAP, 1));
            row.more = ui.icon(R.drawable.ic_ui_more, Ui.MUTED, () -> { });
            row.more.setFocusable(false);  // otherwise the list would not get taps on the row
            view.addView(row.more, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
            view.setTag(row);
            return view;
        }
    };
}

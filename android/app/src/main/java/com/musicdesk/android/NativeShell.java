package com.musicdesk.android;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.Rect;
import android.icu.text.Collator;
import android.icu.text.RuleBasedCollator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The native interface: bottom navigation, library, player and settings drawn by Android, and the page only for
 * downloading, editing and what belongs to them. The page is not loaded before one of those is opened, and it never
 * hears of songs or the queue, so that only this class sends orders to the player. See docs/android-native-ui.md.
 */
final class NativeShell {
    enum Tab {
        /** The names of the page's own tabs, which web/player.js switches. */
        PLAY("", R.drawable.ic_ui_tab_play, R.string.tab_play),
        DOWNLOAD("online", R.drawable.ic_ui_tab_download, R.string.tab_download),
        EDIT("custom", R.drawable.ic_ui_tab_edit, R.string.tab_edit),
        SETTINGS("settings", R.drawable.ic_ui_tab_settings, R.string.tab_settings);

        final String page;
        final int picture, name;
        Tab(String page, int picture, int name) { this.page = page; this.picture = picture; this.name = name; }
    }

    private static final String PREF_ON = "native-interface";
    private static final String PREF_ATTEMPTS = "native-interface-attempts";
    private static final int ATTEMPTS = 2;
    private static final int TICK_MS = 500;

    private final MainActivity host;
    private final PlayerLink player;
    private final Covers covers;
    private final SongLyrics lyrics;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ShownPlayback playback = new ShownPlayback();

    private Ui ui;
    private final FrameLayout root;
    private LinearLayout main;
    private FrameLayout content;
    private LibraryScreen library;
    private PlayerScreen playerScreen;
    private SettingsScreen settings;
    private View pageBar;
    private View navigation, mini, miniProgress;
    private ImageView miniCover;
    private TextView miniTitle, miniArtist;
    private ImageButton miniPlay;
    private QueuePanel queuePanel;
    private PlaylistDialogs playlists;
    private final SongDeleter deleter;
    private final Collator order = collator();
    /** Kept, because the list asks with every letter of a search. Null when it has to be sorted again. */
    private List<LibraryIndex.Song> arranged;
    /** Identifies the order of the songs that the panel shows, as the player reports it. */
    private long shownOrder;
    private final Map<Tab, LinearLayout> tabs = new EnumMap<>(Tab.class);
    private Tab tab = Tab.PLAY;
    /** In the settings: those of the page are open, one step further in. */
    private boolean pageSettings;
    private boolean playerOpen, lyricsOpen, loaded, keyboardOpen, resumed, closed;

    private List<LibraryIndex.Song> songs = Collections.emptyList();
    private Map<String, LibraryIndex.Song> byUri = Collections.emptyMap(), byPath = Collections.emptyMap();
    private Set<String> favorites;
    private int searches;
    private boolean accessLost;
    /** Shown for a song that is playing but not in the library any more. */
    private PlaybackQueue.Track stranger;

    /** Only in test builds for now, and only on top of the native player. */
    static boolean available(Context context) { return PlaybackStore.enabled(context); }

    static boolean enabled(Context context) {
        return available(context) && context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).getBoolean(PREF_ON, false);
    }

    /**
     * Notes that this interface is about to be built. The switch to turn it off is inside the app, so if the
     * last attempts never got as far as opened(), it is turned off here instead of failing at every start.
     * One of them is not enough: Android may also end an app that has only just been opened.
     */
    static boolean opening(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
        int before = prefs.getInt(PREF_ATTEMPTS, 0);
        boolean failed = before >= ATTEMPTS;
        // Written at once: a crash would lose what is still waiting to be written.
        if (failed) prefs.edit().putBoolean(PREF_ON, false).remove(PREF_ATTEMPTS).commit();
        else prefs.edit().putInt(PREF_ATTEMPTS, before + 1).commit();
        return !failed;
    }

    static void opened(Context context) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit().remove(PREF_ATTEMPTS).apply();
    }

    static void setEnabled(Context context, boolean on) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(PREF_ON, on).apply();
    }

    NativeShell(MainActivity host) {
        this.host = host;
        player = new PlayerLink(host);
        covers = new Covers(host);
        lyrics = new SongLyrics(host);
        deleter = new SongDeleter(host, worker, new SongDeleter.Listener() {
            @Override public void onAccessNeeded() { explainFolderAccess(); }
            @Override public void onDone(LibraryIndex.Song song, boolean deleted) { afterDeleting(song, deleted); }
        });
        favorites = AppSettings.get(host).favorites();
        root = new FrameLayout(host);
        root.setBackgroundColor(Ui.BAR);
        // Before Android 9 the first field gets the focus by itself, and the keyboard comes up at every start.
        // The screen reader must not take the whole interface for one item because of that.
        root.setFocusableInTouchMode(true);
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // From Android 15 on, the app reaches below the status bar and the navigation bar.
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            // Otherwise the page would leave room for the bars a second time.
            return Build.VERSION.SDK_INT >= 30 ? WindowInsets.CONSUMED : insets.consumeSystemWindowInsets();
        });
        root.getViewTreeObserver().addOnGlobalLayoutListener(this::watchKeyboard);
        build();
        showReport(player.state());
    }

    View view() { return root; }
    Covers covers() { return covers; }
    List<LibraryIndex.Song> songs() { return songs; }
    /** All songs in the order the user has chosen. */
    List<LibraryIndex.Song> arranged() {
        if (arranged == null) arranged = arrange(songs);
        return arranged;
    }

    List<LibraryIndex.Song> arrange(List<LibraryIndex.Song> sorted) {
        return LibraryView.arrange(sorted, order(), orderReversed(), order::compare);
    }

    LibraryView.Order order() { return LibraryView.Order.of(AppSettings.get(host).value("musicdesk-library-order")); }
    boolean orderReversed() { return LibraryView.Order.reversed(AppSettings.get(host).value("musicdesk-library-order")); }

    void setOrder(LibraryView.Order by, boolean reversed) {
        if (!AppSettings.get(host).save("musicdesk-library-order", by.saved(reversed))) say(ui.say(R.string.not_saved));
        arranged = null;
    }

    Set<String> favorites() { return favorites; }
    boolean searching() { return searches > 0; }
    boolean accessLost() { return accessLost; }
    String currentUri() { return playback.uri(); }
    int sleepMinutes() { return playback.sleepMinutes(System.currentTimeMillis()); }

    // ---- Layout ----

    /** Also used again when the language was changed; the page moves over as it is. */
    private void build() {
        ui = new Ui(host, AppSettings.get(host).value("musicdesk-language"));
        playlists = new PlaylistDialogs(this, ui, PlaylistStore.get(host));
        root.removeAllViews();
        if (content != null) content.removeAllViews();
        main = ui.stack(LinearLayout.VERTICAL);
        main.setBackgroundColor(Ui.BACKGROUND);
        content = new FrameLayout(host);
        library = new LibraryScreen(this, ui);
        content.addView(library.view);
        settings = new SettingsScreen(this, host, ui);
        content.addView(settings.view);
        pageBar = buildPageBar();
        main.addView(pageBar, ui.size(Ui.FILL, 56, 0));
        if (host.webView != null) content.addView(host.webView);
        main.addView(content, ui.size(Ui.FILL, 0, 1));
        mini = buildMini();
        LinearLayout.LayoutParams miniSize = ui.size(Ui.FILL, Ui.WRAP, 0);
        miniSize.setMargins(ui.dp(8), 0, ui.dp(8), ui.dp(8));
        main.addView(mini, miniSize);
        navigation = buildNavigation();
        main.addView(navigation, ui.size(Ui.FILL, Ui.WRAP, 0));
        root.addView(main);
        playerScreen = new PlayerScreen(this, ui);
        root.addView(playerScreen.view);
        queuePanel = new QueuePanel(this, ui);
        root.addView(queuePanel.view);
        library.refresh(true);
        showSong();
        arrange();
    }

    /** Above the page while it shows its part of the settings. */
    private View buildPageBar() {
        LinearLayout bar = ui.stack(LinearLayout.HORIZONTAL);
        bar.setPadding(ui.dp(4), 0, ui.dp(16), 0);
        ImageButton back = ui.icon(R.drawable.ic_ui_back, Ui.TEXT, () -> open(Tab.SETTINGS));
        back.setContentDescription(ui.say(R.string.back));
        bar.addView(back, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        TextView title = ui.line(18, Ui.TEXT, true);
        title.setText(ui.say(R.string.page_settings));
        bar.addView(title, ui.size(0, Ui.WRAP, 1));
        return bar;
    }

    private View buildMini() {
        FrameLayout frame = new FrameLayout(host);
        frame.setBackground(ui.box(Ui.RAISED, 14, 0xFF39413B));
        frame.setClipToOutline(true);
        LinearLayout row = ui.stack(LinearLayout.HORIZONTAL);
        row.setPadding(ui.dp(8), ui.dp(7), ui.dp(4), ui.dp(7));
        miniCover = ui.cover(8);
        row.addView(miniCover, ui.size(48, 48, 0));
        LinearLayout names = ui.stack(LinearLayout.VERTICAL);
        names.setPadding(ui.dp(10), 0, ui.dp(4), 0);
        miniTitle = ui.line(15, Ui.TEXT, true);
        miniArtist = ui.line(13, Ui.MUTED, false);
        names.addView(miniTitle);
        names.addView(miniArtist);
        row.addView(names, ui.size(0, Ui.WRAP, 1));
        miniPlay = ui.icon(R.drawable.ic_ui_play, Ui.TEXT, this::togglePlaying);
        row.addView(miniPlay, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        // On a very narrow screen the title needs the room more.
        if (host.getResources().getConfiguration().smallestScreenWidthDp >= 350) {
            ImageButton next = ui.icon(R.drawable.ic_ui_next, Ui.TEXT, () -> control("next"));
            next.setContentDescription(ui.say(R.string.next));
            row.addView(next, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        }
        ImageButton queue = ui.icon(R.drawable.ic_ui_queue, Ui.TEXT, this::openQueue);
        queue.setContentDescription(ui.say(R.string.queue));
        row.addView(queue, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        frame.addView(row);
        miniProgress = new View(host);
        miniProgress.setBackgroundColor(Ui.GREEN);
        miniProgress.setPivotX(0);
        frame.addView(miniProgress, new FrameLayout.LayoutParams(Ui.FILL, ui.dp(2), Gravity.BOTTOM));
        frame.setOnClickListener(view -> openPlayer());
        Ui.asButton(frame);
        return frame;
    }

    private View buildNavigation() {
        LinearLayout bar = ui.stack(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(Ui.BAR);
        tabs.clear();
        for (Tab each : Tab.values()) {
            LinearLayout button = ui.stack(LinearLayout.VERTICAL);
            button.setGravity(Gravity.CENTER);
            button.setPadding(0, ui.dp(8), 0, ui.dp(8));
            ImageView picture = new ImageView(host);
            picture.setImageResource(each.picture);
            picture.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            button.addView(picture, ui.size(56, 30, 0));
            TextView name = ui.line(13, Ui.MUTED, false);
            name.setGravity(Gravity.CENTER);
            name.setText(ui.say(each.name));
            button.addView(name);
            button.setOnClickListener(view -> open(each));
            button.setContentDescription(ui.say(each.name));
            Ui.asButton(button);
            tabs.put(each, button);
            bar.addView(button, ui.size(0, Ui.WRAP, 1));
        }
        return bar;
    }

    void arrange() {
        boolean known = !playback.uri().isEmpty();
        boolean wide = host.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        library.view.setVisibility(tab == Tab.PLAY ? View.VISIBLE : View.GONE);
        settings.view.setVisibility(tab == Tab.SETTINGS && !pageSettings ? View.VISIBLE : View.GONE);
        pageBar.setVisibility(pageSettings ? View.VISIBLE : View.GONE);
        if (host.webView != null) host.webView.setVisibility(pageOpen() ? View.VISIBLE : View.GONE);
        // Fields need the room, as in the page so far.
        mini.setVisibility(known && !keyboardOpen && tab != Tab.EDIT && !library.selecting() ? View.VISIBLE : View.GONE);
        navigation.setVisibility(keyboardOpen ? View.GONE : View.VISIBLE);
        main.setVisibility(playerOpen ? View.INVISIBLE : View.VISIBLE);
        playerScreen.view.setVisibility(playerOpen ? View.VISIBLE : View.GONE);
        for (Map.Entry<Tab, LinearLayout> entry : tabs.entrySet()) {
            boolean on = entry.getKey() == tab;
            entry.getValue().setSelected(on);
            entry.getValue().getChildAt(1).setVisibility(wide ? View.GONE : View.VISIBLE);
            ImageView picture = (ImageView) entry.getValue().getChildAt(0);
            picture.setImageTintList(android.content.res.ColorStateList.valueOf(on ? Ui.GREEN : Ui.MUTED));
            picture.setBackground(on ? ui.box(0x29B8F36B, 15) : null);
            ((TextView) entry.getValue().getChildAt(1)).setTextColor(on ? Ui.GREEN : Ui.MUTED);
        }
    }

    void onConfigurationChanged(Configuration screen) {
        queuePanel.close();  // its height depends on that of the screen
        playerScreen.arrange(screen);
        library.arrange(screen);
        arrange();
    }

    private void watchKeyboard() {
        Rect visible = new Rect();
        root.getWindowVisibleDisplayFrame(visible);
        boolean open = root.getRootView().getHeight() - visible.bottom > ui.dp(150);
        if (open == keyboardOpen) return;
        keyboardOpen = open;
        arrange();
    }

    void hideKeyboard() {
        if (!keyboardOpen) return;
        host.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    // ---- Navigation ----

    /** Whether the page belongs on the screen, perhaps behind the player. */
    private boolean pageOpen() { return tab == Tab.DOWNLOAD || tab == Tab.EDIT || pageSettings; }

    void open(Tab chosen) { open(chosen, false); }

    void openPageSettings() { open(Tab.SETTINGS, true); }

    private void open(Tab chosen, boolean inPage) {
        if (chosen == tab && inPage == pageSettings && !playerOpen) return;
        boolean fromPage = pageOpen();
        tab = chosen;
        pageSettings = inPage;
        playerOpen = false;
        queuePanel.close();
        library.stopSelecting();
        hideKeyboard();
        if (pageOpen()) {
            if (host.webView == null) content.addView(host.createPage());
            else host.webView.evaluateJavascript("window.openPageTab && window.openPageTab('" + chosen.page + "')", null);
        } else if (fromPage) host.refreshLibrary(false);  // a song may have been downloaded or edited
        if (chosen == Tab.SETTINGS && !inPage) settings.refresh();
        arrange();
    }

    /** The page went to another of its tabs by itself, for example from a link; "local" is the library here. */
    void openPageTab(String name) {
        if (name.equals(Tab.SETTINGS.page)) openPageSettings();
        else for (Tab each : Tab.values()) if (each.page.equals(name.equals("local") ? "" : name) && each != tab) open(each);
    }

    String pageTab() { return tab.page; }

    void openPlayer() {
        if (playback.uri().isEmpty()) return;
        hideKeyboard();
        playerOpen = true;
        showLyrics();
        showState();
        arrange();
    }

    void toggleLyrics() {
        lyricsOpen = !lyricsOpen;
        showLyrics();
        showState();
    }

    /** They are only read while somebody looks at them: that takes a copy of the song, and Python. */
    private void showLyrics() {
        playerScreen.showLyrics(lyricsOpen);
        String uri = playback.uri();
        // Before the library is there, the date of the song is not known, and it would be read twice.
        if (!lyricsOpen || !playerOpen || !loaded || uri.isEmpty()) return;
        LyricsPanel panel = playerScreen.lyrics;
        panel.setTranslate(translates());
        LibraryIndex.Song song = byUri.get(uri);
        long modified = song == null ? 0 : song.modified;
        if (panel.expect(SongLyrics.key(uri, modified))) lyrics.read(uri, song == null ? "" : song.name, modified, text -> {
            if (closed || panel != playerScreen.lyrics) return;
            panel.showText(text, uri, song == null ? "" : song.path);
            showState();
        });
    }

    /** Another line may be the one being sung now. */
    void lyricsMoved() { showState(); }

    /** On unless it was switched off, as in the page. */
    boolean translates() { return !AppSettings.get(host).value("musicdesk-bilingual-lyrics").equals("0"); }

    void toggleTranslation() {
        boolean on = !translates();
        if (!AppSettings.get(host).save("musicdesk-bilingual-lyrics", on ? "1" : "0")) {
            say(ui.say(R.string.not_saved));
            return;
        }
        playerScreen.lyrics.setTranslate(on);
        settings.showTranslation();
        tellPage("bilingualLyricsToggle", "checked", String.valueOf(on));
    }

    /** A page that is already loaded has its own copy of a setting. Only for values this app made itself. */
    private void tellPage(String field, String property, String value) {
        if (host.webView != null) host.webView.evaluateJavascript("(field => { if (!field || field." + property + " === " + value + ") return; field." + property
                + " = " + value + "; field.dispatchEvent(new Event('change')); })(document.getElementById('" + field + "'))", null);
    }

    void changeLanguage(String language) {
        tellPage("languageSelect", "value", "'" + language + "'");
        Bundle place = new Bundle();
        library.save(place);
        int scrolled = settings.place();
        build();
        library.restore(place);
        settings.returnTo(scrolled);
        settings.refresh();
    }

    /** From a line of the lyrics, also when the music was paused. */
    void playFrom(double seconds) {
        seek(seconds);
        if (!playback.playing()) togglePlaying();
    }

    void closePlayer() {
        playerOpen = false;
        arrange();
    }

    /** Closes what is on top. Returns false when there is nothing left but the app itself. */
    boolean back() {
        if (queuePanel.isOpen()) { queuePanel.close(); return true; }
        if (library.stopSelecting()) return true;
        if (playerOpen) { closePlayer(); return true; }
        if (pageSettings) { open(Tab.SETTINGS); return true; }
        if (tab != Tab.PLAY) { open(Tab.PLAY); return true; }
        return library.back();
    }

    /** Whether the page is what can be seen and used now. */
    boolean showsPage() { return pageOpen() && !playerOpen && !queuePanel.isOpen(); }

    void chooseFolder() { host.pickMusicFolder(); }

    void findMusic() { host.findMusicFolders(); }

    void showPhoneFolders(JSONArray folders, boolean allowed) {
        if (!closed) FolderChooser.show(ui, folders, allowed, host::openAppSettings, this::showFolderSongs, this::choosePhoneFolders);
    }

    private void showFolderSongs(String folder, String name) {
        List<LibraryIndex.Song> found = new ArrayList<>();
        int[] shortest = {0};
        work(() -> {
            List<LibraryIndex.Song> there = LibraryStore.get(host).songsIn(folder);
            if (there != null) found.addAll(there);
            sort(found);
            shortest[0] = LibraryStore.get(host).shortest();
        }, () -> FolderChooser.showSongs(ui, name, found, shortest[0] * 1000L));
    }

    /** @param choices null stops using the phone's own list */
    void choosePhoneFolders(Map<String, Boolean> choices) {
        if (!host.usePhoneList(choices)) say(ui.say(R.string.not_saved));
        settings.refresh();
    }

    void announceFolders(List<String> names) {
        if (!closed && !names.isEmpty()) say(names.size() == 1 ? ui.say(R.string.new_folder, names.get(0)) : ui.say(R.string.new_folders, names.size()));
    }

    /** For what reads or writes files; {@code then} runs on the main thread, unless the interface is gone. */
    void work(Runnable files, Runnable then) {
        worker.execute(() -> {
            files.run();
            handler.post(() -> { if (!closed) then.run(); });
        });
    }

    void showUpdate() { settings.showUpdate(); }

    void onCallPermission() { settings.sendRules(); }

    void setEqualizer(String values) { player.setEqualizer(values, !playback.uri().isEmpty()); }

    void setInterruptionRules(String rules) { player.setInterruptionRules(rules, !playback.uri().isEmpty()); }

    // ---- Library ----

    /** Reads the songs as they are known now. Scans call this again whenever they have found something. */
    void loadSongs() {
        if (closed) return;
        worker.execute(() -> {
            List<LibraryIndex.Song> sorted = LibraryStore.get(host).songs();
            sort(sorted);
            Map<String, LibraryIndex.Song> index = new HashMap<>(), paths = new HashMap<>();
            for (LibraryIndex.Song song : sorted) {
                index.put(song.uri, song);
                if (!song.path.isEmpty()) paths.put(PhoneFolders.key(song.path), song);
            }
            handler.post(() -> {
                if (closed) return;
                boolean first = songs.isEmpty();
                songs = sorted;
                arranged = null;
                byUri = index;
                byPath = paths;
                loaded = true;
                library.refresh(first);
                showSong();
                if (tab == Tab.SETTINGS) settings.refresh();
            });
        });
    }

    /** The same order as in library_sort.js: "Night 2" before "Night 10", capitals and accents alike. */
    private static Collator collator() {
        Collator rules = Collator.getInstance();
        rules.setStrength(Collator.PRIMARY);
        if (rules instanceof RuleBasedCollator) ((RuleBasedCollator) rules).setNumericCollation(true);
        return rules;
    }

    private static void sort(List<LibraryIndex.Song> songs) {
        Collator rules = collator();
        songs.sort((a, b) -> {
            int order = rules.compare(a.title, b.title);
            if (order == 0) order = rules.compare(a.artist, b.artist);
            if (order == 0) order = rules.compare(a.album, b.album);
            return order != 0 ? order : rules.compare(a.folderPath, b.folderPath);
        });
    }

    List<LibraryView.Group> groups(LibraryView.Category by, String search) {
        return by == LibraryView.Category.PLAYLISTS ? LibraryView.playlists(PlaylistStore.get(host).now(), byUri, byPath, search, order::compare)
                : LibraryView.groups(songs, by, search, order::compare);
    }

    PlaylistDialogs playlists() { return playlists; }

    void addToPlaylist(List<LibraryIndex.Song> chosen) { playlists.addSomewhere(chosen); }

    List<Playlists.Playlist> sortedPlaylists() {
        List<Playlists.Playlist> sorted = new ArrayList<>(PlaylistStore.get(host).now().all());
        sorted.sort((a, b) -> order.compare(a.name(), b.name()));
        return sorted;
    }

    void playlistsChanged() { library.refresh(false); }

    LibraryIndex.Song song(String uri) { return byUri.get(uri); }

    void searchStarted() {
        searches++;
        library.refresh(false);
    }

    void searchEnded(boolean unreadable) {
        searches = Math.max(0, searches - 1);
        accessLost = unreadable;
        loadSongs();
    }

    void toggleFavorite(String uri) {
        if (uri.isEmpty()) return;
        boolean added = favorites.add(uri);
        if (!added) favorites.remove(uri);
        if (!AppSettings.get(host).saveFavorites(favorites)) {
            if (added) favorites.remove(uri); else favorites.add(uri);
            Toast.makeText(host, ui.say(R.string.not_saved), Toast.LENGTH_LONG).show();
        }
        library.refresh(false);
        showSong();
    }

    int recentDays() {
        try { return Math.max(1, Integer.parseInt(AppSettings.get(host).value("musicdesk-recent-days"))); }
        catch (NumberFormatException neverChosen) { return 30; }
    }

    void setRecentDays(int days) { AppSettings.get(host).save("musicdesk-recent-days", String.valueOf(days)); }

    // ---- Player ----

    /** Says itself whether to shuffle, because the switch for that is on another screen and may have been forgotten. */
    void playAll(List<LibraryIndex.Song> list, boolean shuffled) {
        if (list.isEmpty()) return;
        playback.setShuffle(shuffled);
        playAll(list);
    }

    void playAll(List<LibraryIndex.Song> list) {
        if (!list.isEmpty()) play(list, playback.shuffle() ? (int) (Math.random() * list.size()) : 0);
    }

    /** The list as it is shown becomes the queue, with the mode that is already chosen. */
    void play(List<LibraryIndex.Song> list, int place) {
        LibraryIndex.Song first = list.get(place);
        List<LibraryIndex.Song> chosen = new ArrayList<>(list);
        String mode = playback.mode();
        long request = System.currentTimeMillis();
        host.askForNotifications();
        host.quietPage();
        playback.start(first.uri, request);
        showSong();
        worker.execute(() -> {
            List<PlaybackQueue.Track> tracks = new ArrayList<>();
            for (LibraryIndex.Song song : chosen) tracks.add(track(song, tracks.size()));
            PlaybackQueue queue = new PlaybackQueue(tracks, place, "sequential");
            queue.resumeAt(first.uri, mode);  // shuffles when that is on, with the chosen song first
            send(queue, request);
        });
        checkSoon();
    }

    private static PlaybackQueue.Track track(LibraryIndex.Song song, int place) {
        return new PlaybackQueue.Track(song.uri, song.title, song.artist, song.album, place);
    }

    private void send(PlaybackQueue queue, long request) {
        try { player.playQueue(PlaybackStore.toJson(queue).put("request", request).toString()); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    /** The player skips a song it cannot read; its report about the next one came while this one was expected. */
    private void checkSoon() {
        handler.postDelayed(() -> { if (!closed) showReport(player.state()); }, ShownPlayback.SETTLE_MS + 500);
    }

    /** With nothing to go after, the songs start at once. */
    void playNext(List<LibraryIndex.Song> chosen) {
        List<PlaybackQueue.Track> tracks = new ArrayList<>();
        for (LibraryIndex.Song song : chosen) if (!song.uri.equals(playback.uri())) tracks.add(track(song, 0));
        if (playback.uri().isEmpty()) {
            playAll(chosen);
            return;
        }
        if (tracks.isEmpty()) return;  // only the song that is playing
        player.playNext(tracks);
        say(tracks.size() == 1 ? ui.say(R.string.plays_next, tracks.get(0).title) : ui.say(R.string.songs_play_next, tracks.size()));
    }

    void say(String message) { Toast.makeText(host, message, Toast.LENGTH_LONG).show(); }

    void ask(String title, String text, int yes, Runnable confirmed) {
        AlertDialog dialog = new AlertDialog.Builder(host, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle(title).setMessage(text)
                .setNegativeButton(ui.say(R.string.cancel), null).setPositiveButton(ui.say(yes), (question, button) -> confirmed.run()).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Ui.RED);
    }

    // ---- Queue ----

    void openQueue() {
        if (playback.uri().isEmpty()) return;
        hideKeyboard();
        queuePanel.show(Collections.emptyList(), false);
        queuePanel.open();
        readQueue(true, 3);
    }

    /** @param tries the file is unreadable for a moment while the player writes it */
    private void readQueue(boolean first, int tries) {
        worker.execute(() -> {
            PlaybackQueue queue = queueNow();
            handler.post(() -> {
                if (closed || !queuePanel.isOpen()) return;
                if (queue != null) queuePanel.show(queue.tracks(), first);
                else if (tries > 1) handler.postDelayed(() -> { if (!closed) readQueue(first, tries - 1); }, 200);
            });
        });
    }

    private PlaybackQueue queueNow() {
        try { return PlaybackStore.toQueue(new JSONObject(player.queue())); }
        catch (JSONException none) { return null; }
    }

    void playFromQueue(String uri) {
        if (uri.equals(playback.uri())) {
            if (!playback.playing()) togglePlaying();
            return;
        }
        long request = System.currentTimeMillis();
        host.quietPage();
        playback.start(uri, request);
        showSong();
        worker.execute(() -> {
            PlaybackQueue queue = queueNow();
            // Its own mode, so that the order stays as it is shown.
            if (queue != null && queue.resumeAt(uri, queue.mode())) send(queue, request);
        });
        checkSoon();
    }

    void moveInQueue(String uri, String after) { player.moveSong(uri, after); }

    void removeFromQueue(List<String> uris) { if (!playback.uri().isEmpty()) player.removeSongs(uris); }

    /** Only the queue: the songs stay in the library. */
    void clearQueue() {
        queuePanel.close();
        playerOpen = false;
        player.stop();
        playback.clear(System.currentTimeMillis());
        showSong();
    }

    // ---- Hiding and deleting ----

    /** The files stay; the settings can show the songs again. */
    void hide(List<LibraryIndex.Song> chosen) {
        List<String> uris = new ArrayList<>();
        for (LibraryIndex.Song song : chosen) uris.add(song.uri);
        if (uris.isEmpty()) return;
        worker.execute(() -> {
            boolean hidden = LibraryStore.get(host).hide(uris);
            handler.post(() -> {
                if (closed) return;
                say(hidden ? ui.say(R.string.hidden_songs, uris.size()) : ui.say(R.string.not_saved));
                if (!hidden) return;
                removeFromQueue(uris);
                loadSongs();
            });
        });
    }

    void askToDelete(LibraryIndex.Song song) {
        ask(ui.say(R.string.delete_title), ui.say(R.string.delete_text, song.title, song.name), R.string.delete, () -> deleter.delete(song));
    }

    private void explainFolderAccess() {
        if (closed) return;
        new AlertDialog.Builder(host, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle(ui.say(R.string.access_title)).setMessage(ui.say(R.string.access_text))
                .setNegativeButton(ui.say(R.string.cancel), (question, button) -> deleter.cancel())
                .setPositiveButton(ui.say(R.string.choose_folder), (question, button) -> deleter.pickFolder())
                .setOnCancelListener(question -> deleter.cancel()).show();
    }

    void onDeleteResult(int request, int result, android.content.Intent data) { deleter.onResult(request, result, data); }

    private void afterDeleting(LibraryIndex.Song song, boolean deleted) {
        PlaylistStore store = PlaylistStore.get(host);
        if (deleted && store.now().contain(song)) store.change(lists -> lists.forget(song));
        if (closed) {
            if (deleted) LibraryStore.get(host).forget(song);
            return;
        }
        say(ui.say(deleted ? R.string.deleted : R.string.not_deleted, song.title));
        if (!deleted) return;
        removeFromQueue(Collections.singletonList(song.uri));
        if (favorites.contains(song.uri)) toggleFavorite(song.uri);
        worker.execute(() -> LibraryStore.get(host).forget(song));
        loadSongs();
    }

    void togglePlaying() {
        long now = System.currentTimeMillis();
        if (playback.playing()) player.pause();
        else {
            host.quietPage();
            double seconds = playback.resumeAt(now);
            playback.seek(seconds, now);
            player.play(seconds);
        }
        playback.setPlaying(!playback.playing(), now);
        showState();
    }

    void seek(double seconds) {
        playback.seek(seconds, System.currentTimeMillis());
        player.seek(seconds);
        showState();
    }

    /** "next", "previous", "toggle_shuffle" or "toggle_repeat"; the player's report then shows the result. */
    void control(String command) { player.control(command); }

    /** What is known about the song that is playing. One outside the library only has its names. */
    void showDetails() { showDetails(playback.uri()); }

    void showDetails(String uri) {
        if (uri.isEmpty()) return;
        LibraryIndex.Song song = byUri.get(uri);
        StringBuilder text = new StringBuilder();
        boolean current = uri.equals(playback.uri());
        addDetail(text, R.string.detail_title, song != null ? song.title : stranger != null ? stranger.title : "");
        addDetail(text, R.string.detail_artist, LibraryView.credits(song != null ? song.artist : stranger != null ? stranger.artist : "", "", ""));
        addDetail(text, R.string.detail_album, LibraryView.credits("", song != null ? song.album : stranger != null ? stranger.album : "", ""));
        if (current && playback.duration() > 0) addDetail(text, R.string.detail_length, ShownPlayback.clock(playback.duration()));
        if (song != null) {
            addDetail(text, R.string.detail_file, song.name);
            addDetail(text, R.string.detail_folder, PhoneFolders.folderOf(song.path).replaceFirst("^[^:]*:", ""));
            if (song.added > 0) addDetail(text, R.string.detail_added,
                    java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, "en".equals(ui.language) ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE).format(new java.util.Date(song.added)));
        }
        AlertDialog dialog = new AlertDialog.Builder(host, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(ui.say(R.string.song_details)).setMessage(text.toString().trim()).setPositiveButton(ui.say(R.string.close), null).show();
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setTextIsSelectable(true);
    }

    private void addDetail(StringBuilder text, int label, String value) {
        if (!value.isEmpty()) text.append(ui.say(label)).append("\n").append(value).append("\n\n");
    }

    void setSleepTimer(int minutes) { player.setSleepTimer(minutes); }

    /** @param state the player's report as JSON, or "" when nothing was played yet */
    void showReport(String state) {
        JSONObject report;
        try { report = new JSONObject(state); } catch (JSONException nothingPlayed) { return; }
        long now = System.currentTimeMillis();
        String before = playback.uri();
        if (!playback.report(report.optString("uri"), report.optDouble("position", 0), report.optDouble("duration", 0), report.optBoolean("playing"),
                report.optString("mode", "sequential"), report.optString("sleep"), report.optLong("time", now), now)) return;
        if (before.equals(playback.uri())) showState(); else showSong();
        if (playback.uri().isEmpty()) {
            queuePanel.close();
            closePlayer();
        }
        if (report.optLong("order") != shownOrder) {
            shownOrder = report.optLong("order");
            if (queuePanel.isOpen()) readQueue(false, 3);
        }
    }

    private void showSong() {
        String uri = playback.uri();
        LibraryIndex.Song song = byUri.get(uri);
        if (song == null && !uri.isEmpty() && (stranger == null || !stranger.uri.equals(uri))) stranger = findInQueue(uri);
        String title = song != null ? song.title : stranger != null ? stranger.title : "";
        String artist = song != null ? song.artist : stranger != null ? stranger.artist : "";
        String album = song != null ? song.album : stranger != null ? stranger.album : "";
        miniTitle.setText(title);
        String by = title.isEmpty() ? "" : LibraryView.credits(artist, "", ui.say(R.string.unknown_artist));
        miniArtist.setText(by);
        mini.setContentDescription(ui.say(R.string.open_player) + ", " + title + ", " + by);
        if (song != null) covers.showSmall(miniCover, song);
        else covers.showLarge(miniCover, uri);
        playerScreen.showSong(uri, title, title.isEmpty() ? "" : LibraryView.credits(artist, album, by), favorites.contains(uri));
        library.refreshRows();
        queuePanel.refreshRows();
        showLyrics();
        showState();
        arrange();
    }

    private PlaybackQueue.Track findInQueue(String uri) {
        PlaybackQueue queue = queueNow();
        if (queue != null) for (PlaybackQueue.Track track : queue.tracks()) if (track.uri.equals(uri)) return track;
        return null;
    }

    private void showState() {
        ui.label(miniPlay, playback.playing() ? R.drawable.ic_ui_pause : R.drawable.ic_ui_play, Ui.TEXT,
                playback.playing() ? R.string.pause : R.string.play);
        playerScreen.showState(playback);
        tick();
    }

    /** Moves the time on, but only while somebody can see it. */
    private void tick() {
        handler.removeCallbacks(tick);
        if (resumed && playback.overdue(System.currentTimeMillis())) {
            showReport(player.state());
            if (!playback.playing()) return;
        }
        double part = playback.duration() > 0 ? playback.position(System.currentTimeMillis()) / playback.duration() : 0;
        miniProgress.setScaleX((float) part);
        if (playerOpen) playerScreen.showTime(playback);
        if (resumed && playback.playing()) handler.postDelayed(tick, untilTick());
    }

    private final Runnable tick = this::tick;

    /** A line of the lyrics must light up when it is sung, not at the next round half second. */
    private long untilTick() {
        double next = playerOpen && lyricsOpen ? playerScreen.lyrics.untilNext(playback.position(System.currentTimeMillis())) : -1;
        return next < 0 ? TICK_MS : Math.min(TICK_MS, (long) (next * 1000) + 10);
    }

    // ---- Life ----

    void onResume() {
        resumed = true;
        showReport(player.state());
        if (tab == Tab.SETTINGS) settings.refresh();  // back from a permission
        tick();
    }

    void onPause() { resumed = false; }

    /** Android may close the app behind the lock screen while the music goes on; then it has to open as it was left. */
    Bundle save() {
        Bundle place = new Bundle();
        place.putString("tab", tab.name());
        place.putBoolean("page-settings", pageSettings);
        place.putInt("settings-place", settings.place());
        place.putBoolean("player", playerOpen);
        place.putBoolean("lyrics", lyricsOpen);
        library.save(place);
        return place;
    }

    void restore(Bundle place) {
        library.restore(place);
        settings.returnTo(place.getInt("settings-place"));
        for (Tab each : Tab.values()) if (each.name().equals(place.getString("tab"))) open(each, place.getBoolean("page-settings"));
        lyricsOpen = place.getBoolean("lyrics");
        if (place.getBoolean("player")) openPlayer();
    }

    void close() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        covers.close();
        lyrics.close();
        root.removeAllViews();
        content.removeAllViews();
    }
}

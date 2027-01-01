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
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The native interface: bottom navigation, library and player drawn by Android, and the page only for
 * downloading, editing and settings. The page is not loaded before one of those is opened, and it never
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
    private static final String PREF_OPENING = "native-interface-opening";
    private static final int TICK_MS = 500;

    private final MainActivity host;
    private final PlayerLink player;
    private final Covers covers;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ShownPlayback playback = new ShownPlayback();

    private Ui ui;
    private final FrameLayout root;
    private LinearLayout main;
    private FrameLayout content;
    private LibraryScreen library;
    private PlayerScreen playerScreen;
    private View navigation, mini, miniProgress;
    private ImageView miniCover;
    private TextView miniTitle, miniArtist;
    private ImageButton miniPlay;
    private final Map<Tab, LinearLayout> tabs = new EnumMap<>(Tab.class);
    private Tab tab = Tab.PLAY;
    private boolean playerOpen, keyboardOpen, resumed, closed;

    private List<LibraryIndex.Song> songs = Collections.emptyList();
    private Map<String, LibraryIndex.Song> byUri = Collections.emptyMap();
    private Set<String> favorites;
    private int searches;
    private boolean accessLost;
    /** Shown for a song that is playing but not in the library any more. */
    private PlaybackQueue.Track stranger;

    /** Only in test builds for now, and only on top of the native player. */
    static boolean available(Context context) { return BuildConfig.DEBUG && PlaybackStore.enabled(context); }

    static boolean enabled(Context context) {
        return available(context) && context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).getBoolean(PREF_ON, false);
    }

    /**
     * Notes that this interface is about to be built. The switch to turn it off is inside the app, so if the
     * last attempt never got as far as opened(), it is turned off here instead of failing at every start.
     */
    static boolean opening(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
        boolean failed = prefs.getBoolean(PREF_OPENING, false);
        // Written at once: a crash would lose what is still waiting to be written.
        if (failed) prefs.edit().putBoolean(PREF_ON, false).remove(PREF_OPENING).commit();
        else prefs.edit().putBoolean(PREF_OPENING, true).commit();
        return !failed;
    }

    static void opened(Context context) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit().remove(PREF_OPENING).apply();
    }

    static void setEnabled(Context context, boolean on) {
        context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(PREF_ON, on).apply();
    }

    NativeShell(MainActivity host) {
        this.host = host;
        player = new PlayerLink(host);
        covers = new Covers(host);
        favorites = AppSettings.get(host).favorites();
        root = new FrameLayout(host);
        root.setBackgroundColor(Ui.BAR);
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
    Set<String> favorites() { return favorites; }
    boolean searching() { return searches > 0; }
    boolean accessLost() { return accessLost; }
    String currentUri() { return playback.uri(); }
    int sleepMinutes() { return playback.sleepMinutes(System.currentTimeMillis()); }

    // ---- Layout ----

    /** Also used again when the language was changed in the settings; the page moves over as it is. */
    private void build() {
        ui = new Ui(host, AppSettings.get(host).value("musicdesk-language"));
        root.removeAllViews();
        if (content != null) content.removeAllViews();
        main = ui.stack(LinearLayout.VERTICAL);
        main.setBackgroundColor(Ui.BACKGROUND);
        content = new FrameLayout(host);
        library = new LibraryScreen(this, ui);
        content.addView(library.view);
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
        library.refresh(true);
        showSong();
        arrange();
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

    private void arrange() {
        boolean known = !playback.uri().isEmpty();
        boolean wide = host.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        library.view.setVisibility(tab == Tab.PLAY ? View.VISIBLE : View.GONE);
        if (host.webView != null) host.webView.setVisibility(tab == Tab.PLAY ? View.GONE : View.VISIBLE);
        // Fields need the room, as in the page so far.
        mini.setVisibility(known && !keyboardOpen && tab != Tab.EDIT ? View.VISIBLE : View.GONE);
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

    void open(Tab chosen) {
        if (chosen == tab && !playerOpen) return;
        boolean fromPage = tab != Tab.PLAY;
        tab = chosen;
        playerOpen = false;
        hideKeyboard();
        if (chosen != Tab.PLAY) {
            if (host.webView == null) content.addView(host.createPage());
            else host.webView.evaluateJavascript("window.openPageTab && window.openPageTab('" + chosen.page + "')", null);
        } else if (fromPage) {
            // A song may have been downloaded or edited, or the language or the folders changed.
            if (!ui.language.equals(AppSettings.get(host).value("musicdesk-language"))) build();
            host.refreshLibrary(false);
        }
        arrange();
    }

    /** The page went to another of its tabs by itself, for example from a link; "local" is the library here. */
    void openPageTab(String name) {
        for (Tab each : Tab.values()) if (each.page.equals(name.equals("local") ? "" : name) && each != tab) open(each);
    }

    String pageTab() { return tab.page; }

    void openPlayer() {
        if (playback.uri().isEmpty()) return;
        hideKeyboard();
        playerOpen = true;
        showState();
        arrange();
    }

    void closePlayer() {
        playerOpen = false;
        arrange();
    }

    /** Closes what is on top. Returns false when there is nothing left but the app itself. */
    boolean back() {
        if (playerOpen) { closePlayer(); return true; }
        if (tab != Tab.PLAY) { open(Tab.PLAY); return true; }
        return library.clearSearch();
    }

    void chooseFolder() { host.pickMusicFolder(); }

    // ---- Library ----

    /** Reads the songs as they are known now. Scans call this again whenever they have found something. */
    void loadSongs() {
        if (closed) return;
        worker.execute(() -> {
            List<LibraryIndex.Song> sorted = LibraryStore.get(host).songs();
            sort(sorted);
            Map<String, LibraryIndex.Song> index = new HashMap<>();
            for (LibraryIndex.Song song : sorted) index.put(song.uri, song);
            handler.post(() -> {
                if (closed) return;
                boolean first = songs.isEmpty();
                songs = sorted;
                byUri = index;
                library.refresh(first);
                showSong();
            });
        });
    }

    /** The same order as in library_sort.js: "Night 2" before "Night 10", capitals and accents alike. */
    private static void sort(List<LibraryIndex.Song> songs) {
        Collator rules = Collator.getInstance();
        rules.setStrength(Collator.PRIMARY);
        if (rules instanceof RuleBasedCollator) ((RuleBasedCollator) rules).setNumericCollation(true);
        songs.sort((a, b) -> {
            int order = rules.compare(a.title, b.title);
            if (order == 0) order = rules.compare(a.artist, b.artist);
            if (order == 0) order = rules.compare(a.album, b.album);
            return order != 0 ? order : rules.compare(a.folderPath, b.folderPath);
        });
    }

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
            for (LibraryIndex.Song song : chosen) tracks.add(new PlaybackQueue.Track(song.uri, song.title, song.artist, song.album, tracks.size()));
            PlaybackQueue queue = new PlaybackQueue(tracks, place, "sequential");
            queue.resumeAt(first.uri, mode);  // shuffles when that is on, with the chosen song first
            try { player.playQueue(PlaybackStore.toJson(queue).put("request", request).toString()); }
            catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        });
        // The player skips a song it cannot read; its report about the next one came while this one was expected.
        handler.postDelayed(() -> { if (!closed) showReport(player.state()); }, ShownPlayback.SETTLE_MS + 500);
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
    void showDetails() {
        String uri = playback.uri();
        if (uri.isEmpty()) return;
        LibraryIndex.Song song = byUri.get(uri);
        StringBuilder text = new StringBuilder();
        addDetail(text, R.string.detail_title, song != null ? song.title : stranger != null ? stranger.title : "");
        addDetail(text, R.string.detail_artist, LibraryView.credits(song != null ? song.artist : stranger != null ? stranger.artist : "", "", ""));
        addDetail(text, R.string.detail_album, LibraryView.credits("", song != null ? song.album : stranger != null ? stranger.album : "", ""));
        if (playback.duration() > 0) addDetail(text, R.string.detail_length, ShownPlayback.clock(playback.duration()));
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
        showState();
        arrange();
    }

    private PlaybackQueue.Track findInQueue(String uri) {
        try {
            PlaybackQueue queue = PlaybackStore.toQueue(new JSONObject(player.queue()));
            if (queue != null) for (PlaybackQueue.Track track : queue.tracks()) if (track.uri.equals(uri)) return track;
        } catch (JSONException none) { /* no title then */ }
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
        if (resumed && playback.playing()) handler.postDelayed(tick, TICK_MS);
    }

    private final Runnable tick = this::tick;

    // ---- Life ----

    void onResume() {
        resumed = true;
        showReport(player.state());
        tick();
    }

    void onPause() { resumed = false; }

    void close() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        covers.close();
        root.removeAllViews();
        content.removeAllViews();
    }
}

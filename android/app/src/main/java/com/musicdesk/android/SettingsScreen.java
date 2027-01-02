package com.musicdesk.android;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the app itself needs to be told. The connection to a computer and the other things that only concern
 * downloading and editing stay in the page, one tap further; see docs/android-native-ui.md.
 */
final class SettingsScreen {
    private static final String LANGUAGE = "musicdesk-language", TRANSLATION = "musicdesk-bilingual-lyrics",
            EQUALIZER = "musicdesk-eq", INTERRUPTIONS = "musicdesk-interruptions";
    private static final String[] BANDS = {"60 Hz", "250 Hz", "1 kHz", "4 kHz", "12 kHz"};
    private static final int LOUDEST = 12;

    private final NativeShell shell;
    private final MainActivity host;
    private final Ui ui;
    private final AppSettings saved;
    final ScrollView view;
    private final LinearLayout column;

    private Row translation, equalizer, preset, callAccess, scan, scanFolders, brief, hidden, notifications, version;
    private LinearLayout bands, folders;
    private final SeekBar[] sliders = new SeekBar[BANDS.length];
    private final TextView[] levels = new TextView[BANDS.length];
    private boolean showing;
    private TextView check, install, cancel, release;
    /** What the last check found, or null. */
    private JSONObject found;
    private boolean checking;
    /** Where to scroll once the folders are listed, which makes the screen long enough; or -1. */
    private int returnPlace = -1;

    SettingsScreen(NativeShell shell, MainActivity host, Ui ui) {
        this.shell = shell;
        this.host = host;
        this.ui = ui;
        saved = AppSettings.get(host);
        view = new ScrollView(host);
        column = ui.stack(LinearLayout.VERTICAL);
        column.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24));
        view.addView(column);
        TextView title = ui.line(24, Ui.TEXT, true);
        title.setText(ui.say(R.string.tab_settings));
        title.setGravity(android.view.Gravity.CENTER_VERTICAL);
        asHeading(title);
        column.addView(title, ui.size(Ui.FILL, 56, 0));
        addGeneral();
        addSound();
        addInterruptions();
        addLibrary();
        addUpdate();
        addMore();
        showEqualizer();
        showUpdate();
    }

    int place() { return returnPlace >= 0 ? returnPlace : view.getScrollY(); }

    void returnTo(int place) { returnPlace = place; }

    // ---- Building blocks ----

    private static void asHeading(TextView text) {
        if (android.os.Build.VERSION.SDK_INT >= 28) text.setAccessibilityHeading(true);
    }

    private LinearLayout section(int name) {
        TextView title = ui.text(14, Ui.GREEN, true);
        title.setText(ui.say(name));
        title.setPadding(ui.dp(4), ui.dp(16), 0, ui.dp(8));
        asHeading(title);
        column.addView(title);
        LinearLayout box = ui.stack(LinearLayout.VERTICAL);
        box.setBackground(ui.box(Ui.PANEL, 14, Ui.LINE));
        box.setClipToOutline(true);
        column.addView(box, ui.size(Ui.FILL, Ui.WRAP, 0));
        return box;
    }

    /** A name, what is chosen or what it means below it, and perhaps a switch. */
    private final class Row {
        final LinearLayout view = ui.stack(LinearLayout.HORIZONTAL);
        final TextView name = ui.text(16, Ui.TEXT, false), below = ui.text(14, Ui.MUTED, false);
        Switch button;

        Row(LinearLayout box, CharSequence title, String text, Runnable tapped) {
            view.setMinimumHeight(ui.dp(56));
            view.setPadding(ui.dp(16), ui.dp(9), ui.dp(16), ui.dp(9));
            LinearLayout texts = ui.stack(LinearLayout.VERTICAL);
            name.setText(title);
            texts.addView(name);
            texts.addView(below);
            say(text);
            view.addView(texts, ui.size(0, Ui.WRAP, 1));
            if (tapped != null) {
                view.setOnClickListener(touched -> tapped.run());
                view.setBackground(ui.touchable(ui.box(0, 0)));
                Ui.asButton(view);
            }
            box.addView(view, ui.size(Ui.FILL, Ui.WRAP, 0));
        }

        void say(String text) {
            below.setText(text);
            below.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        }

        void show(boolean visible) { view.setVisibility(visible ? View.VISIBLE : View.GONE); }
    }

    /** The whole row is the switch, for a finger as well as for a screen reader. */
    private Row toggle(LinearLayout box, int name, int text, Runnable tapped) {
        Row row = new Row(box, ui.say(name), text == 0 ? "" : ui.say(text), tapped);
        Switch button = row.button = new Switch(host);
        button.setClickable(false);
        button.setFocusable(false);
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int[][] states = {{android.R.attr.state_checked}, {}};
        button.setThumbTintList(new ColorStateList(states, new int[]{Ui.GREEN, Ui.MUTED}));
        button.setTrackTintList(new ColorStateList(states, new int[]{0x80B8F36B, 0x809BA89E}));
        row.view.addView(button, ui.size(Ui.WRAP, Ui.WRAP, 0));
        row.view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(button.isChecked());
            }
        });
        return row;
    }

    private interface Chosen { boolean take(String value); }

    /** One of a few values. {@code names} are texts in the order of {@code values}. */
    private Row choice(LinearLayout box, int name, String[] values, CharSequence[] names, String now, Chosen chosen) {
        int[] place = {Math.max(0, Arrays.asList(values).indexOf(now))};
        Row[] row = {null};
        row[0] = new Row(box, ui.say(name), names[place[0]].toString(), () ->
                ui.dialog(name).setSingleChoiceItems(names, place[0], (dialog, which) -> {
                    dialog.dismiss();
                    if (which == place[0] || !chosen.take(values[which])) return;
                    place[0] = which;
                    row[0].say(names[which].toString());
                }).setNegativeButton(ui.say(R.string.cancel), null).show());
        row[0].below.setTextColor(Ui.GREEN);
        return row[0];
    }

    private CharSequence[] texts(int... names) {
        CharSequence[] texts = new CharSequence[names.length];
        for (int i = 0; i < names.length; i++) texts[i] = ui.say(names[i]);
        return texts;
    }

    private void note(LinearLayout box, int text) {
        TextView note = ui.text(14, Ui.MUTED, false);
        note.setText(ui.say(text));
        note.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(12));
        box.addView(note);
    }

    private boolean save(String key, String value) {
        boolean done = saved.save(key, value);
        if (!done) shell.say(ui.say(R.string.not_saved));
        return done;
    }

    private JSONObject read(String key) {
        try { return new JSONObject(saved.value(key)); }
        catch (JSONException neverChosen) { return new JSONObject(); }
    }

    // ---- General ----

    private void addGeneral() {
        LinearLayout box = section(R.string.general);
        // The names of the languages are the same in every language.
        choice(box, R.string.language, new String[]{"zh", "en"}, texts(R.string.chinese, R.string.english), saved.value(LANGUAGE), value -> {
            if (!save(LANGUAGE, value)) return false;
            shell.changeLanguage(value);
            return false;  // everything is built again
        });
        translation = toggle(box, R.string.show_translation, 0, () -> {
            shell.toggleTranslation();
            showTranslation();
        });
        showTranslation();
    }

    void showTranslation() { translation.button.setChecked(shell.translates()); }

    // ---- Equalizer ----

    private void addSound() {
        LinearLayout box = section(R.string.sound);
        equalizer = toggle(box, R.string.equalizer, 0, () -> {
            JSONObject now = equalizerNow();
            change(!now.optBoolean("enabled"), now.optString("preset"), gains(now), true);
        });
        List<String> names = new ArrayList<>(NativeEqualizer.PRESETS.keySet());
        names.add("custom");
        CharSequence[] texts = texts(R.string.preset_flat, R.string.preset_bass, R.string.preset_vocal, R.string.preset_treble, R.string.preset_soft, R.string.preset_custom);
        preset = new Row(box, ui.say(R.string.preset), "", () -> ui.dialog(R.string.preset)
                .setSingleChoiceItems(texts, names.indexOf(presetNow()), (dialog, which) -> {
                    dialog.dismiss();
                    JSONObject now = equalizerNow();
                    String name = names.get(which);
                    change(now.optBoolean("enabled"), name, name.equals("custom") ? gains(now) : NativeEqualizer.PRESETS.get(name), true);
                }).setNegativeButton(ui.say(R.string.cancel), null).show());
        preset.below.setTextColor(Ui.GREEN);
        bands = ui.stack(LinearLayout.VERTICAL);
        bands.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(8));
        for (int i = 0; i < BANDS.length; i++) addBand(i);
        box.addView(bands);
    }

    private void addBand(int band) {
        LinearLayout row = ui.stack(LinearLayout.HORIZONTAL);
        TextView name = ui.line(14, Ui.MUTED, false);
        name.setText(BANDS[band]);
        row.addView(name, wideEnough(name, 56, "250 Hz"));
        SeekBar slider = sliders[band] = new SeekBar(host);
        slider.setMax(2 * LOUDEST);  // below zero only works from Android 8 on
        slider.setContentDescription(BANDS[band]);
        slider.setThumbTintList(ColorStateList.valueOf(Ui.GREEN));
        slider.setProgressTintList(ColorStateList.valueOf(Ui.GREEN));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.MUTED));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean held;
            @Override public void onStartTrackingTouch(SeekBar bar) { held = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                held = false;
                changeBands(true);
            }
            // Heard at once, but only written to the settings when the finger is gone.
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean byUser) { if (byUser && !showing) changeBands(!held); }
        });
        row.addView(slider, ui.size(0, Ui.TOUCH, 1));
        levels[band] = ui.line(14, Ui.TEXT, false);
        levels[band].setGravity(android.view.Gravity.END);
        row.addView(levels[band], wideEnough(levels[band], 56, "-12 dB"));
        bands.addView(row);
    }

    /** One width for all rows, so that the sliders line up; large text needs more than the usual one. */
    private LinearLayout.LayoutParams wideEnough(TextView text, int usual, String longest) {
        int needed = (int) Math.ceil(text.getPaint().measureText(longest)) + ui.dp(8);
        return new LinearLayout.LayoutParams(Math.max(ui.dp(usual), needed), Ui.WRAP);
    }

    private JSONObject equalizerNow() { return read(EQUALIZER); }

    private static int[] gains(JSONObject settings) {
        int[] gains = new int[BANDS.length];
        JSONArray values = settings.optJSONArray("gains");
        if (values != null && values.length() == gains.length)
            for (int i = 0; i < gains.length; i++) gains[i] = Math.max(-LOUDEST, Math.min(LOUDEST, values.optInt(i)));
        return gains;
    }

    private String presetNow() {
        String name = equalizerNow().optString("preset", "flat");
        return NativeEqualizer.PRESETS.containsKey(name) ? name : "custom";
    }

    private void changeBands(boolean keep) {
        int[] gains = new int[BANDS.length];
        for (int i = 0; i < gains.length; i++) gains[i] = sliders[i].getProgress() - LOUDEST;
        change(true, "custom", gains, keep);
    }

    /** The settings keep the name of the preset; the player's own file has what it needs to play. */
    private void change(boolean on, String name, int[] gains, boolean keep) {
        try {
            String settings = new JSONObject().put("enabled", on).put("preset", name.isEmpty() ? "flat" : name).put("gains", new JSONArray(gains)).toString();
            if (!keep) showLevels(gains);
            else if (!save(EQUALIZER, settings)) {
                settings = saved.value(EQUALIZER).isEmpty() ? "{}" : saved.value(EQUALIZER);  // what is heard is what will be there next time
            }
            shell.setEqualizer(settings);
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        if (keep) showEqualizer();
    }

    private void showLevels(int[] gains) {
        for (int i = 0; i < gains.length; i++) levels[i].setText((gains[i] > 0 ? "+" : "") + gains[i] + " dB");
    }

    private void showEqualizer() {
        JSONObject now = equalizerNow();
        boolean on = now.optBoolean("enabled");
        int[] gains = gains(now);
        showing = true;
        equalizer.button.setChecked(on);
        int[] names = {R.string.preset_flat, R.string.preset_bass, R.string.preset_vocal, R.string.preset_treble, R.string.preset_soft};
        int place = new ArrayList<>(NativeEqualizer.PRESETS.keySet()).indexOf(presetNow());
        preset.say(ui.say(place < 0 ? R.string.preset_custom : names[place]));
        for (int i = 0; i < gains.length; i++) {
            sliders[i].setProgress(gains[i] + LOUDEST);
            sliders[i].setEnabled(on);
        }
        showLevels(gains);
        bands.setAlpha(on ? 1 : .45f);
        showing = false;
    }

    // ---- Interruptions ----

    private void addInterruptions() {
        LinearLayout box = section(R.string.interruptions);
        JSONObject rules = read(INTERRUPTIONS);
        choice(box, R.string.ringing, new String[]{"play", "duck", "pause"}, texts(R.string.keep_playing, R.string.lower_volume, R.string.pause),
                rules.optString("ringing", "play"), value -> {
                    if (!changeRule("ringing", value)) return false;
                    if (!value.equals("play") && !CallWatcher.allowed(host)) host.askForCalls();
                    return true;
                });
        choice(box, R.string.others, new String[]{"pause", "duck", "play"}, texts(R.string.pause, R.string.lower_volume, R.string.keep_playing),
                rules.optString("others", "pause"), value -> changeRule("others", value));
        callAccess = new Row(box, ui.say(R.string.no_call_access), ui.say(R.string.no_call_access_text), host::openAppSettings);
        note(box, R.string.interruptions_note);
        showCallAccess();
    }

    private boolean changeRule(String which, String value) {
        JSONObject rules = read(INTERRUPTIONS);
        try {
            rules = new JSONObject().put("ringing", rules.optString("ringing", "play")).put("others", rules.optString("others", "pause")).put(which, value);
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        if (!save(INTERRUPTIONS, rules.toString())) return false;
        sendRules();
        return true;
    }

    /** Also after the user allowed it: only then can the player start listening to the phone. */
    void sendRules() {
        String rules = saved.value(INTERRUPTIONS);
        if (!rules.isEmpty()) shell.setInterruptionRules(rules);
        showCallAccess();
    }

    private void showCallAccess() {
        callAccess.show(!read(INTERRUPTIONS).optString("ringing", "play").equals("play") && !CallWatcher.allowed(host));
    }

    // ---- Library and permissions ----

    private void addLibrary() {
        LinearLayout box = section(R.string.library_and_access);
        scan = toggle(box, R.string.auto_scan, 0, this::switchScan);
        scanFolders = new Row(box, ui.say(R.string.scan_folders), ui.say(R.string.scan_folders_text), shell::findMusic);
        folders = ui.stack(LinearLayout.VERTICAL);
        box.addView(folders);
        new Row(box, ui.say(R.string.add_folder), "", shell::chooseFolder).name.setTextColor(Ui.GREEN);
        brief = new Row(box, ui.say(R.string.hide_short), "", this::chooseShortest);
        hidden = new Row(box, ui.say(R.string.hidden_title), "", this::chooseHidden);
        notifications = new Row(box, ui.say(R.string.notifications), "", host::openNotificationSettings);
        new Row(box, ui.say(R.string.app_access), ui.say(R.string.app_access_text), host::openAppSettings);
        scanFolders.show(false);
        hidden.show(false);
    }

    /** Goes on with the folders chosen before. Without any, or without the permission, they are asked for first. */
    private void switchScan() {
        LibraryStore library = LibraryStore.get(host);
        if (library.usesPhoneList()) shell.choosePhoneFolders(null);
        else if (library.hasChosenPhoneFolders() && PhoneMusic.allowed(host)) shell.choosePhoneFolders(Collections.emptyMap());
        else shell.findMusic();
    }

    private static final int[] SHORTEST = {0, 30, 60};

    private CharSequence[] shortestNames() {
        return new CharSequence[]{ui.say(R.string.short_shown), ui.say(R.string.shorter_than, SHORTEST[1]), ui.say(R.string.shorter_than, SHORTEST[2])};
    }

    private void chooseShortest() {
        int now = Arrays.binarySearch(SHORTEST, LibraryStore.get(host).shortest());
        ui.dialog(R.string.hide_short).setSingleChoiceItems(shortestNames(), now, (dialog, which) -> {
            dialog.dismiss();
            if (which != now && !host.hideShorter(SHORTEST[which])) shell.say(ui.say(R.string.not_saved));
        }).setNegativeButton(ui.say(R.string.cancel), null).show();
    }

    private static final class Folder {
        final String address, name;
        final boolean readable;
        Folder(String address, boolean readable) {
            this.address = address;
            this.name = LibraryStore.folderName(address);
            this.readable = readable;
        }
    }

    /** What may have changed outside this screen: songs, folders and permissions. */
    void refresh() {
        showCallAccess();
        showTranslation();
        notifications.say(ui.say(host.notificationsAllowed() ? R.string.notifications_on : R.string.notifications_off));
        boolean allowed = PhoneMusic.allowed(host);
        LibraryStore library = LibraryStore.get(host);
        List<Folder> chosen = new ArrayList<>();
        int[] hiddenSongs = {0}, shorts = {0, 0};
        boolean[] scans = {false};
        // The library may be busy with writing a long list.
        shell.work(() -> {
            for (String address : library.savedFolders()) chosen.add(new Folder(address, library.isReadable(address)));
            chosen.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
            hiddenSongs[0] = library.hidden().length();
            shorts[0] = library.shortest();
            shorts[1] = library.tooShort();
            scans[0] = library.usesPhoneList();
        }, () -> {
            scan.say(ui.say(!scans[0] ? R.string.scan_off : allowed ? R.string.scan_on : R.string.scan_refused));
            scan.button.setChecked(scans[0]);
            scanFolders.show(scans[0]);
            brief.say(shorts[0] == 0 ? ui.say(R.string.short_shown) : ui.say(R.string.short_hidden, ui.say(R.string.shorter_than, shorts[0]), shorts[1]));
            hidden.show(hiddenSongs[0] > 0);
            hidden.say(ui.say(R.string.hidden_count, hiddenSongs[0]));
            folders.removeAllViews();
            for (Folder folder : chosen) {
                Row[] row = {null};
                row[0] = new Row(folders, folder.name.isEmpty() ? ui.say(R.string.phone_root) : folder.name,
                        ui.say(folder.readable ? R.string.folder_ready : R.string.folder_lost), () -> showFolderMenu(row[0].view, folder));
                if (!folder.readable) row[0].below.setTextColor(Ui.RED);
            }
            if (returnPlace < 0) return;
            int place = returnPlace;
            returnPlace = -1;
            view.post(() -> view.scrollTo(0, place));
        });
    }

    private void showFolderMenu(View row, Folder folder) {
        PopupMenu menu = new PopupMenu(host, row, android.view.Gravity.END);
        if (folder.readable) Ui.add(menu, ui.say(R.string.scan_again), () -> host.scanFolderAsync(Uri.parse(folder.address)));
        else Ui.add(menu, ui.say(R.string.choose_again), shell::chooseFolder);
        Ui.add(menu, ui.red(R.string.remove_folder), () -> shell.ask(ui.say(R.string.remove_folder_title), ui.say(R.string.remove_folder_text, folder.name),
                R.string.remove, () -> shell.work(() -> LibraryStore.get(host).forgetFolder(folder.address), shell::loadSongs)));
        menu.show();
    }

    private void chooseHidden() {
        JSONArray songs = LibraryStore.get(host).hidden();
        CharSequence[] names = new CharSequence[songs.length()];
        List<String> all = new ArrayList<>(), chosen = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            JSONObject song = songs.optJSONObject(i);
            String artist = LibraryView.credits(song.optString("artist"), "", "");
            names[i] = song.optString("title", song.optString("name")) + (artist.isEmpty() ? "" : " · " + artist);
            all.add(song.optString("uri"));
        }
        AlertDialog dialog = ui.dialog(R.string.hidden_choose)
                .setMultiChoiceItems(names, new boolean[names.length], (question, which, on) -> {
                    if (on) chosen.add(all.get(which)); else chosen.remove(all.get(which));
                    ((AlertDialog) question).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!chosen.isEmpty());
                })
                .setNegativeButton(ui.say(R.string.cancel), null)
                .setNeutralButton(ui.say(R.string.restore_all), (question, button) -> restore(all))
                .setPositiveButton(ui.say(R.string.restore), (question, button) -> restore(chosen)).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
    }

    private void restore(List<String> songs) {
        boolean[] done = {false};
        shell.work(() -> done[0] = LibraryStore.get(host).unhide(songs) != null, () -> {
            if (done[0]) shell.loadSongs();
            else shell.say(ui.say(R.string.not_saved));
        });
    }

    // ---- Updates ----

    private void addUpdate() {
        LinearLayout box = section(R.string.updates);
        version = new Row(box, ui.say(R.string.version, host.appVersion()), ui.say(R.string.update_note), null);
        version.below.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout buttons = ui.stack(LinearLayout.VERTICAL);
        buttons.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(6));
        check = ui.button(R.string.check_updates, false, this::check);
        install = ui.button(R.string.update_install, false, () -> AppUpdater.get(host).start(host));
        cancel = ui.button(R.string.update_stop, false, () -> AppUpdater.get(host).cancel());
        release = ui.button(R.string.release_page, false, () -> host.openReleasePage(found == null ? "" : found.optString("url")));
        for (TextView button : Arrays.asList(check, install, cancel, release)) buttons.addView(button, ui.size(Ui.WRAP, Ui.WRAP, 0));
        box.addView(buttons);
    }

    private void check() {
        checking = true;
        found = null;
        showUpdate();
        version.say(ui.say(R.string.update_looking));
        host.checkForUpdates((result, failure) -> {
            checking = false;
            found = result;
            showUpdate();
            if (failure != null) {
                version.say(AppUpdater.explain(ui, failure));
                return;
            }
            String latest = result.optString("latest");
            long size = result.optLong("size");
            version.say(!newer() ? ui.say(R.string.update_none)
                    : size > 0 ? ui.say(R.string.update_found, latest, (int) Math.ceil(size / 1048576.0)) : ui.say(R.string.update_by_hand, latest));
        });
    }

    private boolean newer() { return found != null && UpdateFile.newer(found.optString("latest"), host.appVersion()); }

    /** The updater works for the whole app, so it may be busy when this screen is opened. */
    void showUpdate() {
        AppUpdater updater = AppUpdater.get(host);
        AppUpdater.Phase phase = updater.phase();
        boolean busy = updater.busy();
        check.setVisibility(busy || checking ? View.GONE : View.VISIBLE);
        install.setVisibility(!busy && newer() && found.optLong("size") > 0 ? View.VISIBLE : View.GONE);
        cancel.setVisibility(phase == AppUpdater.Phase.DOWNLOADING ? View.VISIBLE : View.GONE);
        release.setVisibility(newer() ? View.VISIBLE : View.GONE);
        String text = phase == AppUpdater.Phase.PERMISSION ? ui.say(R.string.update_allow)
                : phase == AppUpdater.Phase.DOWNLOADING ? ui.say(R.string.update_percent, updater.percent())
                : phase == AppUpdater.Phase.CHECKING ? ui.say(R.string.update_checking)
                : phase == AppUpdater.Phase.CONFIRM ? ui.say(R.string.update_confirm) : updater.message(ui);
        if (!text.isEmpty() && !text.contentEquals(version.below.getText())) version.say(text);
    }

    // ---- The rest ----

    private void addMore() {
        LinearLayout box = section(R.string.more);
        new Row(box, ui.say(R.string.page_settings), ui.say(R.string.page_settings_text), shell::openPageSettings);
        Row old = toggle(box, R.string.new_interface, R.string.new_interface_text, () -> host.useNativeInterface(false));
        old.button.setChecked(true);
    }
}

package com.musicdesk.android;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Lets the user tick which folders with music belong in the library. What is not ticked never comes back by itself. */
final class FolderChooser {
    private FolderChooser() { }

    interface Look { void into(String folder, String name); }

    interface Done { void choose(Map<String, Boolean> folders); }

    /** @param found as LibraryStore.phoneFolders() gives them, or null when the list cannot be read now */
    static void show(Ui ui, JSONArray found, boolean allowed, Runnable openSettings, Look look, Done done) {
        if (!allowed || found == null || found.length() == 0) {
            AlertDialog.Builder message = ui.dialog(R.string.phone_music)
                    .setMessage(ui.say(!allowed ? R.string.music_refused : found == null ? R.string.list_unreadable : R.string.no_music_found))
                    .setNegativeButton(ui.say(R.string.close), null);
            if (!allowed) message.setPositiveButton(ui.say(R.string.open_system_settings), (dialog, button) -> openSettings.run());
            message.show();
            return;
        }
        List<JSONObject> folders = new ArrayList<>();
        for (int i = 0; i < found.length(); i++) folders.add(found.optJSONObject(i));
        // Music first; what is probably not music stays together at the end.
        folders.sort((a, b) -> a.optBoolean("shown") != b.optBoolean("shown") ? (a.optBoolean("shown") ? -1 : 1) : b.optInt("songs") - a.optInt("songs"));
        boolean[] shown = new boolean[folders.size()];
        for (int i = 0; i < shown.length; i++) shown[i] = folders.get(i).optBoolean("shown");
        LinearLayout head = ui.stack(LinearLayout.VERTICAL);
        head.setPadding(ui.dp(24), ui.dp(20), ui.dp(24), ui.dp(8));
        TextView title = ui.text(20, Ui.TEXT, true), text = ui.text(14, Ui.MUTED, false), total = ui.text(14, Ui.GREEN, false);
        title.setText(ui.say(R.string.phone_music));
        text.setText(ui.say(R.string.choose_folders_text));
        text.setPadding(0, ui.dp(6), 0, ui.dp(6));
        head.addView(title);
        head.addView(text);
        head.addView(total);
        showTotal(ui, total, folders, shown);
        ListView list = list(ui, folders.size(), place -> {
            JSONObject folder = folders.get(place);
            String name = nameOf(ui, folder.optString("path"));
            int brief = folder.optInt("short");
            CheckBox box = new CheckBox(ui.context);
            box.setChecked(shown[place]);
            box.setClickable(false);
            box.setFocusable(false);
            box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.GREEN, Ui.MUTED}));
            LinearLayout row = ui.stack(LinearLayout.HORIZONTAL);
            row.setPadding(ui.dp(16), ui.dp(4), ui.dp(8), ui.dp(4));
            row.setBackground(ui.touchable(ui.box(0, 0)));
            row.addView(box, ui.size(Ui.WRAP, Ui.TOUCH, 0));
            row.addView(two(ui, name, ui.say(R.string.song_count, folder.optInt("songs")) + (brief == 0 ? "" : " · " + ui.say(R.string.short_left_out, brief))),
                    ui.size(0, Ui.WRAP, 1));
            // Tapping the row keeps ticking it, as in every list with boxes; looking inside has its own button.
            TextView inside = ui.button(R.string.look_inside, false, () -> look.into(folder.optString("path"), name));
            inside.setContentDescription(ui.say(R.string.look_inside_folder, name));
            row.addView(inside);
            row.setOnClickListener(tapped -> {
                box.setChecked(shown[place] = !shown[place]);
                showTotal(ui, total, folders, shown);
            });
            row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(view, info);
                    info.setClassName(CheckBox.class.getName());
                    info.setCheckable(true);
                    info.setChecked(shown[place]);
                }
            });
            return row;
        });
        ui.dialog(0).setCustomTitle(head).setView(list)
                .setNegativeButton(ui.say(R.string.cancel), null)
                .setPositiveButton(ui.say(R.string.done), (dialog, button) -> {
                    Map<String, Boolean> choices = new HashMap<>();
                    for (int i = 0; i < shown.length; i++) choices.put(folders.get(i).optString("path"), shown[i]);
                    done.choose(choices);
                }).show();
    }

    /** What is in a folder, before deciding about it. What is too short stands at the end. */
    static void showSongs(Ui ui, String name, List<LibraryIndex.Song> found, long shortest) {
        List<LibraryIndex.Song> songs = new ArrayList<>(found);
        songs.sort((a, b) -> Boolean.compare(a.isShorter(shortest), b.isShorter(shortest)));
        AlertDialog.Builder dialog = ui.dialog(0).setTitle(name).setPositiveButton(ui.say(R.string.back_to_folders), null);
        if (songs.isEmpty()) dialog.setMessage(ui.say(R.string.list_unreadable));
        else dialog.setView(list(ui, songs.size(), place -> {
            LibraryIndex.Song song = songs.get(place);
            String artist = LibraryView.credits(song.artist, "", ""), length = song.length > 0 ? ShownPlayback.clock(song.length / 1000.0) : "";
            LinearLayout row = two(ui, song.title, artist + (artist.isEmpty() || length.isEmpty() ? "" : " · ") + length
                    + (song.isShorter(shortest) ? " · " + ui.say(R.string.too_short) : ""));
            row.setPadding(ui.dp(24), ui.dp(6), ui.dp(24), ui.dp(6));
            return row;
        }));
        dialog.show();
    }

    private static LinearLayout two(Ui ui, String above, String below) {
        LinearLayout texts = ui.stack(LinearLayout.VERTICAL);
        TextView name = ui.text(16, Ui.TEXT, false), more = ui.text(14, Ui.MUTED, false);
        name.setText(above);
        more.setText(below);
        more.setVisibility(below.isEmpty() ? View.GONE : View.VISIBLE);
        texts.addView(name);
        texts.addView(more);
        return texts;
    }

    private interface Rows { View at(int place); }

    /** Only the rows on the screen are made; a folder may hold thousands of songs. */
    private static ListView list(Ui ui, int count, Rows rows) {
        ListView list = new ListView(ui.context);
        list.setDivider(null);
        list.setItemsCanFocus(true);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return count; }
            @Override public Object getItem(int place) { return place; }
            @Override public long getItemId(int place) { return place; }
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int place) { return false; }
            @Override public View getView(int place, View old, ViewGroup parent) { return rows.at(place); }
        });
        return list;
    }

    private static void showTotal(Ui ui, TextView total, List<JSONObject> folders, boolean[] shown) {
        int count = 0, songs = 0;
        for (int i = 0; i < shown.length; i++) if (shown[i]) {
            count++;
            songs += folders.get(i).optInt("songs");
        }
        total.setText(ui.say(R.string.folders_chosen, count, songs));
    }

    /** From "primary:Music/Album"; any other storage is a memory card. */
    private static String nameOf(Ui ui, String path) {
        int end = path.indexOf(':');
        String inside = path.substring(end + 1);
        if (path.regionMatches(true, 0, "primary:", 0, 8)) return inside.isEmpty() ? ui.say(R.string.phone_root) : inside;
        return ui.say(R.string.memory_card) + (inside.isEmpty() ? "" : "/" + inside);
    }
}

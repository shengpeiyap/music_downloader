package com.musicdesk.android;

import android.app.AlertDialog;
import android.widget.LinearLayout;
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

    interface Done { void choose(Map<String, Boolean> folders); }

    /** @param found as LibraryStore.phoneFolders() gives them, or null when the list cannot be read now */
    static void show(Ui ui, JSONArray found, boolean allowed, Runnable openSettings, Done done) {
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
        CharSequence[] names = new CharSequence[folders.size()];
        boolean[] shown = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = nameOf(ui, folders.get(i).optString("path")) + "\n" + ui.say(R.string.song_count, folders.get(i).optInt("songs"));
            shown[i] = folders.get(i).optBoolean("shown");
        }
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
        ui.dialog(0).setCustomTitle(head)
                .setMultiChoiceItems(names, shown, (dialog, which, on) -> {
                    shown[which] = on;
                    showTotal(ui, total, folders, shown);
                })
                .setNegativeButton(ui.say(R.string.cancel), null)
                .setPositiveButton(ui.say(R.string.done), (dialog, button) -> {
                    Map<String, Boolean> choices = new HashMap<>();
                    for (int i = 0; i < shown.length; i++) choices.put(folders.get(i).optString("path"), shown[i]);
                    done.choose(choices);
                }).show();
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

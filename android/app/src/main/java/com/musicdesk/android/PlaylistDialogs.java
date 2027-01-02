package com.musicdesk.android;

import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/** What is asked about the user's own playlists, and the changes that follow from it. */
final class PlaylistDialogs {
    private final NativeShell shell;
    private final Ui ui;
    private final PlaylistStore store;

    PlaylistDialogs(NativeShell shell, Ui ui, PlaylistStore store) {
        this.shell = shell;
        this.ui = ui;
        this.store = store;
    }

    /** Asks for the playlist; without any, the first one is made right away. */
    void addSomewhere(List<LibraryIndex.Song> songs) {
        if (songs.isEmpty()) return;
        List<Playlists.Playlist> lists = shell.sortedPlaylists();
        if (lists.isEmpty()) {
            create(id -> add(id, songs));
            return;
        }
        List<String> names = new ArrayList<>();
        names.add(ui.say(R.string.new_playlist_first));
        for (Playlists.Playlist each : lists) names.add(each.name());
        ui.dialog(R.string.add_to_playlist).setItems(names.toArray(new String[0]), (dialog, place) -> {
            if (place == 0) create(id -> add(id, songs));
            else add(lists.get(place - 1).id, songs);
        }).setNegativeButton(ui.say(R.string.cancel), null).show();
    }

    void add(String id, Collection<LibraryIndex.Song> songs) {
        int[] added = {0};
        if (!change(playlists -> added[0] = playlists.add(id, songs))) return;
        Playlists.Playlist list = store.now().find(id);
        if (list == null) return;
        shell.say(added[0] == 0 ? ui.say(R.string.already_in_playlist, list.name()) : ui.say(R.string.added_to_playlist, list.name(), added[0]));
    }

    void remove(String id, Collection<LibraryIndex.Song> songs) { change(playlists -> playlists.remove(id, songs)); }

    void move(String id, LibraryIndex.Song song, LibraryIndex.Song after) { change(playlists -> playlists.move(id, song, after)); }

    /** @param then gets the id of the new playlist */
    void create(Consumer<String> then) {
        askName(R.string.new_playlist, "", "", name -> {
            String[] id = {""};
            if (change(playlists -> id[0] = playlists.create(name))) then.accept(id[0]);
        });
    }

    void rename(String id) {
        Playlists.Playlist list = store.now().find(id);
        if (list != null) askName(R.string.rename_playlist, list.name(), id, name -> change(playlists -> playlists.rename(id, name)));
    }

    void delete(String id) {
        Playlists.Playlist list = store.now().find(id);
        if (list != null) shell.ask(ui.say(R.string.delete_playlist_title), ui.say(R.string.delete_playlist_text, list.name()), R.string.delete,
                () -> change(playlists -> playlists.delete(id)));
    }

    private boolean change(Consumer<Playlists> change) {
        boolean saved = store.change(change);
        if (!saved) shell.say(ui.say(R.string.not_saved));
        shell.playlistsChanged();
        return saved;
    }

    private void askName(int title, String before, String id, Consumer<String> named) {
        AlertDialog.Builder question = ui.dialog(title);
        EditText field = new EditText(question.getContext());
        field.setHint(ui.say(R.string.playlist_name));
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Playlists.MAX_NAME)});
        field.setText(before);
        field.setSelection(field.length());
        // Not the field's own error, whose bubble lies over the buttons.
        TextView wrong = ui.text(14, Ui.RED, false);
        wrong.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        wrong.setVisibility(View.GONE);
        wrong.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout room = ui.stack(LinearLayout.VERTICAL);
        room.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        room.addView(field, ui.size(Ui.FILL, Ui.WRAP, 0));
        room.addView(wrong);
        AlertDialog dialog = question.setView(room).setNegativeButton(ui.say(R.string.cancel), null).setPositiveButton(ui.say(R.string.done), null).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        field.requestFocus();
        // Set afterwards, because a button given to the builder closes the question also when the name cannot be used.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String name = Playlists.clean(field.getText().toString());
            if (name.isEmpty() || store.now().taken(name, id)) {
                wrong.setText(ui.say(name.isEmpty() ? R.string.name_needed : R.string.name_taken));
                wrong.setVisibility(View.VISIBLE);
                return;
            }
            dialog.dismiss();
            named.accept(name);
        });
    }
}

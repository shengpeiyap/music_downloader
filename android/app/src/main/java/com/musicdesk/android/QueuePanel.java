package com.musicdesk.android;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * The queue in the order it is really played, sliding up from the bottom. Songs are moved with the handle
 * on the right only, so that scrolling never changes the order. Pulling the panel down closes it.
 */
final class QueuePanel {
    private static final int MOVE_UP = 1, MOVE_DOWN = 2, REMOVE = 3;
    private static final int SLIDE_MS = 200;

    private final NativeShell shell;
    private final Ui ui;
    final FrameLayout view;
    private final Sheet sheet;
    private final View head;
    private final SongList list;
    private final TextView count;
    private final List<PlaybackQueue.Track> tracks = new ArrayList<>();
    private boolean open;

    QueuePanel(NativeShell shell, Ui ui) {
        this.shell = shell;
        this.ui = ui;
        view = new FrameLayout(ui.context);
        view.setBackgroundColor(0x99000000);
        view.setOnClickListener(beside -> close());
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);  // the screen reader has the close button
        view.setVisibility(View.GONE);
        // Otherwise a screen reader would offer the dark part beside the panel as a nameless button.
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        sheet = new Sheet();
        LinearLayout top = ui.stack(LinearLayout.VERTICAL);
        View bar = new View(ui.context);
        bar.setBackground(ui.box(0xFF4A544D, 2));
        LinearLayout.LayoutParams barSize = ui.size(36, 4, 0);
        barSize.gravity = Gravity.CENTER_HORIZONTAL;
        barSize.topMargin = ui.dp(8);
        top.addView(bar, barSize);
        LinearLayout row = ui.stack(LinearLayout.HORIZONTAL);
        row.setPadding(ui.dp(16), 0, ui.dp(4), 0);
        TextView heading = ui.line(18, Ui.TEXT, true);
        heading.setText(ui.say(R.string.queue));
        row.addView(heading);
        count = ui.line(14, Ui.MUTED, false);
        count.setPadding(ui.dp(10), 0, 0, 0);
        row.addView(count, ui.size(0, Ui.WRAP, 1));
        row.addView(ui.button(R.string.clear, false, () -> shell.ask(ui.say(R.string.clear_title), ui.say(R.string.clear_text), R.string.clear, shell::clearQueue)));
        ImageButton close = ui.icon(R.drawable.ic_ui_close, Ui.TEXT, this::close);
        close.setContentDescription(ui.say(R.string.close));
        row.addView(close, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
        top.addView(row, ui.size(Ui.FILL, 56, 0));
        head = top;
        sheet.addView(top);
        list = new SongList();
        sheet.addView(list, ui.size(Ui.FILL, 0, 1));
        view.addView(sheet);
    }

    boolean isOpen() { return open; }

    void open() {
        open = true;
        // Lying on its side, the phone is too low to leave a part free.
        int height = shell.view().getHeight();
        boolean low = height < ui.dp(480);
        sheet.setLayoutParams(new FrameLayout.LayoutParams(Ui.FILL, low ? Ui.FILL : height * 3 / 4, Gravity.BOTTOM));
        view.setVisibility(View.VISIBLE);
        sheet.setTranslationY(height);
        sheet.animate().translationY(0).setDuration(SLIDE_MS).withEndAction(null);
    }

    void close() {
        if (!open) return;
        open = false;
        list.letGo();
        sheet.animate().translationY(sheet.getHeight()).setDuration(SLIDE_MS).withEndAction(() -> { if (!open) view.setVisibility(View.GONE); });
    }

    /** @param songs in playing order */
    void show(List<PlaybackQueue.Track> songs, boolean first) {
        if (list.dragging()) return;  // what is being moved decides; the player's answer comes afterwards
        tracks.clear();
        tracks.addAll(songs);
        changed();
        if (!first) return;
        for (int i = 0; i < tracks.size(); i++) if (tracks.get(i).uri.equals(shell.currentUri())) list.setSelection(Math.max(0, i - 1));
    }

    /** Another song is current now. */
    void refreshRows() { if (open) rows.notifyDataSetChanged(); }

    private void changed() {
        rows.notifyDataSetChanged();
        count.setText(ui.say(R.string.song_count, tracks.size()));
    }

    private void move(int from, int to) {
        tracks.add(to, tracks.remove(from));
        changed();
        tell(to);
    }

    /** The neighbour tells where the song goes: its number may be wrong by the time the player hears of it. */
    private void tell(int place) { shell.moveInQueue(tracks.get(place).uri, place == 0 ? "" : tracks.get(place - 1).uri); }

    private void showMenu(View handle, int place) {
        String uri = tracks.get(place).uri;
        PopupMenu menu = new PopupMenu(ui.context, handle);
        menu.getMenu().add(0, MOVE_UP, 0, ui.say(R.string.move_up)).setEnabled(place > 0);
        menu.getMenu().add(0, MOVE_DOWN, 0, ui.say(R.string.move_down)).setEnabled(place + 1 < tracks.size());
        menu.getMenu().add(0, REMOVE, 0, ui.say(R.string.remove_from_queue));
        menu.setOnMenuItemClickListener(item -> {
            int now = 0;  // the queue may have changed while the menu was open
            while (now < tracks.size() && !tracks.get(now).uri.equals(uri)) now++;
            if (now == tracks.size()) return true;
            if (item.getItemId() == REMOVE) {
                tracks.remove(now);
                changed();
                shell.removeFromQueue(java.util.Collections.singletonList(uri));
            } else {
                int to = item.getItemId() == MOVE_UP ? now - 1 : now + 1;
                if (to >= 0 && to < tracks.size()) move(now, to);
            }
            return true;
        });
        menu.show();
    }

    // ---- Pulling down ----

    private final class Sheet extends LinearLayout {
        private final int slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
        private float startX, startY, from;
        private boolean mayPull, pulling;
        private VelocityTracker speed;

        Sheet() {
            super(ui.context);
            setOrientation(VERTICAL);
            android.graphics.drawable.GradientDrawable box = ui.box(Ui.PANEL, 0);
            float round = ui.dp(18);
            box.setCornerRadii(new float[]{round, round, round, round, 0, 0, 0, 0});
            setBackground(box);
            setClickable(true);  // taps must not reach the dark part, which closes the panel
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) { return follow(event); }

        @Override public boolean onTouchEvent(MotionEvent event) {
            follow(event);
            return true;
        }

        private boolean follow(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = event.getRawX();
                    startY = event.getRawY();
                    pulling = false;
                    mayPull = event.getY() < head.getBottom() || list.atTop();
                    if (speed != null) speed.recycle();
                    speed = VelocityTracker.obtain();
                    break;
                case MotionEvent.ACTION_MOVE:
                    float down = event.getRawY() - startY;
                    if (!pulling && mayPull && down > slop && down > Math.abs(event.getRawX() - startX)) {
                        pulling = true;
                        from = event.getRawY();
                        animate().cancel();
                    }
                    if (pulling) setTranslationY(Math.max(0, event.getRawY() - from));
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (pulling && speed != null) {
                        speed.computeCurrentVelocity(1000);
                        if (getTranslationY() > getHeight() / 4f || speed.getYVelocity() > ui.dp(900)) close();
                        else animate().translationY(0).setDuration(SLIDE_MS).withEndAction(null);
                    }
                    pulling = mayPull = false;
                    break;
                default:
            }
            if (speed != null) {
                // The panel moves with the finger, so its own coordinates would say that the finger stands still.
                MotionEvent onScreen = MotionEvent.obtain(event);
                onScreen.setLocation(event.getRawX(), event.getRawY());
                speed.addMovement(onScreen);
                onScreen.recycle();
            }
            return pulling;
        }
    }

    // ---- Songs ----

    private final class SongList extends ListView {
        private final int slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
        private int dragged = -1, started;
        private float fingerY, startY, grip;
        private boolean moved;
        private Bitmap picture;
        private final Runnable scroll = this::scrollAtTheEdge;

        SongList() {
            super(ui.context);
            setDivider(null);
            setAdapter(rows);
            setOnItemClickListener((parent, item, place, id) -> shell.playFromQueue(tracks.get(place).uri));
        }

        boolean dragging() { return dragged >= 0; }
        boolean atTop() { return getChildCount() == 0 || getFirstVisiblePosition() == 0 && getChildAt(0).getTop() >= 0; }

        /** The handles take every touch on them; whether it becomes a tap or a move shows later. */
        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && onHandle(event)) return true;
            return dragging() || super.onInterceptTouchEvent(event);
        }

        private boolean onHandle(MotionEvent event) {
            return event.getX() > getWidth() - ui.dp(56) && pointToPosition(getWidth() / 2, (int) event.getY()) != INVALID_POSITION;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && onHandle(event)) {
                take(event.getY());
                return true;
            }
            if (!dragging()) return super.onTouchEvent(event);
            if (action == MotionEvent.ACTION_MOVE) {
                fingerY = event.getY();
                if (!moved && Math.abs(fingerY - startY) < slop) return true;
                if (!moved) {
                    moved = true;
                    postOnAnimation(scroll);
                    rows.notifyDataSetChanged();
                }
                settle();
            } else if (action == MotionEvent.ACTION_UP) {
                int place = dragged, from = started;
                boolean wasMoved = moved;
                letGo();
                if (!wasMoved) showMenu(getChildAt(place - getFirstVisiblePosition()).findViewById(android.R.id.button1), place);
                else if (place != from) tell(place);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                int place = dragged, from = started;
                letGo();
                if (place != from) tracks.add(from, tracks.remove(place));
            }
            return true;
        }

        private void take(float y) {
            int place = pointToPosition(getWidth() / 2, (int) y);
            View row = getChildAt(place - getFirstVisiblePosition());
            if (row == null) return;
            getParent().requestDisallowInterceptTouchEvent(true);
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            picture = Bitmap.createBitmap(row.getWidth(), row.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(picture);
            canvas.drawColor(0xFF2B352E);
            row.draw(canvas);
            dragged = started = place;
            startY = fingerY = y;
            grip = y - row.getTop();
            moved = false;
        }

        void letGo() {
            dragged = -1;
            picture = null;
            removeCallbacks(scroll);
            rows.notifyDataSetChanged();
        }

        private float pictureTop() { return Math.max(0, Math.min(fingerY - grip, getHeight() - picture.getHeight())); }

        /** The gap goes where the middle of the moving song is. */
        private void settle() {
            int place = pointToPosition(getWidth() / 2, (int) (pictureTop() + picture.getHeight() / 2f));
            if (place != INVALID_POSITION && place != dragged) {
                tracks.add(place, tracks.remove(dragged));
                dragged = place;
                rows.notifyDataSetChanged();
            }
            invalidate();
        }

        private void scrollAtTheEdge() {
            if (!dragging()) return;
            float edge = ui.dp(64), above = edge - fingerY, below = fingerY - (getHeight() - edge);
            float by = above > 0 ? -above : Math.max(0, below);
            if (by != 0) {
                scrollListBy(Math.round(by / 5));
                settle();
            }
            postOnAnimation(scroll);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (picture != null && moved) canvas.drawBitmap(picture, 0, pictureTop(), null);
        }
    }

    private final BaseAdapter rows = new BaseAdapter() {
        @Override public int getCount() { return tracks.size(); }
        @Override public Object getItem(int place) { return tracks.get(place); }
        @Override public long getItemId(int place) { return place; }

        @Override public View getView(int place, View old, ViewGroup parent) {
            LinearLayout row = old == null ? create() : (LinearLayout) old;
            PlaybackQueue.Track track = tracks.get(place);
            LinearLayout names = (LinearLayout) row.getChildAt(0);
            boolean current = track.uri.equals(shell.currentUri());
            ((TextView) names.getChildAt(0)).setText(track.title);
            ((TextView) names.getChildAt(0)).setTextColor(current ? Ui.GREEN : Ui.TEXT);
            ((TextView) names.getChildAt(1)).setText(LibraryView.credits(track.artist, "", ui.say(R.string.unknown_artist)));
            row.setBackgroundColor(current ? Ui.CURRENT : 0);
            row.getChildAt(1).setOnClickListener(handle -> showMenu(handle, place));  // from a screen reader
            row.setAlpha(list.moved && place == list.dragged ? 0 : 1);
            return row;
        }

        private LinearLayout create() {
            LinearLayout row = ui.stack(LinearLayout.HORIZONTAL);
            row.setMinimumHeight(ui.dp(60));
            row.setPadding(ui.dp(16), ui.dp(6), ui.dp(4), ui.dp(6));
            LinearLayout names = ui.stack(LinearLayout.VERTICAL);
            names.addView(ui.line(16, Ui.TEXT, true));
            names.addView(ui.line(14, Ui.MUTED, false));
            row.addView(names, ui.size(0, Ui.WRAP, 1));
            ImageButton handle = ui.icon(R.drawable.ic_ui_drag, Ui.MUTED, () -> { });
            handle.setId(android.R.id.button1);
            handle.setContentDescription(ui.say(R.string.move_song));
            handle.setFocusable(false);  // otherwise the list would not get taps on the row
            row.addView(handle, ui.size(Ui.TOUCH, Ui.TOUCH, 0));
            return row;
        }
    };
}

package com.musicdesk.android;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.BaseAdapter;
import android.widget.ListView;

/**
 * A list whose rows can be moved with a handle on the right, and only there, so that scrolling never changes the
 * order. A tap on the handle is for a menu that does the same for screen readers.
 */
final class DragList extends ListView {
    interface Rows {
        /** Whether there are handles now. */
        boolean movable();
        /** While the finger is still down. */
        void move(int from, int to);
        void dropped(int place);
        void handleTapped(View row, int place);
    }

    private final Ui ui;
    private final Rows rows;
    private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    private int dragged = -1, started;
    private float fingerY, startY, grip;
    private boolean moved;
    private Bitmap picture;
    private final Runnable scroll = this::scrollAtTheEdge;

    DragList(Ui ui, Rows rows) {
        super(ui.context);
        this.ui = ui;
        this.rows = rows;
        setDivider(null);
    }

    boolean dragging() { return dragged >= 0; }
    /** The row under the finger is drawn there, and leaves a gap in its place. */
    boolean hides(int place) { return moved && place == dragged; }

    private void redraw() { ((BaseAdapter) getAdapter()).notifyDataSetChanged(); }

    boolean atTop() { return getChildCount() == 0 || getFirstVisiblePosition() == 0 && getChildAt(0).getTop() >= 0; }

    /** The handles take every touch on them; whether it becomes a tap or a move shows later. */
    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && onHandle(event)) return true;
        return dragging() || super.onInterceptTouchEvent(event);
    }

    private boolean onHandle(MotionEvent event) {
        return rows.movable() && event.getX() > getWidth() - ui.dp(56) && pointToPosition(getWidth() / 2, (int) event.getY()) != INVALID_POSITION;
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
                redraw();
            }
            settle();
        } else if (action == MotionEvent.ACTION_UP) {
            int place = dragged, from = started;
            boolean wasMoved = moved;
            letGo();
            if (!wasMoved) rows.handleTapped(getChildAt(place - getFirstVisiblePosition()), place);
            else if (place != from) rows.dropped(place);
        } else if (action == MotionEvent.ACTION_CANCEL) {
            int place = dragged, from = started;
            if (place != from) rows.move(place, from);
            letGo();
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

    /** Also when the rows change under the finger. */
    void letGo() {
        if (!dragging()) return;
        dragged = -1;
        moved = false;
        picture = null;
        removeCallbacks(scroll);
        redraw();
    }

    private float pictureTop() { return Math.max(0, Math.min(fingerY - grip, getHeight() - picture.getHeight())); }

    /** The gap goes where the middle of the moving song is. */
    private void settle() {
        int place = pointToPosition(getWidth() / 2, (int) (pictureTop() + picture.getHeight() / 2f));
        if (place != INVALID_POSITION && place != dragged) {
            rows.move(dragged, place);
            dragged = place;
            redraw();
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

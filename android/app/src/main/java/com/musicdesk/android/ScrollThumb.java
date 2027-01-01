package com.musicdesk.android;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AbsListView;
import android.widget.ListView;

/**
 * The bar at the right of a long list, to drag through it quickly. Android's own one keeps taking every touch along
 * that edge, even while it cannot be seen, and that is where the buttons of the rows are. This one is only there while
 * the list moves and shortly after, and takes no touch beside itself. All rows of the list must be equally high.
 */
final class ScrollThumb extends View {
    static final int WIDTH = 24;
    private static final int HEIGHT = 56, STAYS_MS = 1200;
    private final ListView list;
    private final int thumb, line, edge;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable leave = () -> setVisibility(INVISIBLE);
    private float top, grabbed;
    private boolean dragging;

    ScrollThumb(Ui ui, ListView list) {
        super(ui.context);
        this.list = list;
        thumb = ui.dp(HEIGHT);
        line = ui.dp(5);
        edge = ui.dp(3);
        setVisibility(INVISIBLE);
        // Screen readers scroll the list itself.
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** To be called for every movement of the list. */
    void follow(int state) {
        View row = list.getChildAt(0);
        if (row == null || !worthwhile(list.getCount(), row.getHeight(), list.getHeight())) {
            if (!dragging) setVisibility(INVISIBLE);
            return;
        }
        if (dragging || state == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) return;
        int scrolled = list.getFirstVisiblePosition() * row.getHeight() - row.getTop();
        top = place(scrolled, list.getCount() * row.getHeight() - list.getHeight(), getHeight() - thumb);
        show();
    }

    private void show() {
        setVisibility(VISIBLE);
        invalidate();
        removeCallbacks(leave);
        if (!dragging) postDelayed(leave, STAYS_MS);
    }

    /** For a few rows a swipe is enough. */
    static boolean worthwhile(int rows, int rowHeight, int listHeight) {
        return listHeight > 0 && (long) rows * rowHeight > 2L * listHeight;
    }

    /** The same share of another length, and never outside of it. */
    static float place(float at, float length, float otherLength) {
        if (length <= 0 || otherLength <= 0) return 0;
        return Math.max(0, Math.min(1, at / length)) * otherLength;
    }

    @Override protected void onDraw(Canvas canvas) {
        paint.setColor(dragging ? Ui.GREEN : Ui.MUTED);
        canvas.drawRoundRect(getWidth() - edge - line, top, getWidth() - edge, top + thumb, line / 2f, line / 2f, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (event.getY() < top || event.getY() > top + thumb) return false;
                dragging = true;
                grabbed = event.getY() - top;
                // Ends the movement the list may still be in.
                list.smoothScrollBy(0, 0);
                break;
            case MotionEvent.ACTION_MOVE:
                View row = list.getChildAt(0);
                if (row == null || row.getHeight() == 0) return true;
                int room = getHeight() - thumb;
                top = Math.max(0, Math.min(room, event.getY() - grabbed));
                int scrolled = Math.round(place(top, room, list.getCount() * row.getHeight() - list.getHeight()));
                list.setSelectionFromTop(scrolled / row.getHeight(), -(scrolled % row.getHeight()));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
            default: return true;
        }
        show();
        return true;
    }
}

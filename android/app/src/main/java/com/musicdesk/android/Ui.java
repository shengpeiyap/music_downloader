package com.musicdesk.android;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import java.util.Locale;

/** Colours, sizes, texts and small building blocks of the native interface. The colours are those of web/styles.css. */
final class Ui {
    static final int BACKGROUND = 0xFF0C0F0D, PANEL = 0xFF151A17, RAISED = 0xFF202321, LINE = 0xFF29332C, BAR = 0xFF101512;
    static final int TEXT = 0xFFF3F6F1, MUTED = 0xFF9BA89E, GREEN = 0xFFB8F36B, ON_GREEN = 0xFF17200F, CHIP = 0xFF232C25, CURRENT = 0xFF182413, RED = 0xFFFF8A80;
    /** Nothing that can be tapped is smaller than this. */
    static final int TOUCH = 48;
    static final int FILL = LinearLayout.LayoutParams.MATCH_PARENT, WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    final Context context;
    final String language;
    private final Resources texts;

    /** The language is chosen in the app, so that of the phone must not decide. */
    Ui(Context context, String language) {
        this.context = context;
        this.language = language;
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale("en".equals(language) ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE);
        texts = context.createConfigurationContext(configuration).getResources();
    }

    /** Without values the text is taken as it is: a button may get its number only after it was made. */
    String say(int text, Object... values) { return values.length == 0 ? texts.getString(text) : texts.getString(text, values); }

    int dp(float size) { return Math.round(size * context.getResources().getDisplayMetrics().density); }

    LinearLayout stack(int orientation) {
        LinearLayout stack = new LinearLayout(context);
        stack.setOrientation(orientation);
        if (orientation == LinearLayout.HORIZONTAL) stack.setGravity(Gravity.CENTER_VERTICAL);
        return stack;
    }

    /** Sizes are in dp, FILL or WRAP. */
    LinearLayout.LayoutParams size(int width, int height, float weight) {
        return new LinearLayout.LayoutParams(width > 0 ? dp(width) : width, height > 0 ? dp(height) : height, weight);
    }

    TextView text(float size, int color, boolean bold) {
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT_BOLD);
        return text;
    }

    TextView line(float size, int color, boolean bold) {
        TextView text = text(size, color, bold);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        return text;
    }

    TextView button(int text, boolean filled, Runnable tapped) {
        TextView button = text(15, filled ? ON_GREEN : GREEN, true);
        button.setText(say(text));
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(TOUCH));
        button.setPadding(dp(filled ? 24 : 12), dp(6), dp(filled ? 24 : 12), dp(6));
        button.setBackground(touchable(box(filled ? GREEN : 0, 12)));
        button.setOnClickListener(view -> tapped.run());
        asButton(button);
        return button;
    }

    ImageButton icon(int picture, int color, Runnable tapped) {
        ImageButton icon = new ImageButton(context);
        icon.setImageResource(picture);
        icon.setImageTintList(ColorStateList.valueOf(color));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(dp(12), dp(12), dp(12), dp(12));
        icon.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, null));
        icon.setOnClickListener(view -> tapped.run());
        return icon;
    }

    void label(ImageView icon, int picture, int color, int text) {
        icon.setImageResource(picture);
        icon.setImageTintList(ColorStateList.valueOf(color));
        icon.setContentDescription(say(text));
    }

    GradientDrawable box(int color, float radius) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(color);
        box.setCornerRadius(dp(radius));
        return box;
    }

    GradientDrawable box(int color, float radius, int border) {
        GradientDrawable box = box(color, radius);
        box.setStroke(dp(1), border);
        return box;
    }

    RippleDrawable touchable(GradientDrawable box) {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), box, box(0xFFFFFFFF, 12));
    }

    /** A cover; the note behind it shows while there is no picture. */
    ImageView cover(float radius) {
        ImageView cover = new ImageView(context) {
            @Override protected void onMeasure(int width, int height) {
                int edge = Math.min(MeasureSpec.getSize(width), MeasureSpec.getSize(height));
                setMeasuredDimension(edge, edge);
            }
        };
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{box(LINE, 0), note()}) {
            @Override protected void onBoundsChange(android.graphics.Rect bounds) {
                int inset = bounds.width() * 3 / 10;
                setLayerInset(1, inset, inset, inset, inset);
                super.onBoundsChange(bounds);
            }
        });
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(radius)); }
        });
        cover.setClipToOutline(true);
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return cover;
    }

    private android.graphics.drawable.Drawable note() {
        android.graphics.drawable.Drawable note = context.getDrawable(R.drawable.ic_ui_note).mutate();
        note.setTint(0xFF7F8F84);
        return note;
    }

    static void add(PopupMenu menu, CharSequence name, Runnable action) {
        menu.getMenu().add(name).setOnMenuItemClickListener(item -> {
            action.run();
            return true;
        });
    }

    /** @param title a text, or 0 for none */
    AlertDialog.Builder dialog(int title) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(context, AlertDialog.THEME_DEVICE_DEFAULT_DARK);
        return title == 0 ? dialog : dialog.setTitle(say(title));
    }

    /** For what cannot be undone. */
    CharSequence red(int text) {
        SpannableString red = new SpannableString(say(text));
        red.setSpan(new ForegroundColorSpan(RED), 0, red.length(), 0);
        return red;
    }

    /** Lets a screen reader announce a tappable text or row as a button. */
    static void asButton(View view) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
    }
}

package se.farmfield.foodlog;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import se.farmfield.healthui.SharedUi;

/** Thin facade over the shared Health Weight visual language, theme-aware. */
final class Ui {
    static int BG, SURFACE, CARD_TOP, CARD_BOTTOM, BORDER, INK, MUTED, ORANGE, ORANGE_SOFT,
            ORANGE_INK, TEAL, TEAL_SOFT, PURPLE, PURPLE_SOFT, BLUE, BLUE_SOFT, AMBER, AMBER_SOFT,
            RED, RED_SOFT, OUTLINE, TRACK, SURFACE_VARIANT, POSITIVE, NEGATIVE;

    private Ui() {
    }

    static {
        refreshPalette();
    }

    static void refreshPalette() {
        BG = SharedUi.BG;
        SURFACE = SharedUi.SURFACE;
        CARD_TOP = SharedUi.CARD_TOP;
        CARD_BOTTOM = SharedUi.CARD_BOTTOM;
        BORDER = SharedUi.BORDER;
        INK = SharedUi.INK;
        MUTED = SharedUi.MUTED;
        ORANGE = SharedUi.ORANGE;
        ORANGE_SOFT = SharedUi.ORANGE_SOFT;
        ORANGE_INK = SharedUi.ORANGE_INK;
        TEAL = SharedUi.TEAL;
        TEAL_SOFT = SharedUi.TEAL_SOFT;
        PURPLE = SharedUi.PURPLE;
        PURPLE_SOFT = SharedUi.PURPLE_SOFT;
        BLUE = SharedUi.BLUE;
        BLUE_SOFT = SharedUi.BLUE_SOFT;
        AMBER = SharedUi.AMBER;
        AMBER_SOFT = SharedUi.AMBER_SOFT;
        RED = SharedUi.RED;
        RED_SOFT = SharedUi.RED_SOFT;
        OUTLINE = SharedUi.OUTLINE;
        TRACK = SharedUi.TRACK;
        SURFACE_VARIANT = SharedUi.SURFACE_VARIANT;
        POSITIVE = SharedUi.POSITIVE;
        NEGATIVE = SharedUi.NEGATIVE;
    }

    static boolean dark() {
        return SharedUi.DARK;
    }

    static int dp(Activity activity, float value) {
        return SharedUi.dp(activity, value);
    }

    static GradientDrawable rounded(Activity activity, int color, float radius) {
        return SharedUi.rounded(activity, color, radius);
    }

    static LinearLayout column(Activity activity) {
        return SharedUi.column(activity);
    }

    static LinearLayout row(Activity activity) {
        return SharedUi.row(activity);
    }

    static LinearLayout screen(Activity activity) {
        return SharedUi.screen(activity);
    }

    static LinearLayout screen(Activity activity, String[] labels, int[] icons,
                               int selected, java.util.function.IntConsumer onSelect) {
        return SharedUi.screen(activity, labels, icons, selected, onSelect);
    }

    static void header(Activity activity, LinearLayout page, String title, String subtitle,
                       Runnable onBack, View action) {
        SharedUi.header(activity, page, title, subtitle, onBack, action);
    }

    static LinearLayout card(Activity activity, LinearLayout parent) {
        return SharedUi.card(activity, parent);
    }

    static LinearLayout section(Activity activity, LinearLayout parent, String title, String subtitle) {
        return SharedUi.section(activity, parent, title, subtitle);
    }

    static TextView text(Activity activity, LinearLayout parent, String value, float size,
                         int color, boolean bold) {
        return SharedUi.text(activity, parent, value, size, color, bold);
    }

    static TextView display(Activity activity, LinearLayout parent, String value, float size) {
        return SharedUi.display(activity, parent, value, size);
    }

    static TextView label(Activity activity, LinearLayout parent, String value) {
        return SharedUi.label(activity, parent, value);
    }

    static void gap(Activity activity, LinearLayout parent, float height) {
        SharedUi.gap(activity, parent, height);
    }

    static void divider(Activity activity, LinearLayout parent) {
        SharedUi.divider(activity, parent);
    }

    static void rule(Activity activity, LinearLayout parent, float vertical) {
        View view = new View(activity);
        view.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(activity, 1));
        lp.topMargin = dp(activity, vertical);
        lp.bottomMargin = dp(activity, vertical);
        parent.addView(view, lp);
    }

    /** A decorative status dot; the adjacent text always carries the state. */
    static void dot(Activity activity, LinearLayout parent, int color) {
        View dot = new View(activity);
        dot.setBackground(SharedUi.rounded(activity, color, 50));
        dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(dot, new LinearLayout.LayoutParams(dp(activity, 7), dp(activity, 7)));
    }

    static TextView pill(Activity activity, LinearLayout parent, String value) {
        TextView pill = new TextView(activity);
        pill.setText(value.toUpperCase(Locale.ROOT));
        pill.setTextSize(10);
        pill.setTextColor(ORANGE_INK);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setLetterSpacing(0.04f);
        pill.setIncludeFontPadding(false);
        pill.setBackground(SharedUi.rounded(activity, ORANGE_SOFT, 50));
        pill.setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        parent.addView(pill);
        return pill;
    }

    static TextView softPill(Activity activity, LinearLayout parent, String value, int color, int background) {
        TextView pill = new TextView(activity);
        pill.setText(value.toUpperCase(Locale.ROOT));
        pill.setTextSize(10);
        pill.setTextColor(color);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setLetterSpacing(0.04f);
        pill.setIncludeFontPadding(false);
        pill.setBackground(SharedUi.rounded(activity, background, 50));
        pill.setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        parent.addView(pill);
        return pill;
    }

    static Button outlined(Activity activity, LinearLayout parent, String title, Runnable action) {
        ColorStateList content = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_enabled}, new int[0]},
                new int[]{ORANGE, SharedUi.DARK ? 0x61f4f5f7 : 0x6133383b});
        Button button = new Button(activity);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(content);
        button.setBackgroundTintList(null);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.TRANSPARENT);
        shape.setStroke(dp(activity, 1), OUTLINE);
        shape.setCornerRadius(dp(activity, 14));
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(SharedUi.DARK ? 0x22ffffff : 0x14000000), shape, null));
        button.setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), dp(activity, 8));
        button.setMinHeight(dp(activity, 40));
        button.setMinimumHeight(dp(activity, 40));
        button.setMinWidth(dp(activity, 58));
        button.setMinimumWidth(dp(activity, 58));
        button.setStateListAnimator(null);
        button.setGravity(Gravity.CENTER);
        parent.addView(button, new LinearLayout.LayoutParams(-2, -2));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    /** Outlined button with a leading icon and the same 14 dp radius. */
    static Button outlinedIcon(Activity activity, LinearLayout parent, int icon, String title, Runnable action) {
        Button button = outlined(activity, parent, title, action);
        ColorStateList tint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_enabled}, new int[0]},
                new int[]{ORANGE, SharedUi.DARK ? 0x61e85b25 : 0x61c94a18});
        button.setCompoundDrawablesWithIntrinsicBounds(icon, 0, 0, 0);
        button.setCompoundDrawableTintList(tint);
        button.setCompoundDrawablePadding(dp(activity, 8));
        button.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 18), dp(activity, 8));
        button.setGravity(Gravity.CENTER);
        return button;
    }

    static Button iconTextButton(Activity activity, LinearLayout parent, int icon, String title,
                                 Runnable action) {
        ColorStateList tint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_enabled}, new int[0]},
                new int[]{ORANGE, SharedUi.DARK ? 0x61e85b25 : 0x61c94a18});
        Button button = new Button(activity);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(tint);
        button.setBackgroundTintList(null);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(SharedUi.DARK ? 0x22ffffff : 0x14000000), null, null));
        button.setCompoundDrawablesWithIntrinsicBounds(icon, 0, 0, 0);
        button.setCompoundDrawableTintList(tint);
        button.setCompoundDrawablePadding(dp(activity, 6));
        button.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        button.setMinHeight(dp(activity, 40));
        button.setMinimumHeight(dp(activity, 40));
        button.setStateListAnimator(null);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        parent.addView(button, new LinearLayout.LayoutParams(-1, -2));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    static Button textButtonInline(Activity activity, LinearLayout parent, String title, Runnable action) {
        Button button = SharedUi.textButton(activity, parent, title, action);
        button.setTextSize(14);
        button.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return button;
    }

    static LinearLayout note(Activity activity, LinearLayout parent, String text, boolean warning) {
        LinearLayout note = new LinearLayout(activity);
        note.setOrientation(LinearLayout.HORIZONTAL);
        note.setGravity(Gravity.TOP);
        note.setBackground(SharedUi.rounded(activity, warning ? AMBER_SOFT : SURFACE_VARIANT, 14));
        note.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        ImageView icon = new ImageView(activity);
        icon.setImageResource(warning ? R.drawable.ui_warning : R.drawable.ui_info);
        icon.setColorFilter(warning ? AMBER : MUTED);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        note.addView(icon, new LinearLayout.LayoutParams(dp(activity, 17), dp(activity, 17)));
        TextView body = text(activity, note, text, 12, warning ? AMBER : MUTED, false);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1);
        bodyParams.leftMargin = dp(activity, 8);
        body.setLayoutParams(bodyParams);
        parent.addView(note, new LinearLayout.LayoutParams(-1, -2));
        return note;
    }

    static Button primary(Activity activity, LinearLayout parent, String title, Runnable action) {
        return SharedUi.primaryButton(activity, parent, title, action);
    }

    static Button secondary(Activity activity, LinearLayout parent, String title, Runnable action) {
        return SharedUi.secondaryButton(activity, parent, title, action);
    }

    static Button soft(Activity activity, LinearLayout parent, String title, Runnable action) {
        return SharedUi.softButton(activity, parent, title, action);
    }

    static Button textButton(Activity activity, LinearLayout parent, String title, Runnable action) {
        return SharedUi.textButton(activity, parent, title, action);
    }

    /** A 48 dp icon-only header action. */
    static ImageButton headerAction(Activity activity, int icon, String description, Runnable action) {
        ImageButton button = new ImageButton(activity);
        button.setImageResource(icon);
        button.setColorFilter(MUTED);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(SharedUi.DARK ? 0x22ffffff : 0x14000000), null, null));
        button.setContentDescription(description);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    static Button action(Activity activity, LinearLayout parent, int icon, int chevron,
                         String title, Runnable action) {
        return SharedUi.action(activity, parent, icon, chevron, title, action);
    }

    static TextView permission(Activity activity, LinearLayout parent, int icon, String title,
                               String description) {
        return SharedUi.permission(activity, parent, icon, title, description);
    }

    static void badge(Activity activity, TextView badge, String value, int foreground, int background) {
        SharedUi.setBadge(activity, badge, value, foreground, background);
    }

    static EditText input(Activity activity, LinearLayout parent, String label, String value,
                          boolean multiline) {
        if (label != null && !label.isEmpty()) {
            TextView labelView = text(activity, parent, label, 12, MUTED, false);
            labelView.setPadding(0, dp(activity, 12), 0, dp(activity, 6));
        }
        EditText input = multiline ? new ScrollableEditText(activity) : new EditText(activity);
        input.setTextSize(15);
        input.setTextColor(INK);
        input.setHintTextColor(MUTED);
        input.setBackground(SharedUi.stroked(activity, SURFACE, OUTLINE, 14, 1));
        input.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        input.setIncludeFontPadding(false);
        input.setText(value);
        if (multiline) {
            input.setGravity(Gravity.TOP | Gravity.START);
            input.setMinLines(3);
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            // Cap the height and let ScrollableEditText handle vertical drag scrolling.
            input.setMaxLines(8);
            input.setVerticalScrollBarEnabled(true);
        } else {
            input.setSingleLine(true);
        }
        input.setTextCursorDrawable(tintedCursor(activity));
        input.setOnFocusChangeListener((view, focused) -> {
            GradientDrawable shape = SharedUi.stroked(activity, SURFACE, focused ? ORANGE : OUTLINE, 14, 1);
            input.setBackground(shape);
        });
        parent.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    private static android.graphics.drawable.Drawable tintedCursor(Activity activity) {
        GradientDrawable cursor = new GradientDrawable();
        cursor.setColor(ORANGE);
        cursor.setSize(dp(activity, 2), dp(activity, 18));
        return cursor;
    }

    static SharedUi.ChipRow chips(Activity activity, LinearLayout parent, String[] labels,
                                  int selected, java.util.function.IntConsumer onSelect) {
        return SharedUi.chips(activity, parent, labels, selected, onSelect);
    }

    static SharedUi.ChipRow chips(Activity activity, LinearLayout parent, String[] labels,
                                  int selected, java.util.function.IntConsumer onSelect,
                                  int horizontalPadding) {
        return SharedUi.chips(activity, parent, labels, selected, onSelect, horizontalPadding, 8);
    }

    static void footer(Activity activity, LinearLayout parent) {
        SharedUi.footer(activity, parent, "FOOD LOG  \u00b7  " + BuildConfig.VERSION_NAME);
    }

    static AlertDialog.Builder dialog(Activity activity) {
        return new AlertDialog.Builder(activity, SharedUi.DARK ? R.style.FoodLogDialog : R.style.FoodLogDialogLight);
    }

    static void styleDialog(AlertDialog dialog) {
        SharedUi.styleDialog(dialog);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(
                    SharedUi.DARK ? R.drawable.dialog_background_dark : R.drawable.dialog_background_light);
        }
        TextView title = dialog.findViewById(android.R.id.title);
        if (title != null) {
            title.setTextColor(INK);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
    }

    static void styleEllipsis(TextView view) {
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
    }
}

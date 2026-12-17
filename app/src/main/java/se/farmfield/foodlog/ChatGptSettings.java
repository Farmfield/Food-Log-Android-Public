package se.farmfield.foodlog;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

import se.farmfield.foodlog.chatgpt.ChatGptConnection;

/**
 * The single-card ChatGPT pattern from the Android Design Scheme:
 * account, actions, model and thinking in one card, with long notes folded into Details.
 */
final class ChatGptSettings {
    final ChatGptConnection connection;
    private final Activity activity;
    private LinearLayout body;
    private boolean busy, detailsOpen;
    private int opSeq;
    private String status = "Ready", error;
    private static final String[] THINKING_LABELS = {"High", "Medium", "Low", "Model default"};
    private static final String[] THINKING_VALUES = {"high", "medium", "low", "default"};
    private static final String CREDENTIALS_NOTE =
            "Credentials are encrypted with Android Keystore and stay on this device. "
                    + "A request sends only your meal description and attached photos; the estimate "
                    + "is reviewed before anything reaches Health Connect. Sign-in uses OpenAI's "
                    + "experimental personal-project OAuth flow, which OpenAI may change; reconnecting "
                    + "is available here at any time.";
    private static final String MODEL_NOTE =
            "Automatic prefers GPT 6.1 Luna, then a smaller model. The list is read from your "
                    + "ChatGPT account, so models your account cannot use are never offered.";

    ChatGptSettings(Activity activity) {
        this(activity, new ChatGptConnection(activity));
    }

    ChatGptSettings(Activity activity, ChatGptConnection connection) {
        this.activity = activity;
        this.connection = connection;
    }

    LinearLayout addTo(LinearLayout page) {
        LinearLayout card = Ui.section(activity, page, "ChatGPT",
                "Connection, model and thinking");
        body = Ui.column(activity);
        card.addView(body);
        render();
        return card;
    }

    private void render() {
        if (body == null || activity.isDestroyed()) return;
        body.removeAllViews();
        renderConnection();
        renderModel();
        renderThinking();
        renderDetails();
    }

    private void renderConnection() {
        boolean signedIn = connection.hasSession();
        LinearLayout statusRow = Ui.row(activity);
        body.addView(statusRow);
        Ui.dot(activity, statusRow, signedIn ? Ui.TEAL : Ui.AMBER);
        LinearLayout words = Ui.column(activity);
        LinearLayout.LayoutParams wordsParams = new LinearLayout.LayoutParams(0, -2, 1);
        wordsParams.leftMargin = Ui.dp(activity, 9);
        statusRow.addView(words, wordsParams);
        Ui.text(activity, words, signedIn ? "Connected on this device" : "Not connected",
                15, Ui.INK, true);
        TextView detail = Ui.text(activity, words, signedIn ? selectedLine()
                        : "Connect to estimate the meal you are about to log.",
                12, Ui.MUTED, false);
        detail.setMaxLines(2);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        Ui.gap(activity, body, 12);

        if (busy) {
            LinearLayout progress = Ui.row(activity);
            body.addView(progress);
            ProgressBar spinner = new ProgressBar(activity);
            progress.addView(spinner, new LinearLayout.LayoutParams(
                    Ui.dp(activity, 16), Ui.dp(activity, 16)));
            TextView label = Ui.text(activity, progress, status, 12, Ui.MUTED, false);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
            labelParams.leftMargin = Ui.dp(activity, 9);
            label.setLayoutParams(labelParams);
            Ui.textButtonInline(activity, body, "Cancel", this::cancel);
            return;
        }

        Ui.text(activity, body, status, 12, Ui.MUTED, false);
        if (error != null) {
            TextView errorLine = Ui.text(activity, body, error, 12, Ui.RED, false);
            errorLine.setPadding(0, Ui.dp(activity, 4), 0, 0);
        }
        if (signedIn) {
            Ui.gap(activity, body, 12);
            LinearLayout actions = Ui.row(activity);
            body.addView(actions);
            Button test = Ui.outlined(activity, actions, "Test connection", () -> run(false));
            Button disconnect = Ui.outlined(activity, actions, "Disconnect", this::disconnect);
            LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(-2, -2);
            left.rightMargin = Ui.dp(activity, 8);
            test.setLayoutParams(left);
            disconnect.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        } else {
            Button connect = Ui.primary(activity, body, "Connect ChatGPT", () -> run(true));
            connect.setTextSize(14);
        }
    }

    private void renderModel() {
        Ui.rule(activity, body, 14);
        Ui.label(activity, body, "Model");
        Ui.gap(activity, body, 6);
        Button picker = Ui.outlined(activity, body, selectedModel(), this::showModelPicker);
        picker.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        picker.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        picker.setMaxLines(1);
        picker.setEllipsize(TextUtils.TruncateAt.END);
        picker.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ui_dropdown, 0);
        picker.setCompoundDrawableTintList(ColorStateList.valueOf(Ui.ORANGE));
        picker.setCompoundDrawablePadding(Ui.dp(activity, 8));
        picker.setEnabled(!busy);
        picker.setAlpha(busy ? 0.38f : 1f);

        Ui.gap(activity, body, 8);
        LinearLayout refreshRow = Ui.row(activity);
        body.addView(refreshRow);
        Button refresh = Ui.iconTextButton(activity, refreshRow, R.drawable.ui_refresh,
                "Refresh model list", () -> refreshModels(null, null));
        refresh.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        refresh.setEnabled(connection.hasSession() && !busy);
        TextView count = Ui.text(activity, refreshRow, connection.getAvailableModels().isEmpty()
                ? "Not loaded" : connection.getAvailableModels().size() + " available",
                10, Ui.MUTED, true);
        count.setGravity(Gravity.END);

        String preferred = connection.getPreferredModel();
        List<String> models = connection.getAvailableModels();
        if (!preferred.isEmpty() && !models.isEmpty() && !models.contains(preferred)) {
            Ui.gap(activity, body, 6);
            Ui.text(activity, body, "Selected model " + preferred
                    + " is unavailable. Choose another model or Automatic.", 10, Ui.AMBER, true);
        }
    }

    private void renderThinking() {
        Ui.rule(activity, body, 14);
        Ui.label(activity, body, "Thinking level");
        Ui.gap(activity, body, 6);
        Ui.chips(activity, body, THINKING_LABELS, thinkingIndex(), index -> {
            connection.setPreferredReasoning(THINKING_VALUES[index]);
            render();
        }, 16);
        Ui.gap(activity, body, 8);
        Ui.text(activity, body,
                "High, Medium and Low are sent as reasoning.effort to models that support "
                        + "reasoning control. Model default leaves the choice to the model.",
                10, Ui.MUTED, true);
    }

    private void renderDetails() {
        Ui.rule(activity, body, 14);
        renderCapability();
        Ui.gap(activity, body, 10);

        LinearLayout toggle = Ui.row(activity);
        toggle.setMinimumHeight(Ui.dp(activity, 44));
        toggle.setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6));
        toggle.setClickable(true);
        toggle.setFocusable(true);
        toggle.setContentDescription(detailsOpen ? "Hide details" : "Show details");
        GradientDrawable mask = Ui.rounded(activity, 0xffffffff, 10);
        toggle.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Ui.dark() ? 0x22ffffff : 0x14000000), null, mask));

        ImageView info = new ImageView(activity);
        info.setImageResource(R.drawable.ui_info);
        info.setColorFilter(Ui.MUTED);
        info.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        toggle.addView(info, new LinearLayout.LayoutParams(
                Ui.dp(activity, 16), Ui.dp(activity, 16)));
        TextView label = Ui.text(activity, toggle, "Details", 11, Ui.MUTED, true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.leftMargin = Ui.dp(activity, 8);
        label.setLayoutParams(labelParams);
        ImageView chevron = new ImageView(activity);
        chevron.setImageResource(detailsOpen ? R.drawable.ui_expand_less : R.drawable.ui_expand_more);
        chevron.setColorFilter(Ui.MUTED);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        toggle.addView(chevron, new LinearLayout.LayoutParams(
                Ui.dp(activity, 18), Ui.dp(activity, 18)));
        toggle.setOnClickListener(v -> {
            detailsOpen = !detailsOpen;
            render();
        });
        body.addView(toggle);

        if (detailsOpen) {
            Ui.gap(activity, body, 10);
            Ui.note(activity, body, CREDENTIALS_NOTE, false);
            Ui.gap(activity, body, 8);
            Ui.note(activity, body, MODEL_NOTE, false);
        }
    }

    /** The capability group: what the connection is actually used for. */
    private void renderCapability() {
        LinearLayout row = Ui.row(activity);
        body.addView(row);
        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ui_food);
        icon.setColorFilter(connection.hasSession() ? Ui.TEAL : Ui.MUTED);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(
                Ui.dp(activity, 18), Ui.dp(activity, 18)));
        TextView label = Ui.text(activity, row, "Meal estimates", 14, Ui.INK, false);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.leftMargin = Ui.dp(activity, 8);
        label.setLayoutParams(labelParams);
        Ui.pill(activity, row, "On demand");
        Ui.gap(activity, body, 8);
        Ui.text(activity, body,
                "The app asks ChatGPT only when you tap Estimate. The estimate opens for review "
                        + "and reaches Health Connect only after you approve it.",
                10, Ui.MUTED, true);
    }

    private String selectedModel() {
        String preferred = connection.getPreferredModel();
        return preferred.isEmpty() ? "Automatic (Luna preferred)" : preferred;
    }

    private int thinkingIndex() {
        int index = Arrays.asList(THINKING_VALUES).indexOf(connection.getPreferredReasoning());
        return index < 0 ? THINKING_VALUES.length - 1 : index;
    }

    private String selectedLine() {
        StringBuilder line = new StringBuilder(selectedModel());
        String last = connection.getLastModel();
        if (!last.isEmpty() && !last.equals(connection.getPreferredModel())) {
            line.append(" \u00b7 last used ").append(last);
        }
        return line.toString();
    }

    private void showModelPicker() {
        LinearLayout form = Ui.column(activity);
        form.setPadding(Ui.dp(activity, 20), 0, Ui.dp(activity, 20), Ui.dp(activity, 12));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(form);
        AlertDialog dialog = Ui.dialog(activity)
                .setTitle("ChatGPT model").setView(scroll).setPositiveButton("Close", null).create();
        dialog.show();
        Ui.styleDialog(dialog);
        renderModelPicker(form, dialog);
        if (connection.hasSession() && connection.getAvailableModels().isEmpty()) {
            refreshModels(form, dialog);
        }
    }

    private void renderModelPicker(LinearLayout form, AlertDialog dialog) {
        if (form == null || dialog == null || !dialog.isShowing() || activity.isDestroyed()) return;
        form.removeAllViews();
        Ui.text(activity, form,
                "Automatic prefers GPT 6.1 Luna, then a smaller model. The list comes from your "
                        + "ChatGPT account.",
                12, Ui.MUTED, false);
        Ui.gap(activity, form, 12);
        LinkedHashSet<String> choices = new LinkedHashSet<>();
        String preferred = connection.getPreferredModel();
        choices.add("");
        if (connection.getAvailableModels().isEmpty()) choices.add(preferred);
        choices.addAll(connection.getAvailableModels());
        ScrollView list = new ScrollView(activity) {
            @Override protected void onMeasure(int width, int height) {
                int limit = Ui.dp(activity, 330);
                if (View.MeasureSpec.getMode(height) != View.MeasureSpec.UNSPECIFIED) {
                    limit = Math.min(View.MeasureSpec.getSize(height), limit);
                }
                super.onMeasure(width, View.MeasureSpec.makeMeasureSpec(
                        limit, View.MeasureSpec.AT_MOST));
            }
        };
        LinearLayout rows = Ui.column(activity);
        list.addView(rows);
        form.addView(list, new LinearLayout.LayoutParams(-1, -2));
        for (String slug : choices) {
            String name = slug.isEmpty() ? "Automatic (Luna preferred)" : slug;
            boolean selected = slug.equals(preferred);
            LinearLayout row = Ui.row(activity);
            row.setPadding(0, Ui.dp(activity, 11), 0, Ui.dp(activity, 11));
            row.setMinimumHeight(Ui.dp(activity, 48));
            TextView label = Ui.text(activity, row, name,
                    14, selected ? Ui.ORANGE : Ui.INK, false);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            if (selected) Ui.text(activity, row, "\u2713", 18, Ui.ORANGE, true);
            row.setContentDescription(name + (selected ? ", selected" : ""));
            row.setClickable(true);
            rows.addView(row);
            row.setOnClickListener(v -> {
                if (busy) return;
                connection.setPreferredModel(slug);
                error = null;
                status = "Model saved: " + selectedModel() + ".";
                dialog.dismiss();
                render();
            });
        }
        Ui.gap(activity, form, 10);
        if (busy) {
            Ui.text(activity, form, "Fetching the model list\u2026", 12, Ui.MUTED, false);
        } else if (error != null) {
            Ui.text(activity, form, error, 12, Ui.RED, false);
        } else if (connection.getAvailableModels().isEmpty()) {
            Ui.text(activity, form,
                    "No model list loaded yet. Refresh to fetch the models available to this account.",
                    12, Ui.MUTED, false);
        } else if (!preferred.isEmpty() && !connection.getAvailableModels().contains(preferred)) {
            Ui.text(activity, form, "Selected model " + preferred
                    + " is unavailable. Choose another model or Automatic.", 12, Ui.AMBER, false);
        }
        Button refresh = Ui.iconTextButton(activity, form, R.drawable.ui_refresh,
                "Refresh list", () -> refreshModels(form, dialog));
        refresh.setEnabled(connection.hasSession() && !busy);
    }

    private void refreshModels(LinearLayout form, AlertDialog dialog) {
        if (busy || !connection.hasSession()) return;
        final int seq = ++opSeq;
        busy = true;
        error = null;
        status = "Fetching available models\u2026";
        render();
        renderModelPicker(form, dialog);
        connection.listModels(new ChatGptConnection.Listener() {
            public void openBrowser(String url) { }
            public void complete(boolean success, String result) {
                if (seq != opSeq || !busy) return;
                busy = false;
                if (success) {
                    error = null;
                    status = "Model list updated.";
                } else {
                    error = result;
                    status = "Ready";
                }
                render();
                renderModelPicker(form, dialog);
            }
        });
    }

    private void run(boolean signIn) {
        if (busy) return;
        final int seq = ++opSeq;
        busy = true;
        error = null;
        status = signIn ? "Opening ChatGPT sign-in\u2026" : "Testing ChatGPT\u2026";
        render();
        ChatGptConnection.Listener listener = new ChatGptConnection.Listener() {
            public void openBrowser(String url) {
                if (seq != opSeq || !busy) return;
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception failure) {
                    connection.cancelOperation();
                    busy = false;
                    error = "Could not open the sign-in page.";
                    status = "Ready";
                    render();
                }
            }
            public void complete(boolean success, String result) {
                if (seq != opSeq || !busy) return;
                busy = false;
                if (success) {
                    error = null;
                    status = firstLine(result, "Ready");
                } else {
                    error = result;
                    status = "Ready";
                }
                render();
            }
        };
        if (signIn) connection.signIn(listener); else connection.test(listener);
    }

    private void cancel() {
        opSeq++;
        connection.cancelOperation();
        busy = false;
        error = null;
        status = "Cancelled";
        render();
    }

    private void disconnect() {
        opSeq++;
        connection.disconnect();
        busy = false;
        error = null;
        status = "ChatGPT session removed from this device.";
        render();
    }

    private static String firstLine(String value, String fallback) {
        if (value == null) return fallback;
        int newline = value.indexOf('\n');
        String line = (newline < 0 ? value : value.substring(0, newline)).trim();
        return line.isEmpty() ? fallback : line;
    }
}

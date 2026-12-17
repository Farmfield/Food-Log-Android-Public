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
import se.farmfield.foodlog.chatgpt.ChatGptOperations;

/**
 * The single-card ChatGPT pattern from the Android Design Scheme:
 * account, actions, model and thinking in one card, with long notes folded into Details.
 * Operation state lives in the app-scoped {@link ChatGptOperations}; this controller
 * only observes it while attached to a resumed activity.
 */
final class ChatGptSettings implements ChatGptOperations.Observer {
    final ChatGptConnection connection;
    private final ChatGptOperations operations;
    private final Activity activity;
    private LinearLayout body;
    private boolean detailsOpen;
    private LinearLayout pickerForm;
    private AlertDialog pickerDialog;
    private boolean observing;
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
        this(activity, connection, new ChatGptOperations(ChatGptOperations.backend(connection)));
    }

    ChatGptSettings(Activity activity, ChatGptConnection connection, ChatGptOperations operations) {
        this.activity = activity;
        this.connection = connection;
        this.operations = operations;
    }

    /** Attaches this activity's observer while the activity is resumed. */
    void onResume() {
        observing = true;
        operations.addObserver(this);
    }

    /** Detaches the observer so a destroyed or paused activity stops receiving updates. */
    void onPause() {
        observing = false;
        operations.removeObserver(this);
        // Keep a visible picker attached across a temporary pause. Dismissal clears it.
    }

    @Override public void onChatGptOperationsChanged() {
        if (!observing || activity.isDestroyed()) return;
        render();
        renderModelPicker(pickerForm, pickerDialog);
    }

    @Override public void openSignInUrl(String url) {
        if (!observing || activity.isDestroyed()) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception failure) {
            operations.signInPageFailed();
        }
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
        boolean busy = operations.isBusy();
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
            TextView label = Ui.text(activity, progress, operations.status(), 12, Ui.MUTED, false);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
            labelParams.leftMargin = Ui.dp(activity, 9);
            label.setLayoutParams(labelParams);
            Ui.textButtonInline(activity, body, "Cancel", operations::cancel);
            return;
        }

        Ui.text(activity, body, operations.status(), 12, Ui.MUTED, false);
        if (operations.error() != null) {
            TextView errorLine = Ui.text(activity, body, operations.error(), 12, Ui.RED, false);
            errorLine.setPadding(0, Ui.dp(activity, 4), 0, 0);
        }
        if (signedIn) {
            Ui.gap(activity, body, 12);
            LinearLayout actions = Ui.row(activity);
            body.addView(actions);
            Button test = Ui.outlined(activity, actions, "Test connection",
                    () -> operations.start(ChatGptOperations.Kind.TEST));
            Button disconnect = Ui.outlined(activity, actions, "Disconnect", operations::disconnect);
            LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(-2, -2);
            left.rightMargin = Ui.dp(activity, 8);
            test.setLayoutParams(left);
            disconnect.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        } else {
            Button connect = Ui.primary(activity, body, "Connect ChatGPT",
                    () -> operations.start(ChatGptOperations.Kind.SIGN_IN));
            connect.setTextSize(14);
        }
    }

    private void renderModel() {
        boolean busy = operations.isBusy();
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
                "Refresh model list", this::refreshModels);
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
        boolean busy = operations.isBusy();
        Ui.rule(activity, body, 14);
        Ui.label(activity, body, "Thinking level");
        Ui.gap(activity, body, 6);
        se.farmfield.healthui.SharedUi.ChipRow chips = Ui.chips(activity, body, THINKING_LABELS,
                thinkingIndex(), index -> {
                    connection.setPreferredReasoning(THINKING_VALUES[index]);
                    render();
                }, 16);
        chips.setEnabled(!busy);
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
        if (operations.isBusy()) return;
        LinearLayout form = Ui.column(activity);
        form.setPadding(Ui.dp(activity, 20), 0, Ui.dp(activity, 20), Ui.dp(activity, 12));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(form);
        AlertDialog dialog = Ui.dialog(activity)
                .setTitle("ChatGPT model").setView(scroll).setPositiveButton("Close", null).create();
        dialog.setOnDismissListener(d -> {
            if (pickerDialog == d) {
                pickerDialog = null;
                pickerForm = null;
            }
        });
        pickerForm = form;
        pickerDialog = dialog;
        dialog.show();
        Ui.styleDialog(dialog);
        renderModelPicker(form, dialog);
        if (connection.hasSession() && connection.getAvailableModels().isEmpty()
                && !operations.isBusy()) {
            refreshModels();
        }
    }

    private void renderModelPicker(LinearLayout form, AlertDialog dialog) {
        if (form == null || dialog == null || !dialog.isShowing() || activity.isDestroyed()) return;
        boolean busy = operations.isBusy();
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
            row.setAlpha(busy ? 0.38f : 1f);
            row.setClickable(true);
            rows.addView(row);
            row.setOnClickListener(v -> {
                if (operations.isBusy()) return;
                connection.setPreferredModel(slug);
                dialog.dismiss();
                operations.note("Model saved: " + selectedModel() + ".");
            });
        }
        Ui.gap(activity, form, 10);
        if (busy) {
            Ui.text(activity, form, "Fetching the model list\u2026", 12, Ui.MUTED, false);
        } else if (operations.error() != null) {
            Ui.text(activity, form, operations.error(), 12, Ui.RED, false);
        } else if (connection.getAvailableModels().isEmpty()) {
            Ui.text(activity, form,
                    "No model list loaded yet. Refresh to fetch the models available to this account.",
                    12, Ui.MUTED, false);
        } else if (!preferred.isEmpty() && !connection.getAvailableModels().contains(preferred)) {
            Ui.text(activity, form, "Selected model " + preferred
                    + " is unavailable. Choose another model or Automatic.", 12, Ui.AMBER, false);
        }
        Button refresh = Ui.iconTextButton(activity, form, R.drawable.ui_refresh,
                "Refresh list", this::refreshModels);
        refresh.setEnabled(connection.hasSession() && !busy);
    }

    private void refreshModels() {
        if (!connection.hasSession()) return;
        operations.start(ChatGptOperations.Kind.REFRESH_MODELS);
    }
}

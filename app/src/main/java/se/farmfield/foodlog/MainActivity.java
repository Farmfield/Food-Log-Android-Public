package se.farmfield.foodlog;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import se.farmfield.foodlog.chatgpt.ChatGptConnection;
import se.farmfield.healthui.SharedUi;

/** One-off meals: describe or photograph, review the ChatGPT estimate, then add to Health Connect. */
public final class MainActivity extends Activity {
    private static final String[] TABS = {"Log food", "Settings"};
    private static final int[] TAB_ICONS = {R.drawable.ui_food, R.drawable.ui_settings};
    private static final int REQUEST_CAMERA = 100;
    private static final int REQUEST_LIBRARY = 101;
    private static final int REQUEST_NUTRITION = 10;
    private static final int MAX_DESCRIPTION_CHARS = 4000;

    private AppSettings settings;
    private NutritionStore store;
    private ChatGptSettings chatGpt;
    private FoodLogApp app;
    private MealSession session;
    private final ArrayList<String> photos = new ArrayList<>();
    private final ArrayList<View> photoRemoveButtons = new ArrayList<>();

    private int currentTab;
    private String mealDescription = "";
    private String capturePath = "";
    private MealEstimate estimate;
    private JSONObject lastSaved;
    private boolean loadingDay, dayReloadRequested, visible;
    private boolean permissionRead, permissionWrite;
    private boolean openChatGptOnSettings;
    private int composerRevision;
    private boolean estimateOutdatedShown;
    private String retryEstimateId = "";
    private String reconciledEstimateId = "";
    private final MealSession.Listener sessionListener = this::syncSession;
    private final PhotoImports.Listener photoListener = this::syncPhotoImports;

    private LinearLayout permissionSlot, estimateSlot, savedSlot, todayEntries;
    private TextView todayTotal, todayStatus, composerFeedback, photoHint, todayCount;
    private EditText descriptionInput;
    private LinearLayout photoRow, sessionSlot;
    private Button cameraButton, libraryButton, estimateButton;
    private ProgressBar composerProgress;
    private String composerFeedbackText = "";
    private int composerFeedbackColor;

    @Override public void onCreate(Bundle state) {
        setTheme(new AppSettings(this).dark(this) ? R.style.FoodLogThemeDark : R.style.FoodLogThemeLight);
        super.onCreate(state);
        AppSettings.apply(this);
        settings = new AppSettings(this);
        app = (FoodLogApp) getApplication();
        store = app.store();
        session = app.session();
        chatGpt = new ChatGptSettings(this, app.chatGpt(), app.chatGptOperations());
        PhotoStore.cleanup(this);
        if (state != null) {
            currentTab = Math.max(0, Math.min(1, state.getInt("tab", 0)));
            composerRevision = Math.max(0, state.getInt("composerRevision", 0));
            mealDescription = state.getString("description", "");
            capturePath = state.getString("capturePath", "");
            ArrayList<String> savedPhotos = state.getStringArrayList("photos");
            if (savedPhotos != null) photos.addAll(savedPhotos);
            try {
                String raw = state.getString("estimate", "");
                if (!raw.isEmpty()) estimate = MealEstimate.fromJson(new JSONObject(raw));
            } catch (Exception ignored) { }
            try {
                String raw = state.getString("lastSaved", "");
                if (!raw.isEmpty()) lastSaved = new JSONObject(raw);
            } catch (Exception ignored) { }
            composerFeedbackText = state.getString("feedback", "");
            composerFeedbackColor = state.getInt("feedbackColor", Ui.MUTED);
        } else {
            try {
                String rawEstimate = settings.savedEstimate();
                if (!rawEstimate.isEmpty()) estimate = MealEstimate.fromJson(new JSONObject(rawEstimate));
            } catch (Exception invalid) {
                settings.clearSavedEstimate();
            }
        }
        permissionRead = store.allowed(NutritionStore.READ);
        permissionWrite = store.allowed(NutritionStore.WRITE);
        app.photoImports().setRevision(composerRevision);
        showTab(currentTab);
    }

    private void showTab(int index) {
        if (index == 0) showHomeTab(); else showSettingsTab();
    }

    private void onTabSelected(int index) {
        if (index == currentTab) return;
        showTab(index);
    }

    // ---------------------------------------------------------------- Home

    private void showHomeTab() {
        currentTab = 0;
        savedSlot = null;
        todayEntries = null;
        todayTotal = null;
        todayStatus = null;
        todayCount = null;

        LinearLayout page = Ui.screen(this, TABS, TAB_ICONS, 0, this::onTabSelected);
        Ui.header(this, page, "Food Log", "One-off meals, straight to Health Connect.",
                null, Ui.headerAction(this, R.drawable.ui_refresh, "Refresh today's meals", this::refreshDay));

        permissionSlot = Ui.column(this);
        page.addView(permissionSlot);
        buildComposer(page);

        estimateSlot = Ui.column(this);
        page.addView(estimateSlot);
        savedSlot = Ui.column(this);
        page.addView(savedSlot);
        buildToday(page);
        Ui.footer(this, page);

        renderPermissionSlot();
        renderEstimateSlot();
        renderSavedSlot();
        renderSessionNote();
        applyComposerBusy();
        setFeedback(composerFeedbackText, composerFeedbackColor);
        if (visible) refreshDay();
    }

    private void buildComposer(LinearLayout page) {
        LinearLayout card = Ui.section(this, page, "Log a meal",
                "Describe it, attach a photo, or both. Nothing is saved until you approve the estimate.");

        Ui.label(this, card, "Meal description");
        Ui.gap(this, card, 6);
        descriptionInput = Ui.input(this, card, null, mealDescription, true);
        descriptionInput.setMinLines(3);
        descriptionInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_DESCRIPTION_CHARS)});
        descriptionInput.setHint("For example: 2 eggs fried in 5 g butter, 1 slice of rye bread and a glass of orange juice.");
        descriptionInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                mealDescription = s.toString();
            }
            public void afterTextChanged(Editable s) {
                refreshEstimateOutdatedNote();
            }
        });

        Ui.gap(this, card, 14);
        LinearLayout photoHeader = Ui.row(this);
        card.addView(photoHeader);
        TextView photoLabel = Ui.label(this, photoHeader, "Photos");
        photoLabel.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        photoHint = Ui.text(this, photoHeader, "", 10, Ui.MUTED, true);
        photoHint.setGravity(Gravity.END);
        Ui.gap(this, card, 8);
        photoRow = Ui.column(this);
        card.addView(photoRow);
        renderPhotos();

        Ui.gap(this, card, 10);
        LinearLayout attach = Ui.row(this);
        attach.setBaselineAligned(false);
        card.addView(attach);
        cameraButton = Ui.outlinedIcon(this, attach, R.drawable.ui_camera, "Camera", this::openCamera);
        LinearLayout.LayoutParams cameraParams = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1);
        cameraParams.rightMargin = Ui.dp(this, 8);
        cameraButton.setLayoutParams(cameraParams);
        libraryButton = Ui.outlinedIcon(this, attach, R.drawable.ui_gallery, "Library", this::openLibrary);
        libraryButton.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));

        sessionSlot = Ui.column(this);
        card.addView(sessionSlot);
        renderSessionNoteInto();
        applyComposerBusy();

        estimateButton = Ui.primary(this, card, "Estimate with ChatGPT", this::estimateMeal);
        estimateButton.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ui_chatgpt, 0, 0, 0);
        estimateButton.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
        estimateButton.setCompoundDrawablePadding(Ui.dp(this, 8));
        LinearLayout feedbackRow = Ui.row(this);
        card.addView(feedbackRow);
        composerProgress = new ProgressBar(this);
        composerProgress.setVisibility(View.GONE);
        feedbackRow.addView(composerProgress, new LinearLayout.LayoutParams(
                Ui.dp(this, 16), Ui.dp(this, 16)));
        composerFeedback = Ui.text(this, feedbackRow, "", 12, Ui.MUTED, false);
        LinearLayout.LayoutParams feedbackParams = new LinearLayout.LayoutParams(0, -2, 1);
        feedbackParams.leftMargin = Ui.dp(this, 9);
        composerFeedback.setLayoutParams(feedbackParams);
        TextView finePrint = Ui.text(this, card,
                "The estimate is a draft. Check the values before adding it to Health Connect.",
                10, Ui.MUTED, true);
        finePrint.setPadding(0, Ui.dp(this, 4), 0, 0);
        applyComposerBusy();
        setFeedback(composerFeedbackText, composerFeedbackColor);
    }

    private void renderSessionNote() {
        if (sessionSlot == null) return;
        sessionSlot.removeAllViews();
        renderSessionNoteInto();
    }

    private void renderSessionNoteInto() {
        if (sessionSlot == null) return;
        if (!chatGpt.connection.hasSession()) {
            Ui.note(this, sessionSlot,
                    "ChatGPT is not connected. Connect it in Settings to estimate meals.",
                    true);
            Ui.gap(this, sessionSlot, 8);
        }
    }

    private void renderPhotos() {
        if (photoRow == null) return;
        photoRow.removeAllViews();
        photoRemoveButtons.clear();
        if (photoHint != null) {
            photoHint.setText(photos.size() + " of " + PhotoStore.MAX_PHOTOS + " attached");
        }
        if (photos.isEmpty()) return;
        boolean busy = generating() || saving();
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.TOP);
        photoRow.addView(row);
        for (int i = 0; i < photos.size(); i++) {
            String path = photos.get(i);
            final int index = i;
            FrameLayout thumbBox = new FrameLayout(this);
            LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(
                    Ui.dp(this, 96), Ui.dp(this, 96));
            if (i > 0) boxParams.leftMargin = Ui.dp(this, 8);
            row.addView(thumbBox, boxParams);

            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setContentDescription("Attached meal photo " + (i + 1));
            thumb.setBackground(Ui.rounded(this, Ui.CARD_TOP, 12));
            thumb.setClipToOutline(true);
            thumb.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Ui.dp(MainActivity.this, 12));
                }
            });
            thumb.setTag(path);
            Bitmap cached = PhotoStore.cachedPreview(path);
            if (cached != null) {
                thumb.setImageBitmap(cached);
            } else {
                decodeThumbnail(thumb, path);
            }
            thumbBox.addView(thumb, new FrameLayout.LayoutParams(-1, -1));

            FrameLayout remove = new FrameLayout(this);
            remove.setContentDescription("Remove photo " + (i + 1));
            remove.setClickable(true);
            remove.setFocusable(true);
            remove.setEnabled(!busy);
            remove.setAlpha(busy ? 0.38f : 1f);
            remove.setOnClickListener(v -> removePhoto(index));
            photoRemoveButtons.add(remove);
            remove.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x22ffffff), null, null));
            FrameLayout.LayoutParams removeParams = new FrameLayout.LayoutParams(
                    Ui.dp(this, 48), Ui.dp(this, 48), Gravity.END | Gravity.TOP);
            thumbBox.addView(remove, removeParams);
            FrameLayout circle = new FrameLayout(this);
            circle.setBackground(Ui.rounded(this, 0xcc090a0c, 50));
            circle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            remove.addView(circle, new FrameLayout.LayoutParams(
                    Ui.dp(this, 28), Ui.dp(this, 28), Gravity.TOP | Gravity.END));
            TextView x = new TextView(this);
            x.setText("\u00d7");
            x.setTextSize(18);
            x.setTextColor(Color.WHITE);
            x.setGravity(Gravity.CENTER);
            x.setIncludeFontPadding(false);
            x.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            circle.addView(x, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        }
    }

    /** Decodes a thumbnail off the main thread and applies it only while the view still represents that photo. */
    private void decodeThumbnail(ImageView target, String path) {
        app.thumbnails().execute(() -> {
            Bitmap cached = PhotoStore.cachedPreview(path);
            final Bitmap bitmap = cached != null ? cached : PhotoStore.decodePreview(path);
            runOnUiThread(() -> {
                if (isDestroyed() || bitmap == null) return;
                if (!path.equals(target.getTag()) || !photos.contains(path)) return;
                PhotoStore.cachePreview(path, bitmap);
                if (target.getParent() == null) return;
                target.setImageBitmap(bitmap);
            });
        });
    }

    private boolean generating() { return session != null && session.isGenerating(); }
    private boolean saving() { return session != null && session.isSaving(); }

    private String currentDescription() {
        String value = descriptionInput == null ? mealDescription : descriptionInput.getText().toString();
        return value == null ? "" : value.trim();
    }

    /** Re-renders the estimate card when the composer starts/stops differing from the estimate's source input. */
    private void refreshEstimateOutdatedNote() {
        boolean outdated = estimate != null && estimate.hasSource
                && !estimate.sourceMatches(currentDescription(), photos);
        if (outdated != estimateOutdatedShown) renderEstimateSlot();
    }

    private void applyComposerBusy() {
        boolean generating = generating();
        boolean saving = saving();
        boolean controlsBusy = generating || saving;
        boolean preparing = app.photoImports().pendingCount() > 0;
        if (estimateButton != null) {
            estimateButton.setEnabled(!controlsBusy && !preparing);
            estimateButton.setAlpha(controlsBusy || preparing ? 0.38f : 1f);
            estimateButton.setText(generating ? "Estimating\u2026"
                    : preparing ? "Preparing photo\u2026" : "Estimate with ChatGPT");
        }
        if (cameraButton != null) {
            cameraButton.setEnabled(!controlsBusy);
            cameraButton.setAlpha(controlsBusy ? 0.38f : 1f);
        }
        if (libraryButton != null) {
            libraryButton.setEnabled(!controlsBusy);
            libraryButton.setAlpha(controlsBusy ? 0.38f : 1f);
        }
        if (descriptionInput != null) {
            descriptionInput.setEnabled(!controlsBusy);
        }
        if (composerProgress != null) {
            composerProgress.setVisibility(generating || preparing ? View.VISIBLE : View.GONE);
        }
        for (View remove : photoRemoveButtons) {
            remove.setEnabled(!controlsBusy);
            remove.setAlpha(controlsBusy ? 0.38f : 1f);
        }
    }

    private void setFeedback(String text, int color) {
        composerFeedbackText = text == null ? "" : text;
        composerFeedbackColor = color;
        if (composerFeedback != null) {
            composerFeedback.setText(composerFeedbackText);
            composerFeedback.setTextColor(composerFeedbackColor);
            composerFeedback.setVisibility(composerFeedbackText.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private void addPhoto(String path) {
        if (path == null || path.isEmpty()) return;
        if (photos.size() >= PhotoStore.MAX_PHOTOS) {
            //noinspection ResultOfMethodCallIgnored
            new File(path).delete();
            setFeedback("You can attach up to " + PhotoStore.MAX_PHOTOS + " photos.", Ui.AMBER);
            return;
        }
        photos.add(path);
        renderPhotos();
        refreshEstimateOutdatedNote();
        setFeedback("Photo attached.", Ui.MUTED);
    }

    private void removePhoto(int index) {
        if (generating() || saving()) return;
        if (index < 0 || index >= photos.size()) return;
        String path = photos.remove(index);
        PhotoStore.evictPreview(path);
        //noinspection ResultOfMethodCallIgnored
        new File(path).delete();
        renderPhotos();
        refreshEstimateOutdatedNote();
        setFeedback("Photo removed.", Ui.MUTED);
    }

    private void clearComposer() {
        mealDescription = "";
        if (descriptionInput != null) descriptionInput.setText("");
        for (String path : photos) {
            PhotoStore.evictPreview(path);
            //noinspection ResultOfMethodCallIgnored
            new File(path).delete();
        }
        photos.clear();
        composerRevision++;
        app.photoImports().setRevision(composerRevision);
        app.photoImports().discardQueuedResults();
        renderPhotos();
    }

    private void openCamera() {
        if (generating() || saving()) return;
        if (!canAddPhoto()) return;
        try {
            File file = PhotoStore.newCameraFile(this);
            capturePath = file.getAbsolutePath();
            Uri output = PhotoStore.cameraUri(this, file);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, output);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri("meal photo", output));
            startActivityForResult(intent, REQUEST_CAMERA);
        } catch (Exception error) {
            capturePath = "";
            setFeedback("No camera app is available on this phone.", Ui.RED);
        }
    }

    private void openLibrary() {
        if (generating() || saving()) return;
        if (!canAddPhoto()) return;
        try {
            Intent intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
            intent.setType("image/*");
            startActivityForResult(intent, REQUEST_LIBRARY);
        } catch (Exception photoPickerMissing) {
            try {
                Intent fallback = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                fallback.addCategory(Intent.CATEGORY_OPENABLE);
                fallback.setType("image/*");
                startActivityForResult(fallback, REQUEST_LIBRARY);
            } catch (Exception error) {
                setFeedback("No photo picker is available on this phone.", Ui.RED);
            }
        }
    }

    private boolean canAddPhoto() {
        if (app.photoImports().canAccept(photos.size())) return true;
        setFeedback("You can attach up to " + PhotoStore.MAX_PHOTOS + " photos.", Ui.AMBER);
        return false;
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQUEST_CAMERA) {
            File file = capturePath.isEmpty() ? null : new File(capturePath);
            capturePath = "";
            Bitmap thumbnail = null;
            if (data != null && data.getExtras() != null) {
                Object extra = data.getExtras().get("data");
                if (extra instanceof Bitmap) thumbnail = (Bitmap) extra;
            }
            if (result == RESULT_OK && file != null && file.length() > 0) processCameraFile(file);
            else if (result == RESULT_OK && thumbnail != null) processCameraThumbnail(thumbnail);
            else if (file != null) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        } else if (request == REQUEST_LIBRARY && result == RESULT_OK && data != null && data.getData() != null) {
            processLibraryUri(data.getData());
        }
    }

    private void processCameraFile(File file) {
        setFeedback("Preparing photo\u2026", Ui.MUTED);
        app.photoImports().start(composerRevision, () -> PhotoStore.importCameraFile(app, file));
    }

    private void processCameraThumbnail(Bitmap thumbnail) {
        setFeedback("Preparing photo\u2026", Ui.MUTED);
        app.photoImports().start(composerRevision, () -> PhotoStore.importBitmap(app, thumbnail));
    }

    private void processLibraryUri(Uri uri) {
        setFeedback("Preparing photo\u2026", Ui.MUTED);
        app.photoImports().start(composerRevision, () -> PhotoStore.importUri(app, uri));
    }

    /** Delivers completed imports from the app-scoped queue to this activity. */
    private void syncPhotoImports() {
        if (isDestroyed()) return;
        PhotoImports imports = app.photoImports();
        PhotoImports.Result result;
        while ((result = imports.takeResult()) != null) {
            if (result.error != null) {
                setFeedback(result.error, Ui.RED);
            } else if (result.path != null) {
                addPhoto(result.path);
            }
        }
        applyComposerBusy();
    }

    private void estimateMeal() {
        if (saving()) {
            setFeedback("Wait for the current save to finish before estimating another meal.", Ui.AMBER);
            return;
        }
        if (generating()) return;
        if (app.photoImports().pendingCount() > 0) {
            setFeedback("Wait for the photo to finish preparing.", Ui.AMBER);
            return;
        }
        String description = currentDescription();
        mealDescription = description;
        if (description.isEmpty() && photos.isEmpty()) {
            setFeedback("Describe the meal or attach a photo first.", Ui.AMBER);
            return;
        }
        if (description.length() > MAX_DESCRIPTION_CHARS) {
            setFeedback("Keep the meal description under " + MAX_DESCRIPTION_CHARS + " characters.", Ui.AMBER);
            return;
        }
        if (estimate != null) {
            String state = store.journalState(estimate.id);
            if (!"none".equals(state)) {
                showUnresolvedBeforeEstimate(state);
                return;
            }
            confirmReplaceDraft(description);
            return;
        }
        continueEstimate(description);
    }

    /** Package-private for regression tests: journal state that blocks replacing the current draft. */
    String estimateJournalState() {
        return estimate == null ? "none" : store.journalState(estimate.id);
    }

    private void confirmReplaceDraft(String description) {
        AlertDialog dialog = Ui.dialog(this)
                .setTitle("Replace current estimate?")
                .setMessage("A reviewed estimate is still on screen. A new estimate will replace it "
                        + "and any edited values will be lost.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Replace", (d, w) -> continueEstimate(description))
                .create();
        dialog.show();
        Ui.styleDialog(dialog);
    }

    private void showUnresolvedBeforeEstimate(String state) {
        String title;
        String message;
        if ("saved".equals(state)) {
            title = "Already in Health Connect";
            message = "This estimate is already saved in Health Connect. Discard this draft or check "
                    + "Today before estimating another meal.";
        } else if ("conflict".equals(state)) {
            title = "Save needs attention";
            message = "Health Connect contains a different record for this estimate. Check Health "
                    + "Connect or Today and discard this draft before estimating another meal.";
        } else {
            title = "Save not confirmed";
            message = "The save for this estimate could not be confirmed. The meal may already be in "
                    + "Health Connect. Verify or discard this draft before estimating another meal.";
        }
        AlertDialog.Builder builder = Ui.dialog(this).setTitle(title).setMessage(message)
                .setNegativeButton("Cancel", null);
        if ("pending".equals(state)) {
            builder.setNeutralButton("Check Today", (d, w) -> {
                refreshDay();
                scrollTo(todayStatus);
            });
            builder.setPositiveButton("Verify save", (d, w) -> saveEstimate());
        } else {
            builder.setNeutralButton("Open Health Connect", (d, w) -> openHealthConnect());
            builder.setPositiveButton("Check Today", (d, w) -> {
                refreshDay();
                scrollTo(todayStatus);
            });
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        Ui.styleDialog(dialog);
    }

    private void continueEstimate(String description) {
        if (!chatGpt.connection.hasSession()) {
            AlertDialog connect = Ui.dialog(this)
                    .setTitle("Connect ChatGPT")
                    .setMessage("Connect ChatGPT in Settings, then return here to estimate your meal.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Open Settings", (dialog, which) -> {
                        openChatGptOnSettings = true;
                        showTab(1);
                    })
                    .create();
            connect.show();
            Ui.styleDialog(connect);
            return;
        }
        int mealType = MealEstimate.mealTypeForHour(LocalTime.now().getHour());
        if (!session.startEstimate(description, mealType, new ArrayList<>(photos))) return;
        setFeedback(photos.isEmpty() ? "Asking ChatGPT for an estimate\u2026" : "Preparing photos and asking ChatGPT\u2026",
                Ui.MUTED);
        renderEstimateSlot();
        applyComposerBusy();
    }

    /** Consumes estimate/save results from the app-scoped session and refreshes the screen. */
    private void syncSession() {
        if (isDestroyed() || session == null) return;
        MealSession.EstimateOutcome estimateOutcome = session.takeEstimateOutcome();
        if (estimateOutcome != null) handleEstimateOutcome(estimateOutcome);
        MealSession.SaveOutcome saveOutcome = session.takeSaveOutcome();
        if (saveOutcome != null) handleSaveOutcome(saveOutcome);
        applyComposerBusy();
    }

    void handleEstimateOutcome(MealSession.EstimateOutcome estimateOutcome) {
        applyComposerBusy();
        renderEstimateSlot();
        if (estimateOutcome.error != null) {
            setFeedback(estimateOutcome.error, Ui.RED);
        } else if (estimateOutcome.estimate != null) {
            estimate = estimateOutcome.estimate;
            reconciledEstimateId = "";
            estimateOutdatedShown = false;
            persistEstimate();
            renderEstimateSlot();
            setFeedback("Estimate ready. Check it before adding to Health Connect.", Ui.TEAL);
            scrollTo(estimateSlot);
        }
    }

    void handleSaveOutcome(MealSession.SaveOutcome saveOutcome) {
        NutritionStore.SaveResult result = saveOutcome.result;
        applyComposerBusy();
        if (saveOutcome.auto && result.status != NutritionStore.SaveStatus.CONFIRMED) {
            if (estimate != null && estimate.id.equals(saveOutcome.meal.id)) renderEstimateSlot();
            return;
        }
        switch (result.status) {
            case CONFIRMED -> {
                boolean currentDraft = estimate != null && estimate.id.equals(saveOutcome.meal.id);
                boolean keepComposer = currentDraft && (!estimate.sourceMatches(currentDescription(), photos)
                        || app.photoImports().hasOutstandingImports());
                String message = "Saved to Health Connect.";
                if (currentDraft) {
                    estimate = null;
                    reconciledEstimateId = "";
                    settings.clearSavedEstimate();
                    if (!keepComposer) {
                        clearComposer();
                    } else if (!currentDescription().isEmpty() || !photos.isEmpty()) {
                        message = "Saved to Health Connect. Your newer description and photos were kept.";
                    }
                } else if (estimate == null) {
                    settings.clearSavedEstimate();
                }
                setFeedback(message, Ui.TEAL);
                try {
                    lastSaved = new JSONObject().put("name", saveOutcome.meal.name)
                            .put("kcal", saveOutcome.meal.kcal)
                            .put("time", result.time)
                            .put("confirmed", true);
                } catch (org.json.JSONException ignored) { }
                renderEstimateSlot();
                renderSavedSlot();
                refreshDay();
            }
            case UNCONFIRMED -> {
                retryEstimateId = result.canRetry ? saveOutcome.meal.id : "";
                setFeedback(result.message, Ui.AMBER);
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
                renderEstimateSlot();
                refreshDay();
            }
            case CONFLICT -> {
                setFeedback(result.message, Ui.RED);
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
                renderEstimateSlot();
            }
            case FAILED -> {
                setFeedback(result.message, Ui.RED);
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
                renderEstimateSlot();
            }
        }
    }

    private void renderEstimateSlot() {
        if (estimateSlot == null) return;
        estimateSlot.removeAllViews();
        if (estimate == null) {
            estimateOutdatedShown = false;
            return;
        }
        boolean isSaving = saving();
        boolean isGenerating = generating();
        String journalState = store.journalState(estimate.id);
        boolean blocked = "pending".equals(journalState) || "conflict".equals(journalState) || "saved".equals(journalState);
        boolean outdated = estimate.hasSource && !estimate.sourceMatches(currentDescription(), photos);
        estimateOutdatedShown = outdated;
        LinearLayout card = Ui.section(this, estimateSlot, "Meal estimate",
                "Check the values before adding this meal to Health Connect.");

        LinearLayout nameRow = Ui.row(this);
        card.addView(nameRow);
        TextView name = Ui.text(this, nameRow, estimate.name, 22, Ui.INK, true);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Ui.softPill(this, nameRow, "AI draft", Ui.AMBER, Ui.AMBER_SOFT);
        TextView portion = Ui.text(this, card, estimate.portion, 14, Ui.MUTED, false);
        portion.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));

        Ui.label(this, card, "Meal");
        Ui.gap(this, card, 6);
        SharedUi.ChipRow mealChips = Ui.chips(this, card, MealEstimate.MEAL_LABELS, estimate.mealType, index -> {
            estimate.mealType = index;
            persistEstimate();
        });
        mealChips.setEnabled(!isSaving && !isGenerating && !blocked);
        Ui.gap(this, card, 14);

        LinearLayout kcalRow = Ui.row(this);
        kcalRow.setGravity(Gravity.BOTTOM);
        card.addView(kcalRow);
        TextView kcal = Ui.display(this, kcalRow, formatKcal(estimate.kcal), 36);
        TextView unit = Ui.text(this, kcalRow, "kcal", 15, Ui.MUTED, true);
        unit.setPadding(Ui.dp(this, 8), 0, 0, Ui.dp(this, 5));

        Ui.gap(this, card, 12);
        LinearLayout first = Ui.row(this);
        card.addView(first);
        metric(first, "Carbs", estimate.carbs, Ui.BLUE);
        metric(first, "Protein", estimate.protein, Ui.PURPLE);
        metric(first, "Fat", estimate.fat, Ui.AMBER);
        Ui.gap(this, card, 10);
        LinearLayout second = Ui.row(this);
        card.addView(second);
        metric(second, "Sugar", estimate.sugar, Ui.AMBER);
        metric(second, "Fiber", estimate.fiber, Ui.TEAL);
        LinearLayout filler = Ui.column(this);
        second.addView(filler, new LinearLayout.LayoutParams(0, 1, 1));

        if (!estimate.assumptions.isEmpty()) {
            Ui.gap(this, card, 12);
            Ui.label(this, card, "Assumptions");
            Ui.gap(this, card, 4);
            Ui.text(this, card, estimate.assumptions, 12, Ui.MUTED, false);
        }

        if (outdated) {
            Ui.gap(this, card, 12);
            Ui.note(this, card,
                    "This estimate is for an earlier description or photo set. Estimate again to include your changes.",
                    true);
        }
        if ("pending".equals(journalState)) {
            Ui.gap(this, card, 12);
            Ui.note(this, card,
                    "The save for this estimate was not confirmed. The meal may already be in Health Connect. "
                            + "Verify the save before trying again.",
                    true);
        } else if ("conflict".equals(journalState)) {
            Ui.gap(this, card, 12);
            Ui.note(this, card,
                    "Health Connect has a record for this save with different values. Check Health Connect "
                            + "or Today before logging this meal again.",
                    true);
        } else if ("saved".equals(journalState)) {
            Ui.gap(this, card, 12);
            Ui.note(this, card,
                    "This estimate is already saved in Health Connect. Discard the draft or check Today.",
                    false);
        }

        Ui.gap(this, card, 12);
        Ui.note(this, card, "AI estimate. Check every value before adding to Health Connect.", true);
        Ui.gap(this, card, 6);

        String addLabel;
        if (isSaving) {
            addLabel = "pending".equals(journalState) ? "Verifying save\u2026" : "Adding to Health Connect\u2026";
        } else if ("pending".equals(journalState)) {
            addLabel = "Verify save";
        } else if ("saved".equals(journalState)) {
            addLabel = "Saved to Health Connect";
        } else {
            addLabel = "Add to Health Connect";
        }
        Button add = Ui.primary(this, card, addLabel, this::saveEstimate);
        if ("pending".equals(journalState) && estimate.id.equals(retryEstimateId)) {
            Button retry = Ui.secondary(this, card, "Retry save", () -> submitEstimate(true));
            retry.setEnabled(!isSaving && !isGenerating);
        }
        add.setEnabled(!isSaving && !isGenerating && (!blocked || "pending".equals(journalState)));
        Button edit = Ui.secondary(this, card, "Edit values", this::editEstimate);
        edit.setEnabled(!isSaving && !isGenerating && !blocked);
        Button discard = Ui.textButton(this, card, "Discard estimate", this::discardEstimate);
        discard.setEnabled(!isSaving);
        discard.setTextSize(14);
    }

    private void metric(LinearLayout row, String label, Double value, int color) {
        LinearLayout block = Ui.column(this);
        row.addView(block, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.label(this, block, label);
        Ui.gap(this, block, 3);
        TextView number = Ui.display(this, block, value == null ? "\u2014" : formatGrams(value), 20);
        number.setTextColor(color);
    }

    private void persistEstimate() {
        if (estimate == null) {
            settings.clearSavedEstimate();
            return;
        }
        try {
            settings.setSavedEstimate(estimate.toJson().toString());
        } catch (Exception ignored) {
            // The in-memory estimate still works; persistence is only crash protection.
        }
    }

    private void saveEstimate() {
        submitEstimate(false);
    }

    private void submitEstimate(boolean retry) {
        if (saving() || estimate == null) return;
        if (generating()) {
            setFeedback("Let the new estimate finish, then review it before saving.", Ui.AMBER);
            return;
        }
        String journalState = store.journalState(estimate.id);
        if ("saved".equals(journalState)) {
            setFeedback("This meal is already saved in Health Connect. Check Today or discard the draft.", Ui.AMBER);
            return;
        }
        if ("conflict".equals(journalState)) {
            setFeedback("Health Connect has a different record for this save. Check Health Connect or Today before trying again.", Ui.RED);
            return;
        }
        boolean pending = "pending".equals(journalState);
        if (retry && (!pending || !estimate.id.equals(retryEstimateId))) return;
        boolean verify = pending && !retry;
        if (!store.allowed(NutritionStore.READ) || (!verify && !store.allowed(NutritionStore.WRITE))) {
            setFeedback("Allow nutrition access to continue.", Ui.AMBER);
            requestNutritionAccess();
            return;
        }
        retryEstimateId = "";
        if (!(verify ? session.startVerify(estimate, false) : session.startSave(estimate))) return;
        renderEstimateSlot();
        applyComposerBusy();
        setFeedback(verify ? "Checking the earlier save in Health Connect\u2026" : "Adding to Health Connect\u2026", Ui.MUTED);
    }

    private void discardEstimate() {
        if (saving() || estimate == null) return;
        String state = store.journalState(estimate.id);
        if ("saved".equals(state) || "pending".equals(state) || "conflict".equals(state)) {
            confirmUncertainDiscard(state);
            return;
        }
        discardEstimateNow(false);
    }

    private void confirmUncertainDiscard(String state) {
        boolean alreadySaved = "saved".equals(state);
        boolean conflict = "conflict".equals(state);
        String message;
        if (alreadySaved) {
            message = "This meal was already saved to Health Connect. Check Today before logging it again.\n\nDiscard this draft?";
        } else if (conflict) {
            message = "Health Connect has a record for this save with different values. Check Today before logging it again.\n\nDiscard this draft?";
        } else {
            message = "The meal may already be in Health Connect because the save could not be confirmed. "
                    + "Check Today before logging it again.\n\nDiscard this draft?";
        }
        AlertDialog dialog = Ui.dialog(this)
                .setTitle(alreadySaved ? "Already in Health Connect" : conflict ? "Save needs attention" : "Save not confirmed")
                .setMessage(message)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Check Today", (d, w) -> {
                    refreshDay();
                    scrollTo(todayStatus);
                })
                .setPositiveButton("Discard draft", (d, w) -> discardEstimateNow(true))
                .create();
        dialog.show();
        Ui.styleDialog(dialog);
    }

    private void discardEstimateNow(boolean keepJournal) {
        if (estimate != null && !keepJournal) store.forget(estimate.id);
        estimate = null;
        reconciledEstimateId = "";
        settings.clearSavedEstimate();
        renderEstimateSlot();
        setFeedback(keepJournal
                        ? "Draft discarded. Check Today before logging this meal again."
                        : "Estimate discarded. Nothing was added to Health Connect.",
                keepJournal ? Ui.AMBER : Ui.MUTED);
    }

    private void editEstimate() {
        if (estimate == null || saving() || generating()) return;
        if (!"none".equals(store.journalState(estimate.id))) return;
        LinearLayout form = Ui.column(this);
        form.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 4));
        Ui.text(this, form, "Values are for the entire portion. Leave an unknown nutrient blank.", 12, Ui.MUTED, false);
        EditText name = textField(form, "Food name", estimate.name, false);
        EditText portion = textField(form, "Portion", estimate.portion, false);
        EditText kcal = numberField(form, "Calories (kcal)", formatInput(estimate.kcal));
        EditText carbs = numberField(form, "Carbohydrates (g)", formatInput(estimate.carbs));
        EditText protein = numberField(form, "Protein (g)", formatInput(estimate.protein));
        EditText fat = numberField(form, "Fat (g)", formatInput(estimate.fat));
        EditText sugar = numberField(form, "Sugar (g)", formatInput(estimate.sugar));
        EditText fiber = numberField(form, "Fiber (g)", formatInput(estimate.fiber));
        TextView error = Ui.text(this, form, "", 12, Ui.RED, false);
        error.setPadding(0, Ui.dp(this, 8), 0, 0);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog = Ui.dialog(this)
                .setTitle("Edit meal values")
                .setView(scroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Use values", null)
                .create();
        dialog.setOnShowListener(shown -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                double newKcal = parseRequired(kcal.getText().toString(), "Calories");
                MealEstimate edited = new MealEstimate(estimate.id,
                        name.getText().toString().trim(), portion.getText().toString().trim(),
                        estimate.mealType, newKcal,
                        parseOptional(carbs.getText().toString()), parseOptional(protein.getText().toString()),
                        parseOptional(fat.getText().toString()), parseOptional(sugar.getText().toString()),
                        parseOptional(fiber.getText().toString()), estimate.assumptions);
                if (estimate.hasSource) {
                    edited.attachSource(estimate.sourceDescription, estimate.sourcePhotos);
                }
                estimate = edited;
                persistEstimate();
                dialog.dismiss();
                renderEstimateSlot();
                setFeedback("Values updated. Nothing is added until you approve.", Ui.MUTED);
            } catch (IllegalArgumentException invalid) {
                error.setText(invalid.getMessage());
            }
        }));
        dialog.show();
        Ui.styleDialog(dialog);
    }

    private EditText textField(LinearLayout parent, String label, String value, boolean numeric) {
        EditText input = Ui.input(this, parent, label, value, false);
        input.setInputType(numeric
                ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return input;
    }

    private EditText numberField(LinearLayout parent, String label, String value) {
        return textField(parent, label, value, true);
    }

    private void renderSavedSlot() {
        if (savedSlot == null) return;
        savedSlot.removeAllViews();
        if (lastSaved == null) return;
        LinearLayout card = Ui.card(this, savedSlot);
        LinearLayout row = Ui.row(this);
        card.addView(row);
        Ui.dot(this, row, lastSaved.optBoolean("confirmed", false) ? Ui.TEAL : Ui.AMBER);
        TextView title = Ui.text(this, row,
                lastSaved.optBoolean("confirmed", false) ? "Saved to Health Connect" : "Saved, not yet confirmed",
                15, Ui.INK, true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin = Ui.dp(this, 9);
        title.setLayoutParams(titleParams);
        String when = Instant.ofEpochMilli(lastSaved.optLong("time")).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm"));
        Ui.text(this, card, lastSaved.optString("name") + "  \u00b7  "
                + formatKcal(lastSaved.optDouble("kcal")) + " kcal  \u00b7  " + when,
                13, Ui.MUTED, false).setPadding(0, Ui.dp(this, 5), 0, 0);
        if (!lastSaved.optBoolean("confirmed", false)) {
            Ui.gap(this, card, 8);
            Ui.note(this, card, "The meal was written, but the read-back check failed. Refresh Today to confirm it.", true);
        }
        TextView dismiss = Ui.text(this, card, "Dismiss", 12, Ui.ORANGE, true);
        dismiss.setMinHeight(Ui.dp(this, 48));
        dismiss.setGravity(Gravity.CENTER_VERTICAL);
        dismiss.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        dismiss.setClickable(true);
        dismiss.setOnClickListener(v -> {
            lastSaved = null;
            renderSavedSlot();
        });
    }

    private void buildToday(LinearLayout page) {
        LinearLayout card = Ui.section(this, page, "Today", "Nutrition records in Health Connect.");
        LinearLayout totalRow = Ui.row(this);
        card.addView(totalRow);
        todayTotal = Ui.display(this, totalRow, "\u2014", 32);
        todayCount = Ui.text(this, totalRow, "", 12, Ui.MUTED, true);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(0, -2, 1);
        countParams.leftMargin = Ui.dp(this, 10);
        todayCount.setLayoutParams(countParams);
        todayCount.setGravity(Gravity.END);
        todayStatus = Ui.text(this, card, "", 12, Ui.MUTED, false);
        todayStatus.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        todayEntries = Ui.column(this);
        card.addView(todayEntries);
        Ui.gap(this, card, 4);
        Ui.action(this, card, R.drawable.ui_heart, R.drawable.ui_chevron,
                "Open Health Connect", this::openHealthConnect);
    }

    private void refreshDay() {
        if (!hasTodayViews()) return;
        if (loadingDay) {
            dayReloadRequested = true;
            return;
        }
        if (!store.available()) {
            showTodayMessage("Unavailable", "Health Connect is not available on this phone.");
            return;
        }
        if (!store.allowed(NutritionStore.READ)) {
            showTodayMessage("Access needed", "Allow nutrition read access to see today's meals.");
            return;
        }
        loadingDay = true;
        todayStatus.setText("Reading Health Connect\u2026");
        todayCount.setText("");
        final LocalDate day = LocalDate.now();
        app.io().execute(() -> {
            try {
                JSONObject report = store.day(day);
                runOnUiThread(() -> {
                    loadingDay = false;
                    if (isDestroyed()) return;
                    if (report.has("error")) {
                        showTodayMessage("Unavailable", report.optString("error"));
                    } else {
                        renderDay(report);
                    }
                    if (dayReloadRequested) {
                        dayReloadRequested = false;
                        refreshDay();
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    loadingDay = false;
                    if (isDestroyed()) return;
                    showTodayMessage("Unavailable", "Could not read Health Connect. Tap refresh to try again.");
                    if (dayReloadRequested) {
                        dayReloadRequested = false;
                        refreshDay();
                    }
                });
            }
        });
    }

    private boolean hasTodayViews() {
        return todayTotal != null && todayStatus != null && todayEntries != null;
    }

    /** Safe for callbacks that outlive the Home tab; Settings clears these views. */
    private void showTodayMessage(String total, String status) {
        if (!hasTodayViews()) return;
        todayTotal.setText(total);
        todayStatus.setText(status);
        if (todayCount != null) todayCount.setText("");
        todayEntries.removeAllViews();
    }

    private void renderDay(JSONObject report) {
        if (!hasTodayViews()) return;
        double total = report.optDouble("totalKcal", 0);
        JSONArray raw = report.optJSONArray("entries");
        List<JSONObject> entries = new ArrayList<>();
        if (raw != null) for (int i = 0; i < raw.length(); i++) {
            JSONObject row = raw.optJSONObject(i);
            if (row != null) entries.add(row);
        }
        entries.sort(Comparator.comparingLong((JSONObject row) -> row.optLong("time")).reversed());
        todayTotal.setText(formatKcal(total) + " kcal");
        todayCount.setText(entries.size() + (entries.size() == 1 ? " entry" : " entries"));
        todayStatus.setText(entries.isEmpty() ? "No meals logged today yet." : "Newest first.");
        todayEntries.removeAllViews();
        int shown = Math.min(entries.size(), 12);
        for (int i = 0; i < shown; i++) {
            addTodayEntry(entries.get(i), i == shown - 1);
        }
        if (entries.size() > shown) {
            Ui.text(this, todayEntries, (entries.size() - shown) + " more entries in Health Connect.",
                    11, Ui.MUTED, true).setPadding(0, Ui.dp(this, 6), 0, 0);
        }
    }

    private void addTodayEntry(JSONObject entry, boolean last) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        todayEntries.addView(row);
        LinearLayout words = Ui.column(this);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        String name = entry.optString("name", "");
        if (name.isBlank()) name = "Nutrition entry";
        Ui.text(this, words, name, 15, Ui.INK, true);
        String time = Instant.ofEpochMilli(entry.optLong("time")).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm"));
        String detail = time + "  \u00b7  " + (entry.has("kcal") && !entry.isNull("kcal")
                ? formatKcal(entry.optDouble("kcal")) + " kcal" : "Calories unavailable");
        String source = entry.optString("source", "");
        if (!source.isEmpty() && !source.equals(getPackageName())) {
            detail += "  \u00b7  " + sourceLabel(source);
        }
        TextView detailView = Ui.text(this, words, detail, 12, Ui.MUTED, false);
        detailView.setPadding(0, Ui.dp(this, 2), 0, 0);
        if (entry.optBoolean("canDelete", false)) {
            TextView remove = Ui.text(this, row, "Remove", 12, Ui.ORANGE, true);
            remove.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), 0, Ui.dp(this, 8));
            remove.setMinHeight(Ui.dp(this, 48));
            remove.setGravity(Gravity.CENTER_VERTICAL);
            remove.setClickable(true);
            remove.setOnClickListener(v -> confirmDelete(entry));
        }
        if (!last) Ui.divider(this, todayEntries);
    }

    private void confirmDelete(JSONObject entry) {
        String id = entry.optString("id", "");
        if (id.isEmpty()) return;
        String name = entry.optString("name", "this entry");
        AlertDialog dialog = Ui.dialog(this)
                .setTitle("Remove this entry?")
                .setMessage(name + "\n\nRemoves only this Food Log entry from Health Connect. "
                        + "Other apps keep their own copies.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, w) -> deleteEntry(id))
                .create();
        dialog.show();
        Ui.styleDialog(dialog);
    }

    private void deleteEntry(String id) {
        if (todayStatus != null) todayStatus.setText("Removing the selected entry\u2026");
        app.io().execute(() -> {
            try {
                store.delete(id);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    lastSaved = null;
                    renderSavedSlot();
                    setFeedback("Entry removed from Health Connect.", Ui.MUTED);
                    refreshDay();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (todayStatus != null) {
                        todayStatus.setText("The entry could not be removed. Refresh before trying again.");
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------- Settings

    private void showSettingsTab() {
        currentTab = 1;
        permissionSlot = null;
        estimateSlot = null;
        savedSlot = null;
        todayEntries = null;
        todayTotal = null;
        todayStatus = null;
        todayCount = null;
        descriptionInput = null;
        photoRow = null;
        sessionSlot = null;
        composerFeedback = null;
        composerProgress = null;
        estimateButton = null;
        cameraButton = null;
        libraryButton = null;
        photoHint = null;

        LinearLayout page = Ui.screen(this, TABS, TAB_ICONS, 1, this::onTabSelected);
        Ui.header(this, page, "Settings", "Connection, appearance and access.", null, null);
        buildHealthConnectSettings(page);
        buildAppearanceSettings(page);
        LinearLayout chatGptCard = chatGpt.addTo(page);
        buildAbout(page);
        Ui.footer(this, page);
        if (openChatGptOnSettings) {
            openChatGptOnSettings = false;
            page.post(() -> scrollTo(chatGptCard));
        }
    }

    private void buildHealthConnectSettings(LinearLayout page) {
        LinearLayout card = Ui.section(this, page, "Health Connect",
                "Read today's meals and write the meals you approve.");
        boolean read = store.allowed(NutritionStore.READ);
        boolean write = store.allowed(NutritionStore.WRITE);
        TextView readBadge = Ui.permission(this, card, R.drawable.ui_heart,
                "Meal read access", "Show today's nutrition records and confirm saves.");
        Ui.badge(this, readBadge, read ? "On" : "Access needed", read ? Ui.TEAL : Ui.AMBER,
                read ? Ui.TEAL_SOFT : Ui.AMBER_SOFT);
        TextView writeBadge = Ui.permission(this, card, R.drawable.ui_food,
                "Meal write access", "Add the meals you approve to Health Connect.");
        Ui.badge(this, writeBadge, write ? "On" : "Access needed", write ? Ui.TEAL : Ui.AMBER,
                write ? Ui.TEAL_SOFT : Ui.AMBER_SOFT);
        if (!store.available()) {
            Ui.gap(this, card, 12);
            Ui.note(this, card, "Health Connect is not available on this phone.", true);
            return;
        }
        if (!read || !write) {
            Button allow = Ui.primary(this, card, "Allow nutrition access", this::requestNutritionAccess);
            allow.setTextSize(14);
        }
        Ui.action(this, card, R.drawable.ui_heart, R.drawable.ui_chevron,
                "Open Health Connect", this::openHealthConnect);
        Ui.note(this, card,
                "Food Log writes only the meal you approve. It never edits records from other apps; "
                        + "your own entries can be removed from the Today list.",
                false);
    }

    private void buildAppearanceSettings(LinearLayout page) {
        LinearLayout card = Ui.section(this, page, "Appearance", "Dark, light or follow the system.");
        String theme = settings.theme();
        int selected = AppSettings.THEME_LIGHT.equals(theme) ? 1 : AppSettings.THEME_SYSTEM.equals(theme) ? 0 : 2;
        Ui.chips(this, card, new String[]{"System", "Light", "Dark"}, selected, index -> {
            settings.setTheme(index == 0 ? AppSettings.THEME_SYSTEM
                    : index == 1 ? AppSettings.THEME_LIGHT : AppSettings.THEME_DARK);
            recreate();
        });
        Ui.gap(this, card, 8);
        Ui.text(this, card,
                "Dark is the designed default. The app follows the system only when System is selected.",
                10, Ui.MUTED, true);
    }

    private void buildAbout(LinearLayout page) {
        LinearLayout card = Ui.section(this, page, "About", "How Food Log handles your data.");
        Ui.text(this, card, "Food Log " + BuildConfig.VERSION_NAME, 15, Ui.INK, true);
        Ui.gap(this, card, 8);
        Ui.note(this, card,
                "Meal descriptions and attached photos are sent to ChatGPT only when you tap "
                        + "Estimate. Photos are kept in the app cache and cleaned up; logs go to "
                        + "Health Connect only after you approve them. No analytics and no "
                        + "background ChatGPT work.",
                false);
        Ui.gap(this, card, 8);
        Ui.text(this, card,
                "ChatGPT estimates are guesses. Check calories and macros before adding a meal.",
                10, Ui.MUTED, true);
    }

    // -------------------------------------------------------- Common actions

    private void requestNutritionAccess() {
        requestPermissions(new String[]{NutritionStore.READ, NutritionStore.WRITE}, REQUEST_NUTRITION);
    }

    private void openHealthConnect() {
        try {
            startActivity(new Intent("android.health.connect.action.MANAGE_HEALTH_DATA"));
        } catch (Exception error) {
            Toast.makeText(this, "Open Health Connect from Android Settings to manage your data.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void renderPermissionSlot() {
        if (permissionSlot == null) return;
        permissionSlot.removeAllViews();
        boolean read = store.allowed(NutritionStore.READ);
        boolean write = store.allowed(NutritionStore.WRITE);
        if (read && write) return;
        LinearLayout card = Ui.section(this, permissionSlot, "Health Connect",
                "One-time access for reading and writing meals.");
        TextView state = Ui.text(this, card, read || write ? "Partial access" : "Access needed",
                22, Ui.AMBER, true);
        state.setPadding(0, 0, 0, Ui.dp(this, 4));
        Ui.text(this, card,
                "Food Log writes the meal you approve to Health Connect and reads back the day's "
                        + "records so you can see what was logged.",
                13, Ui.MUTED, false);
        if (!store.available()) {
            Ui.gap(this, card, 10);
            Ui.note(this, card, "Health Connect is not available on this phone.", true);
            return;
        }
        Button allow = Ui.primary(this, card, "Allow nutrition access", this::requestNutritionAccess);
        allow.setTextSize(14);
        Ui.action(this, card, R.drawable.ui_heart, R.drawable.ui_chevron,
                "Open Health Connect", this::openHealthConnect);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != REQUEST_NUTRITION || isDestroyed()) return;
        permissionRead = store.allowed(NutritionStore.READ);
        permissionWrite = store.allowed(NutritionStore.WRITE);
        showTab(currentTab);
    }

    @Override public void onResume() {
        super.onResume();
        visible = true;
        chatGpt.onResume();
        chatGpt.connection.setForeground(true);
        session.addListener(sessionListener);
        app.photoImports().addListener(photoListener);
        syncSession();
        syncPhotoImports();
        boolean read = store.allowed(NutritionStore.READ);
        boolean write = store.allowed(NutritionStore.WRITE);
        if (read != permissionRead || write != permissionWrite) {
            permissionRead = read;
            permissionWrite = write;
            if (currentTab == 1) {
                showSettingsTab();
                return;
            }
        }
        reconcilePendingSave();
        if (currentTab == 0) {
            renderSessionNote();
            renderPermissionSlot();
            refreshDay();
        }
    }

    /** Silently checks an unresolved save once per activity so restart never leaves it stuck. */
    private void reconcilePendingSave() {
        if (estimate == null || store == null || session == null) return;
        if (saving() || generating()) return;
        if (!"pending".equals(store.journalState(estimate.id))) return;
        if (estimate.id.equals(reconciledEstimateId)) return;
        if (!store.available() || !store.allowed(NutritionStore.READ)) return;
        if (session.startVerify(estimate, true)) {
            reconciledEstimateId = estimate.id;
            renderEstimateSlot();
        }
    }

    @Override public void onPause() {
        visible = false;
        session.removeListener(sessionListener);
        app.photoImports().removeListener(photoListener);
        chatGpt.onPause();
        chatGpt.connection.setForeground(false);
        super.onPause();
    }

    @Override public void onDestroy() {
        session.removeListener(sessionListener);
        app.photoImports().removeListener(photoListener);
        chatGpt.onPause();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (currentTab != 0) {
            showTab(0);
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", currentTab);
        state.putInt("composerRevision", composerRevision);
        state.putString("description", descriptionInput == null ? mealDescription : descriptionInput.getText().toString());
        state.putString("capturePath", capturePath);
        state.putStringArrayList("photos", new ArrayList<>(photos));
        state.putString("feedback", composerFeedbackText);
        state.putInt("feedbackColor", composerFeedbackColor);
        try {
            state.putString("estimate", estimate == null ? "" : estimate.toJson().toString());
        } catch (Exception ignored) { }
        state.putString("lastSaved", lastSaved == null ? "" : lastSaved.toString());
        super.onSaveInstanceState(state);
    }

    // --------------------------------------------------------------- Helpers

    private void scrollTo(View target) {
        if (target == null || !(target.getParent() instanceof View)) return;
        View page = (View) target.getParent();
        if (page.getParent() instanceof ScrollView) {
            ScrollView scroll = (ScrollView) page.getParent();
            target.post(() -> scroll.smoothScrollTo(0, Math.max(0, target.getTop() - Ui.dp(this, 12))));
        }
    }

    private String sourceLabel(String packageName) {
        try {
            return getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
            return "Health Connect";
        }
    }

    private static String formatKcal(double value) {
        return value == Math.rint(value)
                ? String.format(Locale.getDefault(), "%.0f", value)
                : String.format(Locale.getDefault(), "%.1f", value);
    }

    private static String formatGrams(double value) {
        return value == Math.rint(value)
                ? String.format(Locale.getDefault(), "%.0f g", value)
                : String.format(Locale.getDefault(), "%.1f g", value);
    }

    private static String formatInput(Double value) {
        if (value == null) return "";
        return value == Math.rint(value)
                ? String.format(Locale.US, "%.0f", value)
                : String.format(Locale.US, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static double parseRequired(String text, String label) {
        String value = text == null ? "" : text.trim().replace(',', '.');
        if (value.isEmpty()) throw new IllegalArgumentException(label + " is required.");
        try {
            double parsed = Double.parseDouble(value);
            if (!Double.isFinite(parsed)) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(label + " must be a number.");
        }
    }

    private static Double parseOptional(String text) {
        String value = text == null ? "" : text.trim().replace(',', '.');
        if (value.isEmpty()) return null;
        try {
            double parsed = Double.parseDouble(value);
            if (!Double.isFinite(parsed)) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Nutrients must be numbers or left blank.");
        }
    }
}

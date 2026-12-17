package se.farmfield.foodlog;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class EstimateSaveFlowTest {
    private Application app;
    private SharedPreferences settings;
    private SharedPreferences journal;
    private ActivityController<MainActivity> controller;

    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        settings = app.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE);
        journal = app.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE);
        app.getSharedPreferences("food_log_chatgpt_settings", Context.MODE_PRIVATE).edit().clear().commit();
        settings.edit().clear().commit();
        journal.edit().clear().commit();
        FoodLogApp foodApp = (FoodLogApp) app;
        foodApp.replaceThumbnails(new TestExecutors.ImmediateExecutorService());
        foodApp.replacePhotoImports(new PhotoImports(new TestExecutors.ImmediateExecutorService()));
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        settings.edit().clear().commit();
        journal.edit().clear().commit();
        FoodLogApp foodApp = (FoodLogApp) app;
        foodApp.replacePhotoImports(null);
        foodApp.replaceThumbnails(null);
    }

    private static String estimateJson(String id, String sourceDescription, String... sourcePhotos) throws Exception {
        MealEstimate meal = new MealEstimate(id, "Shawarma wrap", "1 wrap", 2, 640,
                58.0, 38.0, 27.0, 7.0, 5.0, "Estimated");
        if (sourceDescription != null) meal.attachSource(sourceDescription, List.of(sourcePhotos));
        return meal.toJson().toString();
    }

    private void launch() {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
    }

    private MainActivity activity() {
        return controller.get();
    }

    private View root() {
        return activity().getWindow().getDecorView();
    }

    private EditText descriptionInput() throws Exception {
        return (EditText) getField(activity(), "descriptionInput");
    }

    @SuppressWarnings("unchecked")
    private List<String> photos() throws Exception {
        return (ArrayList<String>) getField(activity(), "photos");
    }

    private MealEstimate estimate() throws Exception {
        return (MealEstimate) getField(activity(), "estimate");
    }

    private static Object getField(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private void addPhoto(String path) throws Exception {
        invoke(activity(), "addPhoto", new Class<?>[]{String.class}, path);
    }

    private void removePhoto(int index) throws Exception {
        invoke(activity(), "removePhoto", new Class<?>[]{int.class}, index);
    }

    private void writeJournal(String id, String state, long time, String recordId, String fingerprint) throws Exception {
        journal.edit().putString(id, new JSONObject()
                .put("id", id).put("kcal", 640).put("recordId", recordId)
                .put("time", time).put("state", state).put("fingerprint", fingerprint).toString()).commit();
    }

    private void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static AlertDialog latestDialog() {
        ShadowAlertDialog.getLatestAlertDialog();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("Expected an AlertDialog", dialog);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("Expected the AlertDialog to be showing", dialog.isShowing());
        return dialog;
    }

    private static String dialogTitle(AlertDialog dialog) {
        return String.valueOf(Shadows.shadowOf(dialog).getTitle());
    }

    private void clickDialog(AlertDialog dialog, int which) {
        assertNotNull(dialog.getButton(which));
        dialog.getButton(which).performClick();
        idle();
    }

    private static TextView find(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static TextView findContaining(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(text)) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findContaining(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static final String OUTDATED = "earlier description or photo set";

    @Test public void changedTextMarksEstimateOutdatedAndClearsWhenTextMatchesAgain() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("assoc-text", "")).commit();
        launch();
        assertNull(findContaining(root(), OUTDATED));

        descriptionInput().setText("two eggs and toast");
        assertNotNull(findContaining(root(), OUTDATED));

        descriptionInput().setText("");
        assertNull(findContaining(root(), OUTDATED));
    }

    @Test public void addedAndRemovedPhotosUpdateEstimateOutdatedAssociation() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("assoc-photos", "", "/cache/src1.jpg")).commit();
        launch();
        assertNotNull("Composer has no photos while the estimate was made with one", findContaining(root(), OUTDATED));

        addPhoto("/cache/src1.jpg");
        assertNull(findContaining(root(), OUTDATED));
        assertEquals(List.of("/cache/src1.jpg"), photos());

        addPhoto("/cache/src2.jpg");
        assertNotNull(findContaining(root(), OUTDATED));

        removePhoto(1);
        assertNull(findContaining(root(), OUTDATED));

        removePhoto(0);
        assertNotNull(findContaining(root(), OUTDATED));
    }

    @Test public void recreationPreservesComposerAssociationAndSource() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("assoc-recreate", "original meal")).commit();
        launch();
        descriptionInput().setText("changed meal");
        assertNotNull(findContaining(root(), OUTDATED));

        controller.recreate();
        idle();

        assertEquals("changed meal", descriptionInput().getText().toString());
        assertNotNull(findContaining(root(), OUTDATED));
        assertNotNull(find(root(), "Meal estimate"));
        assertNotNull(estimate());
        assertTrue(estimate().hasSource);
        assertEquals("original meal", estimate().sourceDescription);
        assertTrue(new JSONObject(settings.getString("saved_estimate", "")).has("sourceDescription"));
    }

    @Test public void failedRegenerationKeepsExistingEstimateAndItsSource() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("assoc-failed", "original meal")).commit();
        launch();
        descriptionInput().setText("changed meal");
        String id = estimate().id;

        activity().handleEstimateOutcome(new MealSession.EstimateOutcome(null,
                "ChatGPT could not estimate this meal. Try again."));
        idle();

        assertNotNull(estimate());
        assertEquals(id, estimate().id);
        assertNotNull(find(root(), "Shawarma wrap"));
        assertNotNull(find(root(), "ChatGPT could not estimate this meal. Try again."));
        assertNotNull(findContaining(root(), OUTDATED));
    }

    @Test public void savingOlderEstimateKeepsNewerComposerTextAndPhotos() throws Exception {
        File kept = File.createTempFile("foodlog-kept", ".jpg");
        try (FileOutputStream out = new FileOutputStream(kept)) {
            out.write("photo bytes".getBytes(StandardCharsets.UTF_8));
        }
        try {
            settings.edit().putString("saved_estimate", estimateJson("assoc-older", "old meal")).commit();
            launch();
            descriptionInput().setText("brand new meal");
            addPhoto(kept.getAbsolutePath());
            assertNotNull(findContaining(root(), OUTDATED));

            MealEstimate snapshot = estimate().snapshot();
            activity().handleSaveOutcome(new MealSession.SaveOutcome(snapshot,
                    new NutritionStore.SaveResult(NutritionStore.SaveStatus.CONFIRMED, "record-1",
                            System.currentTimeMillis(), "Saved to Health Connect."), false));
            idle();

            assertNull(estimate());
            assertNull(find(root(), "Meal estimate"));
            assertEquals("", settings.getString("saved_estimate", ""));
            assertEquals("brand new meal", descriptionInput().getText().toString());
            assertEquals(List.of(kept.getAbsolutePath()), photos());
            assertTrue("Newer photo must not be deleted when saving an older estimate", kept.exists());
            assertNotNull(findContaining(root(), "newer description and photos were kept"));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            kept.delete();
        }
    }

    @Test public void savingMatchingEstimateClearsComposerAndDeletesPhoto() throws Exception {
        File photo = File.createTempFile("foodlog-match", ".jpg");
        try (FileOutputStream out = new FileOutputStream(photo)) {
            out.write("photo bytes".getBytes(StandardCharsets.UTF_8));
        }
        try {
            settings.edit().putString("saved_estimate",
                    estimateJson("assoc-match", "same meal", photo.getAbsolutePath())).commit();
            launch();
            descriptionInput().setText("same meal");
            addPhoto(photo.getAbsolutePath());
            assertNull(findContaining(root(), OUTDATED));

            MealEstimate snapshot = estimate().snapshot();
            activity().handleSaveOutcome(new MealSession.SaveOutcome(snapshot,
                    new NutritionStore.SaveResult(NutritionStore.SaveStatus.CONFIRMED, "record-2",
                            System.currentTimeMillis(), "Saved to Health Connect."), false));
            idle();

            assertNull(estimate());
            assertEquals("", descriptionInput().getText().toString());
            assertTrue(photos().isEmpty());
            assertFalse("Matching photo must be deleted after a confirmed save", photo.exists());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            photo.delete();
        }
    }

    @Test public void legacyEstimateNeverClearsNewerComposerTextWhenSaved() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("assoc-legacy", null)).commit();
        launch();
        descriptionInput().setText("new draft text");
        assertNull("Legacy estimates have no source snapshot to compare", findContaining(root(), OUTDATED));

        MealEstimate snapshot = estimate().snapshot();
        activity().handleSaveOutcome(new MealSession.SaveOutcome(snapshot,
                new NutritionStore.SaveResult(NutritionStore.SaveStatus.CONFIRMED, "record-3",
                        System.currentTimeMillis(), "Saved to Health Connect."), false));
        idle();

        assertNull(estimate());
        assertEquals("new draft text", descriptionInput().getText().toString());
    }

    @Test public void pendingJournalBlocksRegenerationAndShowsVerifyAction() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("pending-draft", "")).commit();
        writeJournal("pending-draft", "pending", 1234L, "record-pending", "fingerprint");
        launch();
        descriptionInput().setText("another meal");

        TextView verify = find(root(), "Verify save");
        assertNotNull(verify);
        assertTrue(verify.isEnabled());
        assertNull(find(root(), "Add to Health Connect"));
        assertFalse(find(root(), "Edit values").isEnabled());
        assertFalse(find(root(), "Lunch").isEnabled());
        assertNotNull(findContaining(root(), "was not confirmed"));

        find(root(), "Estimate with ChatGPT").performClick();
        idle();
        AlertDialog dialog = latestDialog();
        assertEquals("Save not confirmed", dialogTitle(dialog));
        assertTrue(String.valueOf(Shadows.shadowOf(dialog).getMessage()).contains("may already be in Health Connect"));
        assertNotNull(dialog.getButton(AlertDialog.BUTTON_POSITIVE));
        assertEquals("Verify save", dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertFalse(((FoodLogApp) app).session().isGenerating());
        assertNotNull(estimate());
    }

    @Test public void savedJournalBlocksRegenerationAndDisablesActions() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("saved-draft", "")).commit();
        writeJournal("saved-draft", "saved", 1234L, "record-saved", "fingerprint");
        launch();
        descriptionInput().setText("another meal");

        TextView saved = find(root(), "Saved to Health Connect");
        assertNotNull(saved);
        assertFalse(saved.isEnabled());
        assertNull(find(root(), "Add to Health Connect"));
        assertFalse(find(root(), "Edit values").isEnabled());
        assertNotNull(findContaining(root(), "already saved in Health Connect"));

        find(root(), "Estimate with ChatGPT").performClick();
        idle();
        AlertDialog dialog = latestDialog();
        assertEquals("Already in Health Connect", dialogTitle(dialog));
        assertFalse(((FoodLogApp) app).session().isGenerating());
        assertNotNull(estimate());
    }

    @Test public void conflictJournalDisablesActionsAndDirectsToToday() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("conflict-draft", "")).commit();
        writeJournal("conflict-draft", "conflict", 1234L, "record-conflict", "fingerprint");
        launch();
        descriptionInput().setText("another meal");

        TextView add = find(root(), "Add to Health Connect");
        assertNotNull(add);
        assertFalse(add.isEnabled());
        assertFalse(find(root(), "Edit values").isEnabled());
        assertNotNull(findContaining(root(), "different values"));

        find(root(), "Estimate with ChatGPT").performClick();
        idle();
        AlertDialog dialog = latestDialog();
        assertEquals("Save needs attention", dialogTitle(dialog));
        assertFalse(((FoodLogApp) app).session().isGenerating());
    }

    @Test public void replaceConfirmationProtectsExistingDraftBeforeStartingAnotherEstimate() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("replace-draft", "")).commit();
        launch();
        descriptionInput().setText("another meal");

        find(root(), "Estimate with ChatGPT").performClick();
        idle();
        AlertDialog replace = latestDialog();
        assertEquals("Replace current estimate?", dialogTitle(replace));
        clickDialog(replace, AlertDialog.BUTTON_NEGATIVE);
        assertNotNull(estimate());
        assertEquals("another meal", descriptionInput().getText().toString());
        assertFalse(((FoodLogApp) app).session().isGenerating());

        find(root(), "Estimate with ChatGPT").performClick();
        idle();
        AlertDialog again = latestDialog();
        assertEquals("Replace current estimate?", dialogTitle(again));
        clickDialog(again, AlertDialog.BUTTON_POSITIVE);
        AlertDialog connect = latestDialog();
        assertEquals("Connect ChatGPT", dialogTitle(connect));
        clickDialog(connect, AlertDialog.BUTTON_NEGATIVE);
        assertNotNull("Old draft stays on screen until a new estimate actually arrives", estimate());
        assertEquals("replace-draft", estimate().id);
        assertFalse(((FoodLogApp) app).session().isGenerating());
    }

    @Test public void discardingUncertainDraftKeepsJournalEntry() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("discard-pending", "")).commit();
        writeJournal("discard-pending", "pending", 1234L, "record-discard", "fingerprint");
        launch();

        find(root(), "Discard estimate").performClick();
        idle();
        AlertDialog dialog = latestDialog();
        assertEquals("Save not confirmed", dialogTitle(dialog));
        clickDialog(dialog, AlertDialog.BUTTON_POSITIVE);

        assertNull(estimate());
        assertEquals("", settings.getString("saved_estimate", ""));
        assertTrue(new JSONObject(journal.getString("discard-pending", "")).has("recordId"));
        assertNotNull(findContaining(root(), "Check Today before logging this meal again"));
    }

    @Test public void discardingConflictDraftKeepsJournalEntry() throws Exception {
        settings.edit().putString("saved_estimate", estimateJson("discard-conflict", "")).commit();
        writeJournal("discard-conflict", "conflict", 1234L, "record-conflict", "fingerprint");
        launch();

        find(root(), "Discard estimate").performClick();
        idle();
        AlertDialog dialog = latestDialog();
        assertEquals("Save needs attention", dialogTitle(dialog));
        clickDialog(dialog, AlertDialog.BUTTON_POSITIVE);

        assertNull(estimate());
        assertEquals("conflict", new JSONObject(journal.getString("discard-conflict", "")).getString("state"));
    }

    @Test public void restartAutoReconcilesPendingSaveWithoutInserting() throws Exception {
        Shadows.shadowOf(app).grantPermissions(NutritionStore.READ, NutritionStore.WRITE);
        MealEstimate meal = new MealEstimate("restart-draft", "Shawarma wrap", "1 wrap", 2, 640,
                58.0, 38.0, 27.0, 7.0, 5.0, "Estimated");
        meal.attachSource("", List.of());
        long time = System.currentTimeMillis() - 10_000L;
        String recordId = "record-restart";
        NutritionStoreTest.FakeHealthClient health = new NutritionStoreTest.FakeHealthClient(app.getPackageName());
        HealthClient.Record stored = new HealthClient.Record();
        stored.id = "hc-record-1";
        stored.clientRecordId = recordId;
        stored.packageName = app.getPackageName();
        stored.mealName = meal.name;
        stored.mealType = meal.healthMealType();
        stored.kcal = meal.kcal;
        stored.carbs = meal.carbs;
        stored.protein = meal.protein;
        stored.fat = meal.fat;
        stored.sugar = meal.sugar;
        stored.fiber = meal.fiber;
        stored.startMillis = time;
        stored.endMillis = time + 1000;
        health.records.add(stored);
        writeJournal(meal.id, "pending", time, recordId, meal.fingerprint());
        settings.edit().putString("saved_estimate", meal.toJson().toString()).commit();

        FoodLogApp foodApp = (FoodLogApp) app;
        foodApp.replaceStore(new NutritionStore(app, health));
        foodApp.replaceSaves(new TestExecutors.ImmediateExecutorService());
        launch();
        idle();

        assertNull(estimate());
        assertNull(find(root(), "Meal estimate"));
        assertEquals("saved", new JSONObject(journal.getString(meal.id, "")).getString("state"));
        assertEquals("", settings.getString("saved_estimate", ""));
        assertEquals("Auto-reconcile must only verify, never insert", 0, health.insertCalls);
        assertNotNull(find(root(), "Saved to Health Connect"));
    }

    @Test public void restartWithMissingPendingRecordKeepsDraftAndNeverInserts() throws Exception {
        Shadows.shadowOf(app).grantPermissions(NutritionStore.READ, NutritionStore.WRITE);
        MealEstimate meal = new MealEstimate("restart-missing", "Shawarma wrap", "1 wrap", 2, 640,
                58.0, 38.0, 27.0, 7.0, 5.0, "Estimated");
        meal.attachSource("", List.of());
        long time = System.currentTimeMillis() - 10_000L;
        String recordId = "record-missing";
        NutritionStoreTest.FakeHealthClient health = new NutritionStoreTest.FakeHealthClient(app.getPackageName());
        writeJournal(meal.id, "pending", time, recordId, meal.fingerprint());
        settings.edit().putString("saved_estimate", meal.toJson().toString()).commit();

        FoodLogApp foodApp = (FoodLogApp) app;
        foodApp.replaceStore(new NutritionStore(app, health));
        foodApp.replaceSaves(new TestExecutors.ImmediateExecutorService());
        launch();
        idle();

        assertNotNull(estimate());
        assertEquals("restart-missing", estimate().id);
        assertEquals("pending", new JSONObject(journal.getString(meal.id, "")).getString("state"));
        assertFalse(settings.getString("saved_estimate", "").isEmpty());
        assertEquals("Auto-reconcile must never insert", 0, health.insertCalls);
        assertNotNull(find(root(), "Verify save"));
        assertNotNull(findContaining(root(), "was not confirmed"));
        find(root(), "Verify save").performClick();
        idle();
        assertEquals("Manual verification is read-only", 0, health.insertCalls);
        find(root(), "Retry save").performClick();
        idle();
        assertEquals(1, health.insertCalls);
        assertEquals(recordId, health.records.get(0).clientRecordId);
        assertEquals(time, health.records.get(0).startMillis);
        assertNull(estimate());
    }
}

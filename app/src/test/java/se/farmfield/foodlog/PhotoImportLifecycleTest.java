package se.farmfield.foodlog;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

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

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhotoImportLifecycleTest {
    private Application app;
    private FoodLogApp foodApp;
    private TestExecutors.ManualExecutor importsExecutor;
    private ActivityController<MainActivity> controller;
    private ActivityController<MainActivity> secondController;
    private final ArrayList<File> tempFiles = new ArrayList<>();

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        SharedPreferences settings = app.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE);
        SharedPreferences chat = app.getSharedPreferences("food_log_chatgpt_settings", Context.MODE_PRIVATE);
        SharedPreferences journal = app.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE);
        settings.edit().clear().commit();
        chat.edit().clear().commit();
        journal.edit().clear().commit();
        foodApp = (FoodLogApp) app;
        importsExecutor = new TestExecutors.ManualExecutor();
        foodApp.replacePhotoImports(new PhotoImports(importsExecutor));
        foodApp.replaceThumbnails(new TestExecutors.ImmediateExecutorService());
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        if (secondController != null) secondController.pause().stop().destroy();
        for (File file : tempFiles) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        tempFiles.clear();
        foodApp.replacePhotoImports(null);
        foodApp.replaceThumbnails(null);
        app.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("food_log_chatgpt_settings", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private File tempPhoto(String name) throws Exception {
        File file = File.createTempFile(name, ".jpg");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("photo bytes".getBytes(StandardCharsets.UTF_8));
        }
        tempFiles.add(file);
        return file;
    }

    private void launch() {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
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

    @SuppressWarnings("unchecked")
    private static ArrayList<String> photos(MainActivity activity) throws Exception {
        return (ArrayList<String>) getField(activity, "photos");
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

    @Test public void pendingImportSurvivesRecreationAndResultReachesCurrentActivity() throws Exception {
        launch();
        MainActivity first = controller.get();
        File photo = tempPhoto("foodlog-rotation");
        PhotoImports imports = foodApp.photoImports();
        imports.start(imports.activeRevision(), photo::getAbsolutePath);

        assertNotNull(find(first.getWindow().getDecorView(), "Preparing photo\u2026"));
        assertNull(find(first.getWindow().getDecorView(), "Estimate with ChatGPT"));

        controller.recreate();
        idle();
        MainActivity recreated = controller.get();
        assertNotSame(first, recreated);
        assertTrue(photos(first).isEmpty());
        assertTrue(photos(recreated).isEmpty());
        assertNotNull(find(recreated.getWindow().getDecorView(), "Preparing photo\u2026"));

        importsExecutor.runAll();
        idle();

        assertEquals(1, photos(recreated).size());
        assertEquals(photo.getAbsolutePath(), photos(recreated).get(0));
        assertNotNull(find(recreated.getWindow().getDecorView(), "1 of 3 attached"));
        TextView estimate = find(recreated.getWindow().getDecorView(), "Estimate with ChatGPT");
        assertNotNull(estimate);
        assertTrue(estimate.isEnabled());
        assertTrue("Old activity must not receive the import", photos(first).isEmpty());
    }

    @Test public void resultCompletedWhileNoActivityIsAttachedIsDeliveredOnNextResume() throws Exception {
        launch();
        MainActivity first = controller.get();
        File photo = tempPhoto("foodlog-detached");
        PhotoImports imports = foodApp.photoImports();
        imports.start(imports.activeRevision(), photo::getAbsolutePath);

        controller.pause().stop().destroy();
        controller = null;
        importsExecutor.runAll();
        idle();
        assertTrue("No activity is attached, so the result stays queued", photos(first).isEmpty());
        assertTrue(photo.exists());
        assertFalse(imports.canAccept(3));
        assertEquals(0, imports.pendingCount());
        assertFalse("One queued result plus two attached would exceed the limit", imports.canAccept(2));
        assertTrue(imports.canAccept(0));

        launch();
        idle();
        MainActivity current = controller.get();

        assertEquals(1, photos(current).size());
        assertEquals(photo.getAbsolutePath(), photos(current).get(0));
        assertNotNull(find(current.getWindow().getDecorView(), "1 of 3 attached"));
        assertTrue("Queued result was delivered, not retained", imports.canAccept(1));
        assertNull(imports.takeResult());
    }

    @Test public void queuedResultsDuringRotationKeepThreePhotoMaximum() throws Exception {
        launch();
        File one = tempPhoto("foodlog-queue-1");
        File two = tempPhoto("foodlog-queue-2");
        File three = tempPhoto("foodlog-queue-3");
        PhotoImports imports = foodApp.photoImports();
        int revision = imports.activeRevision();
        imports.start(revision, one::getAbsolutePath);
        imports.start(revision, two::getAbsolutePath);
        imports.start(revision, three::getAbsolutePath);
        assertFalse(imports.canAccept(0));

        controller.recreate();
        idle();
        importsExecutor.runAll();
        idle();

        MainActivity recreated = controller.get();
        assertEquals(3, photos(recreated).size());
        assertNotNull(find(recreated.getWindow().getDecorView(), "3 of 3 attached"));
        assertTrue("All queued results were consumed", imports.canAccept(0));
        assertFalse("Three attached photos fill the limit", imports.canAccept(3));
        assertEquals(0, imports.pendingCount());
        assertNull(imports.takeResult());
    }

    @Test public void saveConfirmationKeepsNewImportInFlight() throws Exception {
        MealEstimate meal = new MealEstimate("photo-save", "Soup", "1 bowl", 1, 200,
                null, null, null, null, null, "");
        meal.attachSource("", java.util.List.of());
        app.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE).edit()
                .putString("saved_estimate", meal.toJson().toString()).commit();
        launch();
        File photo = tempPhoto("new-import");
        PhotoImports imports = foodApp.photoImports();
        imports.start(imports.activeRevision(), photo::getAbsolutePath);
        NutritionStore.SaveResult result = new NutritionStore.SaveResult(
                NutritionStore.SaveStatus.CONFIRMED, "record", System.currentTimeMillis(), "");
        controller.get().handleSaveOutcome(new MealSession.SaveOutcome(meal, result, false));
        importsExecutor.runAll();
        idle();
        assertTrue(photo.exists());
        assertEquals(java.util.List.of(photo.getAbsolutePath()), photos(controller.get()));
    }

    @Test public void clearingComposerDiscardsPendingImportAndDeletesAbandonedTempFile() throws Exception {
        launch();
        MainActivity activity = controller.get();
        File photo = tempPhoto("foodlog-abandoned");
        PhotoImports imports = foodApp.photoImports();
        int beforeRevision = imports.activeRevision();
        imports.start(beforeRevision, photo::getAbsolutePath);

        invoke(activity, "clearComposer", new Class<?>[0]);
        importsExecutor.runAll();
        idle();

        assertEquals(beforeRevision + 1, imports.activeRevision());
        assertFalse("Abandoned temp file from the cleared composer must be deleted", photo.exists());
        assertTrue(photos(activity).isEmpty());
        assertEquals(0, imports.pendingCount());
        assertTrue(imports.canAccept(0));
        assertNotNull(find(activity.getWindow().getDecorView(), "0 of 3 attached"));
    }

    @Test public void fourthImportIsRefusedWhileThreePhotosAreAttachedOrPending() throws Exception {
        launch();
        MainActivity activity = controller.get();
        File one = tempPhoto("foodlog-limit-1");
        File two = tempPhoto("foodlog-limit-2");
        PhotoImports imports = foodApp.photoImports();
        int revision = imports.activeRevision();
        imports.start(revision, one::getAbsolutePath);
        imports.start(revision, two::getAbsolutePath);

        Object allowed = invoke(activity, "canAddPhoto", new Class<?>[0]);
        assertEquals(true, allowed);

        File three = tempPhoto("foodlog-limit-3");
        imports.start(revision, three::getAbsolutePath);
        Object refused = invoke(activity, "canAddPhoto", new Class<?>[0]);
        assertEquals(false, refused);
        assertNotNull(findContaining(activity.getWindow().getDecorView(), "up to 3 photos"));
    }
}

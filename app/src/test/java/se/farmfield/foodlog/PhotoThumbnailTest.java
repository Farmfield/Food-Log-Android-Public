package se.farmfield.foodlog;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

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
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PhotoThumbnailTest {
    private Application app;
    private FoodLogApp foodApp;
    private TestExecutors.ManualExecutor thumbnails;
    private ActivityController<MainActivity> controller;
    private final ArrayList<File> tempFiles = new ArrayList<>();

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("food_log_chatgpt_settings", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE).edit().clear().commit();
        foodApp = (FoodLogApp) app;
        thumbnails = new TestExecutors.ManualExecutor();
        foodApp.replaceThumbnails(thumbnails);
        foodApp.replacePhotoImports(new PhotoImports(new TestExecutors.ImmediateExecutorService()));
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        for (File file : tempFiles) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        tempFiles.clear();
        foodApp.replaceThumbnails(null);
        foodApp.replacePhotoImports(null);
        app.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("food_log_chatgpt_settings", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private File jpeg(String name) throws Exception {
        File file = File.createTempFile(name, ".jpg");
        tempFiles.add(file);
        Bitmap bitmap = Bitmap.createBitmap(900, 700, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.rgb(200, 60, 30));
        Paint paint = new Paint();
        paint.setColor(Color.YELLOW);
        canvas.drawRect(100, 100, 500, 400, paint);
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out);
        }
        bitmap.recycle();
        return file;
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

    private static ImageView thumbnail(View view) {
        if (view instanceof ImageView) {
            CharSequence description = view.getContentDescription();
            if (description != null && description.toString().startsWith("Attached meal photo")) {
                return (ImageView) view;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                ImageView found = thumbnail(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Bitmap bitmapOf(ImageView view) {
        Drawable drawable = view.getDrawable();
        return drawable instanceof BitmapDrawable ? ((BitmapDrawable) drawable).getBitmap() : null;
    }

    @Test public void previewCacheReturnsCachedBitmapAndEvictsOnEvictPreview() throws Exception {
        File file = jpeg("foodlog-cache");
        assertNull(PhotoStore.cachedPreview(file.getAbsolutePath()));

        Bitmap loaded = PhotoStore.loadPreview(file.getAbsolutePath());
        assertNotNull(loaded);
        assertSame(loaded, PhotoStore.cachedPreview(file.getAbsolutePath()));
        assertSame(loaded, PhotoStore.loadPreview(file.getAbsolutePath()));

        PhotoStore.evictPreview(file.getAbsolutePath());
        assertNull(PhotoStore.cachedPreview(file.getAbsolutePath()));
    }

    @Test public void thumbnailsAreDecodedOnExecutorAndCachedThenEvictedOnRemoval() throws Exception {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        File file = jpeg("foodlog-async");
        String path = file.getAbsolutePath();

        photos(activity).add(path);
        invoke(activity, "renderPhotos", new Class<?>[0]);

        ImageView thumb = thumbnail(activity.getWindow().getDecorView());
        assertNotNull(thumb);
        assertNull("Decoding must not happen inline on the main thread", bitmapOf(thumb));
        assertNull(PhotoStore.cachedPreview(path));
        assertEquals(1, thumbnails.pending());

        thumbnails.runAll();
        idle();

        assertNotNull("Thumbnail should appear after the background decode completes", bitmapOf(thumb));
        assertNotNull(PhotoStore.cachedPreview(path));
        assertEquals(path, thumb.getTag());

        invoke(activity, "removePhoto", new Class<?>[]{int.class}, 0);
        assertNull(PhotoStore.cachedPreview(path));
        assertFalse(file.exists());
    }

    @Test public void staleDecodeResultIsNotAppliedToARemovedView() throws Exception {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity activity = controller.get();
        File file = jpeg("foodlog-stale");
        String path = file.getAbsolutePath();

        photos(activity).add(path);
        invoke(activity, "renderPhotos", new Class<?>[0]);
        ImageView oldView = thumbnail(activity.getWindow().getDecorView());
        assertNotNull(oldView);

        // The photo is gone from the composer before the decode callback runs, but the file still exists.
        photos(activity).clear();
        invoke(activity, "renderPhotos", new Class<?>[0]);
        assertNull("No thumbnail should remain after removing the photo", thumbnail(activity.getWindow().getDecorView()));

        thumbnails.runAll();
        idle();

        assertNull("Stale decode must not be applied to the removed view", bitmapOf(oldView));
        assertNull("Stale decode must not leave a stale entry for a removed path", PhotoStore.cachedPreview(path));
    }

    @Test public void staleDecodeFromDestroyedActivityIsIgnoredAndRecreatedActivityDecodesFresh() throws Exception {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity first = controller.get();
        File file = jpeg("foodlog-recreate");
        String path = file.getAbsolutePath();
        photos(first).add(path);
        invoke(first, "renderPhotos", new Class<?>[0]);
        ImageView oldView = thumbnail(first.getWindow().getDecorView());
        assertNotNull(oldView);
        assertEquals(1, thumbnails.pending());

        controller.recreate();
        idle();
        MainActivity recreated = controller.get();
        assertNotSame(first, recreated);
        assertEquals(1, photos(recreated).size());
        ImageView newView = thumbnail(recreated.getWindow().getDecorView());
        assertNotNull(newView);
        assertEquals("Recreated activity schedules its own decode", 2, thumbnails.pending());

        // Old activity task first, then the recreated activity task.
        thumbnails.runNext();
        assertNull("Destroyed activity must ignore its stale decode", bitmapOf(oldView));
        assertNull(bitmapOf(newView));

        thumbnails.runNext();
        assertNotNull(bitmapOf(newView));
        assertNotNull(PhotoStore.cachedPreview(path));
    }
}

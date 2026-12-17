package se.farmfield.foodlog;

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
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityTest {
    private ActivityController<MainActivity> controller;

    @Before public void setup() {
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_settings", 0).edit().clear().commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_chatgpt_settings", 0).edit().clear().commit();
        controller = Robolectric.buildActivity(MainActivity.class).setup();
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
    }

    @Test public void homeShowsComposerAndApprovalFlow() {
        View root = controller.get().getWindow().getDecorView();
        assertNotNull(find(root, "FOOD LOG"));
        assertNotNull(find(root, "Log a meal"));
        assertNotNull(find(root, "Estimate with ChatGPT"));
        assertNotNull(find(root, "Today"));
        assertNotNull(findContaining(root, "PHOTOS"));
        // Nothing is written before approval: the add action only exists on the draft card.
        assertNull(find(root, "Add to Health Connect"));
    }

    @Test public void bottomNavigationReachesSettingsAndBack() {
        View root = controller.get().getWindow().getDecorView();
        View settings = findByContentDescription(root, "Settings");
        assertNotNull(settings);
        settings.performClick();
        View settingsRoot = controller.get().getWindow().getDecorView();
        assertNotNull(find(settingsRoot, "Appearance"));
        assertNotNull(find(settingsRoot, "Health Connect"));
        assertNotNull(find(settingsRoot, "ChatGPT"));
        assertNotNull(find(settingsRoot, "System"));
        assertNotNull(find(settingsRoot, "Dark"));
        assertNotNull(find(settingsRoot, "About"));

        View home = findByContentDescription(settingsRoot, "Log food");
        assertNotNull(home);
        home.performClick();
        View homeRoot = controller.get().getWindow().getDecorView();
        assertNotNull(find(homeRoot, "Log a meal"));
    }

    @Test public void lateTodayCallbackAfterLeavingHomeDoesNotCrash() throws Exception {
        View root = controller.get().getWindow().getDecorView();
        View settings = findByContentDescription(root, "Settings");
        assertNotNull(settings);
        settings.performClick();

        java.lang.reflect.Method show = MainActivity.class.getDeclaredMethod(
                "showTodayMessage", String.class, String.class);
        show.setAccessible(true);
        show.invoke(controller.get(), "Unavailable", "This late callback must be ignored.");

        View settingsRoot = controller.get().getWindow().getDecorView();
        assertNotNull(find(settingsRoot, "Settings"));
    }

    @Test public void clearingAfterSaveEmptiesTheChatGptInput() throws Exception {
        MainActivity activity = controller.get();
        java.lang.reflect.Field field = MainActivity.class.getDeclaredField("descriptionInput");
        field.setAccessible(true);
        android.widget.EditText input = (android.widget.EditText) field.get(activity);
        assertNotNull(input);
        input.setText("text left over from the saved meal");

        java.lang.reflect.Method clear = MainActivity.class.getDeclaredMethod("clearComposer");
        clear.setAccessible(true);
        clear.invoke(activity);

        assertEquals("", input.getText().toString());
    }

    private TextView find(View view, String text) {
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

    private TextView findContaining(View view, String text) {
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

    private View findByContentDescription(View view, String description) {
        CharSequence value = view.getContentDescription();
        if (value != null && description.contentEquals(value)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findByContentDescription(group.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }
}

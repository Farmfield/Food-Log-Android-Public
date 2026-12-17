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
public class EstimateCardTest {
    private ActivityController<MainActivity> controller;

    private static final String ESTIMATE = "{"
            + "\"id\":\"estimate-ui-test\",\"name\":\"Chicken shawarma wrap\","
            + "\"portion\":\"1 large wrap with garlic sauce\",\"mealType\":2,\"kcal\":640,"
            + "\"carbs\":58,\"protein\":38,\"fat\":27,\"sugar\":7,\"fiber\":5,"
            + "\"assumptions\":\"Estimated restaurant portion and garlic sauce.\"}";

    @Before public void setup() {
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_settings", 0).edit()
                .clear().putString("saved_estimate", ESTIMATE).commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_chatgpt_settings", 0).edit().clear().commit();
        controller = Robolectric.buildActivity(MainActivity.class).setup();
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_settings", 0).edit().clear().commit();
    }

    @Test public void restoredEstimateIsVisibleButNotWrittenUntilApproved() {
        View root = controller.get().getWindow().getDecorView();
        assertNotNull(find(root, "Meal estimate"));
        assertNotNull(find(root, "Chicken shawarma wrap"));
        assertNotNull(find(root, "1 large wrap with garlic sauce"));
        assertNotNull(find(root, "640"));
        assertNotNull(find(root, "CARBS"));
        assertNotNull(find(root, "58 g"));
        assertNotNull(find(root, "PROTEIN"));
        assertNotNull(find(root, "38 g"));
        assertNotNull(find(root, "FAT"));
        assertNotNull(find(root, "27 g"));
        assertNotNull(find(root, "SUGAR"));
        assertNotNull(find(root, "7 g"));
        assertNotNull(find(root, "FIBER"));
        assertNotNull(find(root, "5 g"));
        assertNotNull(find(root, "Add to Health Connect"));
        assertNotNull(find(root, "Edit values"));
        assertNull(find(root, "Saved to Health Connect"));
    }

    @Test public void discardingClearsTheLocalDraft() {
        View root = controller.get().getWindow().getDecorView();
        TextView discard = find(root, "Discard estimate");
        assertNotNull(discard);
        discard.callOnClick();
        assertEquals("", new AppSettings(controller.get()).savedEstimate());
        assertNull(find(controller.get().getWindow().getDecorView(), "Meal estimate"));
    }

    @Test public void recreationKeepsThePendingDraft() {
        assertNotNull(find(controller.get().getWindow().getDecorView(), "Meal estimate"));
        controller.recreate();
        View recreated = controller.get().getWindow().getDecorView();
        assertNotNull(find(recreated, "Meal estimate"));
        assertNotNull(find(recreated, "Chicken shawarma wrap"));
        assertNotNull(find(recreated, "Add to Health Connect"));
    }

    @Test public void mealChipsAndApprovalAreDisabledWhileSaving() throws Exception {
        MainActivity activity = controller.get();
        FoodLogApp app = (FoodLogApp) RuntimeEnvironment.getApplication();
        MealSession session = app.session();
        java.lang.reflect.Field saving = MealSession.class.getDeclaredField("saving");
        saving.setAccessible(true);
        saving.setBoolean(session, true);
        try {
            java.lang.reflect.Method render = MainActivity.class.getDeclaredMethod("renderEstimateSlot");
            render.setAccessible(true);
            render.invoke(activity);

            View root = activity.getWindow().getDecorView();
            TextView lunch = find(root, "Lunch");
            assertNotNull(lunch);
            assertFalse(lunch.isEnabled());
            assertEquals(0.38f, lunch.getAlpha(), 0.01f);

            TextView adding = find(root, "Adding to Health Connect\u2026");
            assertNotNull(adding);
            assertFalse(adding.isEnabled());
        } finally {
            saving.setBoolean(session, false);
        }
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
}

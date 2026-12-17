package se.farmfield.foodlog;

import android.app.Activity;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** Multiline fields must cap their height so they scroll instead of growing. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UiInputTest {
    @Test public void multilineFieldsCapHeightAndScroll() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout page = Ui.column(activity);
        EditText field = Ui.input(activity, page, "Meal description", "", true);
        assertTrue("Multi-line input must scroll its own text", field instanceof ScrollableEditText);
        assertEquals(8, field.getMaxLines());
        assertTrue(field.isVerticalScrollBarEnabled());

        EditText single = Ui.input(activity, page, "Name", "", false);
        assertFalse(single instanceof ScrollableEditText);
        assertEquals(1, single.getMaxLines());

        activity.finish();
    }
}

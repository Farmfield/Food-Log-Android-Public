package se.farmfield.foodlog;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import se.farmfield.healthui.SharedUi;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ThemeAndSettingsUiTest {
    private Activity activity;
    private ChatGptSettings settings;

    @Before public void setup() {
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_settings", 0).edit().clear().commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_chatgpt_settings", 0).edit().clear().commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("foodlog_secure_tokens", 0).edit().clear().commit();
        SharedUi.applyTheme(true);
        Ui.refreshPalette();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        settings = new ChatGptSettings(activity);
    }

    @After public void cleanup() {
        settings.connection.close();
        activity.finish();
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_settings", 0).edit().clear().commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_chatgpt_settings", 0).edit().clear().commit();
    }

    @Test public void darkIsTheDefaultAndLightIsExplicit() {
        AppSettings prefs = new AppSettings(activity);
        assertEquals(AppSettings.THEME_DARK, prefs.theme());
        assertTrue(prefs.dark(activity));
        assertEquals(0xff090a0c, Ui.BG);
        prefs.setTheme(AppSettings.THEME_LIGHT);
        assertFalse(prefs.dark(activity));
        SharedUi.applyTheme(false);
        Ui.refreshPalette();
        assertEquals(0xfff4f5f6, Ui.BG);
        assertEquals(0xff141719, Ui.INK);
        assertEquals(0xffc94a18, Ui.ORANGE);
    }

    @Test public void chatGptSettingsStayInOneCardAndLongNotesAreFolded() {
        LinearLayout page = Ui.column(activity);
        activity.setContentView(page);
        settings.addTo(page);
        assertEquals(1, page.getChildCount());
        assertNotNull(find(page, "ChatGPT"));
        assertNotNull(find(page, "Connection, model and thinking"));
        assertNotNull(find(page, "Not connected"));
        assertNotNull(find(page, "Connect ChatGPT"));
        assertNotNull(find(page, "MODEL"));
        assertNotNull(find(page, "THINKING LEVEL"));
        assertNotNull(find(page, "Meal estimates"));
        assertNotNull(find(page, "ON DEMAND"));
        assertNull(findContaining(page, "Credentials are encrypted with Android Keystore"));
        assertNull(findContaining(page, "Automatic prefers GPT 6.1 Luna"));

        ((View) find(page, "Details").getParent()).performClick();

        assertNotNull(findContaining(page, "Credentials are encrypted with Android Keystore"));
        assertNotNull(findContaining(page, "Automatic prefers GPT 6.1 Luna"));
        assertEquals("Hide details", ((View) find(page, "Details").getParent()).getContentDescription());
        assertEquals(Ui.INK, find(page, "ChatGPT").getCurrentTextColor());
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
}

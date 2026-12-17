package se.farmfield.foodlog;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import se.farmfield.healthui.SharedUi;

/** App-wide preferences. Dark is the designed default, independent of the system theme. */
final class AppSettings {
    static final String THEME_DARK = "dark";
    static final String THEME_LIGHT = "light";
    static final String THEME_SYSTEM = "system";
    private final SharedPreferences preferences;

    AppSettings(Context context) {
        preferences = context.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE);
    }

    String theme() {
        String value = preferences.getString("theme", THEME_DARK);
        return THEME_LIGHT.equals(value) || THEME_SYSTEM.equals(value) ? value : THEME_DARK;
    }

    void setTheme(String value) {
        preferences.edit().putString("theme", value).apply();
    }

    /** A reviewed estimate survives an accidental process death until it is saved or discarded. */
    String savedEstimate() {
        return preferences.getString("saved_estimate", "");
    }

    void setSavedEstimate(String json) {
        preferences.edit().putString("saved_estimate", json).apply();
    }

    void clearSavedEstimate() {
        preferences.edit().remove("saved_estimate").apply();
    }

    boolean dark(Context context) {
        String theme = theme();
        if (THEME_LIGHT.equals(theme)) return false;
        if (THEME_DARK.equals(theme)) return true;
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    static void apply(Activity activity) {
        SharedUi.applyTheme(new AppSettings(activity).dark(activity));
        Ui.refreshPalette();
    }
}

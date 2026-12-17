package se.farmfield.foodlog;

import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;

/**
 * Health Connect privacy-policy / permission-rationale screen. Opened by
 * ACTION_SHOW_PERMISSIONS_RATIONALE and VIEW_PERMISSION_USAGE. It only explains
 * the data handling; it never requests permissions or starts estimates/sign-in.
 */
public final class PrivacyActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        setTheme(new AppSettings(this).dark(this) ? R.style.FoodLogThemeDark : R.style.FoodLogThemeLight);
        super.onCreate(state);
        AppSettings.apply(this);
        LinearLayout page = Ui.screen(this);
        Ui.header(this, page, "Privacy", "How Food Log Public handles your data.", this::finish, null);

        LinearLayout health = Ui.section(this, page, "Health Connect",
                "Nutrition read and write permissions.");
        Ui.text(this, health, "Food Log Public asks only for nutrition access.", 14, Ui.INK, true);
        Ui.gap(this, health, 6);
        Ui.text(this, health,
                "Read access shows today's nutrition records in the Today card and is used to read "
                        + "back and confirm a meal after you approve it. Write access adds one nutrition "
                        + "record for the meal you approve. Food Log Public never edits or deletes records "
                        + "written by other apps; entries it wrote can be removed from Today or in Health "
                        + "Connect.",
                13, Ui.MUTED, false);

        LinearLayout storage = Ui.section(this, page, "Local storage",
                "What stays on this phone.");
        Ui.text(this, storage,
                "The current estimate draft, save recovery journal, ChatGPT session token and app "
                        + "settings are stored in app-private storage. The ChatGPT token is encrypted with "
                        + "an Android Keystore key. Android cloud backup is disabled. Uninstalling the app "
                        + "removes its local data. There is no backend server, no analytics, no ads and no "
                        + "tracking.",
                13, Ui.MUTED, false);

        LinearLayout photos = Ui.section(this, page, "Photos",
                "Camera and library images.");
        Ui.text(this, photos,
                "Attached meal photos are rotated, downscaled and saved in the app's private cache on "
                        + "this phone; files older than two days are cleaned up. A photo leaves the phone "
                        + "only when you tap Estimate, as part of the ChatGPT request. Photos are never "
                        + "sent anywhere else.",
                13, Ui.MUTED, false);

        LinearLayout chatGpt = Ui.section(this, page, "ChatGPT",
                "Optional estimates and what is transmitted.");
        Ui.text(this, chatGpt,
                "Tapping Estimate sends the meal description and attached photos to OpenAI using "
                        + "your own account. Signing in, testing the connection and loading models also "
                        + "contact OpenAI. Today history and Health Connect records are never sent. "
                        + "There is no background ChatGPT work. ChatGPT estimates are drafts and reach "
                        + "Health Connect only after you approve them. The integration is unofficial and "
                        + "not affiliated with or endorsed by OpenAI.",
                13, Ui.MUTED, false);

        LinearLayout deletion = Ui.section(this, page, "Deleting data",
                "Removing meals, drafts and the ChatGPT session.");
        Ui.text(this, deletion,
                "Remove a meal written by Food Log Public with Remove on the Today card or in Health "
                        + "Connect; other apps keep their own copies. Discard an estimate to clear the "
                        + "local draft. Disconnect ChatGPT in Settings to delete the saved session and "
                        + "tokens from this phone. Uninstalling the app removes all local preferences, "
                        + "drafts and cached photos.",
                13, Ui.MUTED, false);
        Ui.gap(this, deletion, 8);
        Ui.note(this, page,
                "Viewing this page does not request permissions, start an estimate or contact ChatGPT.",
                false);
        Ui.footer(this, page);
    }
}

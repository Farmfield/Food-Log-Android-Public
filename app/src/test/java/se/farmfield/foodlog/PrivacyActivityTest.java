package se.farmfield.foodlog;

import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PrivacyActivityTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private ActivityController<PrivacyActivity> first;
    private ActivityController<PrivacyActivity> second;

    @After public void cleanup() {
        if (first != null) first.pause().stop().destroy();
        if (second != null) second.pause().stop().destroy();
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

    private void assertPrivacyPolicyShown(PrivacyActivity activity) {
        View root = activity.getWindow().getDecorView();
        assertNotNull(find(root, "PRIVACY"));
        assertNotNull(find(root, "Health Connect"));
        assertNotNull(findContaining(root, "Read access"));
        assertNotNull(findContaining(root, "Write access"));
        assertNotNull(find(root, "Local storage"));
        assertNotNull(findContaining(root, "app-private storage"));
        assertNotNull(find(root, "Photos"));
        assertNotNull(findContaining(root, "photo leaves the phone"));
        assertNotNull(find(root, "ChatGPT"));
        assertNotNull(findContaining(root, "meal description and attached photos to OpenAI"));
        assertNotNull(find(root, "Deleting data"));
        assertNotNull(findContaining(root, "Disconnect ChatGPT in Settings"));
        assertNotNull(findContaining(root, "does not request permissions, start an estimate or contact ChatGPT"));

        ShadowActivity shadow = Shadows.shadowOf(activity);
        assertNull("Privacy screen must not request permissions", shadow.getLastRequestedPermission());
        assertNull("Privacy screen must not start other activities", shadow.getNextStartedActivity());
        assertNull("Privacy screen must not show dialogs", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
    }

    @Test public void privacyRationaleActionResolvesToDedicatedScreenNotMain() {
        PackageManager pm = app.getPackageManager();
        Intent rationale = new Intent("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE")
                .setPackage(app.getPackageName());
        ResolveInfo resolved = pm.resolveActivity(rationale, PackageManager.MATCH_DEFAULT_ONLY);
        assertNotNull("ACTION_SHOW_PERMISSIONS_RATIONALE must be handled", resolved);
        assertEquals(PrivacyActivity.class.getName(), resolved.activityInfo.name);
        assertNotEquals(MainActivity.class.getName(), resolved.activityInfo.name);
    }

    @Test public void permissionUsageAliasResolvesToPrivacyActivity() {
        PackageManager pm = app.getPackageManager();
        Intent usage = new Intent("android.intent.action.VIEW_PERMISSION_USAGE")
                .addCategory("android.intent.category.HEALTH_PERMISSIONS")
                .setPackage(app.getPackageName());
        ResolveInfo resolved = pm.resolveActivity(usage, PackageManager.MATCH_DEFAULT_ONLY);
        assertNotNull("VIEW_PERMISSION_USAGE alias must be present", resolved);
        String target = resolved.activityInfo.targetActivity != null
                ? resolved.activityInfo.targetActivity : resolved.activityInfo.name;
        assertEquals(PrivacyActivity.class.getName(), target);
        assertNotEquals(MainActivity.class.getName(), target);
        if (resolved.activityInfo.name.endsWith("PermissionUsageActivity")) {
            assertEquals("android.permission.START_VIEW_PERMISSION_USAGE", resolved.activityInfo.permission);
        }
    }

    @Test public void normalLauncherStillOpensMainActivity() {
        PackageManager pm = app.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(app.getPackageName());
        ResolveInfo resolved = pm.resolveActivity(launcher, 0);
        assertNotNull("Launcher entry must remain", resolved);
        assertEquals(MainActivity.class.getName(), resolved.activityInfo.name);
    }

    @Test public void rationaleIntentShowsPrivacyPolicyImmediatelyWithoutSideEffects() {
        first = Robolectric.buildActivity(PrivacyActivity.class,
                new Intent("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE")).setup();
        assertPrivacyPolicyShown(first.get());
        assertFalse(first.get().isFinishing());
        assertEquals("", app.getSharedPreferences("food_log_settings", 0).getString("saved_estimate", ""));
    }

    @Test public void permissionUsageIntentShowsPrivacyPolicyImmediatelyWithoutSideEffects() {
        Intent usage = new Intent("android.intent.action.VIEW_PERMISSION_USAGE")
                .addCategory("android.intent.category.HEALTH_PERMISSIONS");
        second = Robolectric.buildActivity(PrivacyActivity.class, usage).setup();
        assertPrivacyPolicyShown(second.get());
        assertFalse(second.get().isFinishing());
        assertFalse(((FoodLogApp) app).chatGptOperations().isBusy());
    }
}

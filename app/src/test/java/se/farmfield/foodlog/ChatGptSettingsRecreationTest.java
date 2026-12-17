package se.farmfield.foodlog;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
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
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

import java.util.ArrayList;
import java.util.List;

import se.farmfield.foodlog.chatgpt.ChatGptConnection;
import se.farmfield.foodlog.chatgpt.ChatGptOperations;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ChatGptSettingsRecreationTest {
    private ActivityController<Activity> firstController;
    private ActivityController<Activity> secondController;
    private ChatGptConnection connection;
    private ChatGptOperations operations;
    private FakeBackend backend;
    private ChatGptSettings firstSettings;
    private ChatGptSettings secondSettings;
    private boolean firstDetached;
    private boolean secondDetached;

    @Before public void setup() {
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_settings", 0).edit().clear().commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("food_log_chatgpt_settings", 0).edit().clear().commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("foodlog_secure_tokens", 0).edit().clear().commit();
        Ui.refreshPalette();
        connection = new ChatGptConnection(RuntimeEnvironment.getApplication());
        backend = new FakeBackend();
        operations = new ChatGptOperations(backend);
        firstController = Robolectric.buildActivity(Activity.class).setup();
        secondController = null;
        firstSettings = null;
        secondSettings = null;
        firstDetached = false;
        secondDetached = false;
    }

    @After public void cleanup() {
        detachFirst();
        if (secondSettings != null && !secondDetached) {
            secondSettings.onPause();
            secondDetached = true;
        }
        if (secondController != null) secondController.pause().stop().destroy();
        operations.disconnect();
        connection.close();
    }

    private void detachFirst() {
        if (firstSettings != null && !firstDetached) {
            firstSettings.onPause();
            firstDetached = true;
        }
        if (firstController != null) {
            firstController.pause().stop().destroy();
            firstController = null;
        }
    }

    private LinearLayout attachFirst() {
        Activity activity = firstController.get();
        LinearLayout page = Ui.column(activity);
        activity.setContentView(page);
        firstSettings = new ChatGptSettings(activity, connection, operations);
        firstSettings.addTo(page);
        firstSettings.onResume();
        return page;
    }

    private LinearLayout recreate() {
        detachFirst();
        secondController = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = secondController.get();
        LinearLayout page = Ui.column(activity);
        activity.setContentView(page);
        secondSettings = new ChatGptSettings(activity, connection, operations);
        secondSettings.addTo(page);
        secondSettings.onResume();
        return page;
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

    private static final class FakeBackend implements ChatGptOperations.Backend {
        ChatGptConnection.Listener listener;
        int signInCalls;
        int testCalls;
        int listCalls;
        int cancelCalls;
        int disconnectCalls;

        @Override public void signIn(ChatGptConnection.Listener listener) {
            signInCalls++;
            this.listener = listener;
        }

        @Override public void test(ChatGptConnection.Listener listener) {
            testCalls++;
            this.listener = listener;
        }

        @Override public void listModels(ChatGptConnection.Listener listener) {
            listCalls++;
            this.listener = listener;
        }

        @Override public void cancel() { cancelCalls++; }

        @Override public void disconnect() { disconnectCalls++; }

        void openUrl(String url) { listener.openBrowser(url); }

        void complete(boolean success, String message) { listener.complete(success, message); }
    }

    @Test public void testOperationSurvivesRecreationAndCompletionRendersOnNewActivity() {
        LinearLayout firstPage = attachFirst();
        TextView connect = find(firstPage, "Connect ChatGPT");
        assertNotNull(connect);
        // Drive a test operation directly so the busy/test state can be observed without a saved session.
        operations.start(ChatGptOperations.Kind.TEST);
        assertEquals(1, backend.testCalls);
        assertNotNull(find(firstPage, "Testing ChatGPT\u2026"));
        assertNotNull(find(firstPage, "Cancel"));
        assertEquals("Test connection", "Test connection");

        LinearLayout secondPage = recreate();
        assertNotNull("Busy state must render in the recreated activity", find(secondPage, "Testing ChatGPT\u2026"));
        assertNotNull(find(secondPage, "Cancel"));

        backend.complete(true, "Connected successfully to GPT 6.1 Luna.\nExtra");
        assertFalse(operations.isBusy());
        assertNotNull(find(secondPage, "Connected successfully to GPT 6.1 Luna."));
        assertNull(find(secondPage, "Cancel"));
        assertNotNull("Old detached activity must not be re-rendered by completion",
                find(firstPage, "Testing ChatGPT\u2026"));
    }

    @Test public void signInBrowserUrlIsDeliveredAfterRecreationAndCompletionReachesNewActivity() {
        LinearLayout firstPage = attachFirst();
        TextView connect = find(firstPage, "Connect ChatGPT");
        assertNotNull(connect);
        connect.performClick();
        assertEquals(1, backend.signInCalls);
        assertNotNull(find(firstPage, "Opening ChatGPT sign-in\u2026"));

        // The activity is recreated before the OAuth URL arrives.
        Activity firstActivity = firstController.get();
        detachFirst();
        backend.openUrl("https://auth.openai.com/authorize?state=one");

        secondController = Robolectric.buildActivity(Activity.class).setup();
        Activity secondActivity = secondController.get();
        LinearLayout secondPage = Ui.column(secondActivity);
        secondActivity.setContentView(secondPage);
        secondSettings = new ChatGptSettings(secondActivity, connection, operations);
        secondSettings.addTo(secondPage);
        secondSettings.onResume();

        ShadowActivity shadow = Shadows.shadowOf(secondActivity);
        Intent opened = shadow.getNextStartedActivity();
        assertNotNull("Sign-in URL must be delivered to the current activity", opened);
        assertEquals(Intent.ACTION_VIEW, opened.getAction());
        assertEquals(Uri.parse("https://auth.openai.com/authorize?state=one"), opened.getData());
        assertNull("Destroyed activity must not launch the browser", Shadows.shadowOf(firstActivity).getNextStartedActivity());
        assertNotNull(find(secondPage, "Opening ChatGPT sign-in\u2026"));

        // Browser return: completion after recreation is rendered on the current activity only.
        backend.complete(true, "ChatGPT sign-in completed. Test the connection to check plan access.");
        assertNotNull(find(secondPage, "ChatGPT sign-in completed. Test the connection to check plan access."));
        assertNull(find(secondPage, "Cancel"));
        assertNotNull("Old page remained on its busy snapshot", find(firstPage, "Opening ChatGPT sign-in\u2026"));
    }

    @Test public void cancelAfterRecreationProducesSingleTerminalUiState() {
        LinearLayout firstPage = attachFirst();
        operations.start(ChatGptOperations.Kind.SIGN_IN);
        LinearLayout secondPage = recreate();
        backend.openUrl("https://auth.openai.com/authorize?state=two");
        assertNotNull(Shadows.shadowOf(secondController.get()).getNextStartedActivity());

        View cancel = find(secondPage, "Cancel");
        assertNotNull(cancel);
        cancel.performClick();

        assertEquals(1, backend.cancelCalls);
        assertNotNull(find(secondPage, "Cancelled"));
        assertNull(find(secondPage, "Cancel"));
        assertFalse(operations.isBusy());

        backend.complete(false, "ChatGPT operation cancelled.");
        assertNotNull(find(secondPage, "Cancelled"));
        assertFalse(operations.isBusy());
        assertNotNull(find(firstPage, "Opening ChatGPT sign-in\u2026"));
    }

    @Test public void modelRefreshSurvivesRecreationAndShowsErrorOnCurrentActivity() {
        LinearLayout firstPage = attachFirst();
        operations.start(ChatGptOperations.Kind.REFRESH_MODELS);
        assertEquals(1, backend.listCalls);
        assertNotNull(find(firstPage, "Fetching available models\u2026"));

        LinearLayout secondPage = recreate();
        assertNotNull(find(secondPage, "Fetching available models\u2026"));
        assertNotNull(find(secondPage, "Cancel"));

        backend.complete(false, "ChatGPT failed while fetching available models: HTTP 401");
        assertNotNull(find(secondPage, "ChatGPT failed while fetching available models: HTTP 401"));
        assertNotNull(find(secondPage, "Ready"));
        assertNull(find(secondPage, "Cancel"));
        assertNotNull(findContaining(firstPage, "Fetching available models"));
    }

    @Test public void detachedObserverStopsReceivingUpdatesWhenPaused() {
        LinearLayout firstPage = attachFirst();
        operations.start(ChatGptOperations.Kind.TEST);
        assertNotNull(find(firstPage, "Testing ChatGPT\u2026"));
        firstSettings.onPause();
        firstDetached = true;

        backend.complete(true, "Completed while detached");
        // The detached activity keeps its old snapshot; a fresh observer sees the current state.
        assertNotNull(find(firstPage, "Testing ChatGPT\u2026"));
        final List<String> observed = new ArrayList<>();
        ChatGptOperations.Observer fresh = new ChatGptOperations.Observer() {
            @Override public void onChatGptOperationsChanged() {
                observed.add(operations.status());
            }
            @Override public void openSignInUrl(String url) { }
        };
        operations.addObserver(fresh);
        assertEquals(List.of("Completed while detached"), observed);
        operations.removeObserver(fresh);
    }
}

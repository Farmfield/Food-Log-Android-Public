package se.farmfield.foodlog;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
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

import se.farmfield.foodlog.chatgpt.ChatGptConnection;
import se.farmfield.foodlog.chatgpt.ChatGptOperations;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityChatGptLifecycleTest {
    private Application app;
    private ActivityController<MainActivity> controller;
    private FakeBackend backend;
    private ChatGptOperations operations;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        SharedPreferences settings = app.getSharedPreferences("food_log_settings", 0);
        SharedPreferences chatSettings = app.getSharedPreferences("food_log_chatgpt_settings", 0);
        SharedPreferences tokens = app.getSharedPreferences("foodlog_secure_tokens", 0);
        SharedPreferences journal = app.getSharedPreferences("food_log_health_journal", 0);
        settings.edit().clear().commit();
        chatSettings.edit().clear().commit();
        tokens.edit().clear().commit();
        journal.edit().clear().commit();
        backend = new FakeBackend();
        operations = new ChatGptOperations(backend);
        ((FoodLogApp) app).replaceChatGptOperations(operations);
        controller = Robolectric.buildActivity(MainActivity.class).setup();
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        operations.disconnect();
        ((FoodLogApp) app).replaceChatGptOperations(null);
        app.getSharedPreferences("food_log_settings", 0).edit().clear().commit();
        app.getSharedPreferences("food_log_chatgpt_settings", 0).edit().clear().commit();
        app.getSharedPreferences("foodlog_secure_tokens", 0).edit().clear().commit();
        app.getSharedPreferences("food_log_health_journal", 0).edit().clear().commit();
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

    private static View findByContentDescription(View view, String description) {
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

    private void openSettings() {
        View settings = findByContentDescription(controller.get().getWindow().getDecorView(), "Settings");
        assertNotNull(settings);
        settings.performClick();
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

    @Test public void signInFlowSurvivesActivityRecreationAndCancelIsSingleTerminalResult() {
        openSettings();
        MainActivity first = controller.get();
        TextView connect = find(first.getWindow().getDecorView(), "Connect ChatGPT");
        assertNotNull(connect);
        connect.performClick();

        assertEquals(1, backend.signInCalls);
        assertTrue(operations.isBusy());
        assertNotNull(find(first.getWindow().getDecorView(), "Opening ChatGPT sign-in\u2026"));
        assertNotNull(find(first.getWindow().getDecorView(), "Cancel"));

        controller.recreate();
        MainActivity recreated = controller.get();
        assertNotSame(first, recreated);
        assertNotNull(find(recreated.getWindow().getDecorView(), "Appearance"));
        assertNotNull("The Settings tab is restored with the running operation",
                find(recreated.getWindow().getDecorView(), "Opening ChatGPT sign-in\u2026"));
        assertNotNull(find(recreated.getWindow().getDecorView(), "Cancel"));
        assertNotNull("Old activity kept its detached snapshot",
                find(first.getWindow().getDecorView(), "Opening ChatGPT sign-in\u2026"));

        backend.openUrl("https://auth.openai.com/authorize?state=activity");
        Intent browser = Shadows.shadowOf(recreated).getNextStartedActivity();
        assertNotNull("Current activity must open the sign-in URL", browser);
        assertEquals(Intent.ACTION_VIEW, browser.getAction());
        assertEquals(Uri.parse("https://auth.openai.com/authorize?state=activity"), browser.getData());

        backend.complete(true, "ChatGPT sign-in completed.\nTest the connection to check plan access.");
        assertFalse(operations.isBusy());
        assertNotNull(find(recreated.getWindow().getDecorView(), "ChatGPT sign-in completed."));
        assertNull(find(recreated.getWindow().getDecorView(), "Cancel"));

        // A second sign-in started after recreation can be cancelled from the current UI.
        find(recreated.getWindow().getDecorView(), "Connect ChatGPT").performClick();
        assertTrue(operations.isBusy());
        find(recreated.getWindow().getDecorView(), "Cancel").performClick();
        assertEquals(1, backend.cancelCalls);
        assertFalse(operations.isBusy());
        assertNotNull(find(recreated.getWindow().getDecorView(), "Cancelled"));
        assertNull(find(recreated.getWindow().getDecorView(), "Cancel"));

        // A late completion from the cancelled operation must not replace the terminal cancelled state.
        backend.complete(false, "ChatGPT operation cancelled.");
        assertNotNull(find(recreated.getWindow().getDecorView(), "Cancelled"));
        assertFalse(operations.isBusy());
    }

    @Test public void modelRefreshStartedFromSettingsSurvivesRecreation() {
        openSettings();
        // Start a refresh through the app-scoped operations (the refresh button is gated by a saved session).
        operations.start(ChatGptOperations.Kind.REFRESH_MODELS);
        assertEquals(1, backend.listCalls);
        assertNotNull(find(controller.get().getWindow().getDecorView(), "Fetching available models\u2026"));

        controller.recreate();
        MainActivity recreated = controller.get();
        assertNotNull(find(recreated.getWindow().getDecorView(), "Fetching available models\u2026"));

        backend.complete(false, "ChatGPT failed while fetching available models: HTTP 401");
        assertNotNull(find(recreated.getWindow().getDecorView(), "ChatGPT failed while fetching available models: HTTP 401"));
        assertNull(find(recreated.getWindow().getDecorView(), "Cancel"));
    }
}

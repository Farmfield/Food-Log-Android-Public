package se.farmfield.foodlog.chatgpt;

import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ChatGptCancellationTest {
    @Test public void cancelNotifiesThePendingListenerAndClearsBusyState() {
        ChatGptConnection connection = new ChatGptConnection(RuntimeEnvironment.getApplication());
        AtomicReference<String> message = new AtomicReference<>();
        AtomicBoolean success = new AtomicBoolean(true);
        connection.signIn(new ChatGptConnection.Listener() {
            public void openBrowser(String url) { }
            public void complete(boolean ok, String result) {
                success.set(ok);
                message.set(result);
            }
        });

        connection.cancelOperation();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertNotNull(message.get());
        assertFalse(success.get());
        assertTrue(message.get().toLowerCase().contains("cancel"));

        // A second cancellation must not deliver another completion.
        message.set(null);
        connection.cancelOperation();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(message.get());
        connection.close();
    }

    @Test public void promptAboveTheDescriptionLimitIsNotRejectedSynchronously() {
        ChatGptConnection connection = new ChatGptConnection(RuntimeEnvironment.getApplication());
        AtomicReference<String> immediate = new AtomicReference<>();
        connection.generate("x".repeat(5000), new ChatGptConnection.Listener() {
            public void openBrowser(String url) { }
            public void complete(boolean ok, String result) { immediate.set(result); }
        });
        assertNull("A long description plus instructions must reach the session check", immediate.get());
        connection.close();
    }
}

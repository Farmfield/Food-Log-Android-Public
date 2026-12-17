package se.farmfield.foodlog.chatgpt;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ChatGptOperationsTest {
    private static final class FakeBackend implements ChatGptOperations.Backend {
        ChatGptConnection.Listener listener;
        String started;
        int signInCalls;
        int testCalls;
        int listCalls;
        int cancelCalls;
        int disconnectCalls;
        boolean completeOnCancel;
        boolean throwOnTest;

        @Override public void signIn(ChatGptConnection.Listener listener) {
            signInCalls++;
            started = "SIGN_IN";
            this.listener = listener;
        }

        @Override public void test(ChatGptConnection.Listener listener) {
            testCalls++;
            started = "TEST";
            if (throwOnTest) throw new IllegalStateException("backend exploded");
            this.listener = listener;
        }

        @Override public void listModels(ChatGptConnection.Listener listener) {
            listCalls++;
            started = "REFRESH_MODELS";
            this.listener = listener;
        }

        @Override public void cancel() {
            cancelCalls++;
            if (completeOnCancel && listener != null) {
                // Mirrors ChatGptConnection delivering its cancellation callback asynchronously.
                listener.complete(false, "ChatGPT operation cancelled.");
            }
        }

        @Override public void disconnect() {
            disconnectCalls++;
            if (listener != null) listener.complete(false, "ChatGPT operation cancelled.");
        }

        void openUrl(String url) { listener.openBrowser(url); }

        void complete(boolean success, String message) { listener.complete(success, message); }
    }

    private static final class RecordingObserver implements ChatGptOperations.Observer {
        final ChatGptOperations operations;
        final List<ChatGptOperations.Kind> kinds = new ArrayList<>();
        final List<Boolean> busy = new ArrayList<>();
        final List<String> statuses = new ArrayList<>();
        final List<String> urls = new ArrayList<>();
        boolean failOpen;
        String capturedErrorOnFailure;

        RecordingObserver(ChatGptOperations operations) {
            this.operations = operations;
        }

        @Override public void onChatGptOperationsChanged() {
            kinds.add(operations.kind());
            busy.add(operations.isBusy());
            statuses.add(operations.status());
        }

        @Override public void openSignInUrl(String url) {
            urls.add(url);
            if (failOpen) {
                operations.signInPageFailed();
                capturedErrorOnFailure = operations.error();
            }
        }

        void reset() {
            kinds.clear();
            busy.clear();
            statuses.clear();
            urls.clear();
        }

        long idleNotifications() {
            long count = 0;
            for (Boolean value : busy) if (!value) count++;
            return count;
        }

        long terminalNotifications() {
            long count = 0;
            for (int i = 0; i < kinds.size(); i++) {
                if (kinds.get(i) == ChatGptOperations.Kind.NONE) count++;
            }
            return count;
        }
    }

    @Test public void testOperationSurvivesObserverRecreationAndCompletesOnCurrentObserver() {
        FakeBackend backend = new FakeBackend();
        ChatGptOperations operations = new ChatGptOperations(backend);
        RecordingObserver first = new RecordingObserver(operations);
        operations.addObserver(first);
        first.reset();

        assertTrue(operations.start(ChatGptOperations.Kind.TEST));
        assertTrue(operations.isBusy());
        assertEquals(ChatGptOperations.Kind.TEST, operations.kind());
        assertEquals("Testing ChatGPT\u2026", operations.status());
        assertFalse("A second operation is refused while one is running",
                operations.start(ChatGptOperations.Kind.SIGN_IN));
        assertEquals(1, backend.testCalls);

        operations.removeObserver(first);
        RecordingObserver second = new RecordingObserver(operations);
        operations.addObserver(second);
        assertEquals("Current operation state is rendered on attach", "Testing ChatGPT\u2026", second.statuses.get(0));
        assertEquals(Boolean.TRUE, second.busy.get(0));

        backend.complete(true, "Connected successfully to GPT 6.1 Luna.\nExtra detail");
        assertFalse(operations.isBusy());
        assertEquals(ChatGptOperations.Kind.NONE, operations.kind());
        assertEquals("Connected successfully to GPT 6.1 Luna.", operations.status());
        assertNull(operations.error());
        assertTrue(second.statuses.contains("Connected successfully to GPT 6.1 Luna."));
        assertEquals("Detached observer must not receive completion updates", 1, first.statuses.size());
        assertFalse(first.statuses.contains("Connected successfully to GPT 6.1 Luna."));

        // A late duplicate completion from the old listener is ignored.
        backend.complete(false, "late duplicate");
        assertNull(operations.error());
        assertEquals("Connected successfully to GPT 6.1 Luna.", operations.status());
    }

    @Test public void cancelYieldsExactlyOneTerminalResultAndIgnoresLateCompletion() {
        FakeBackend backend = new FakeBackend();
        backend.completeOnCancel = true;
        ChatGptOperations operations = new ChatGptOperations(backend);
        RecordingObserver observer = new RecordingObserver(operations);
        operations.addObserver(observer);
        observer.reset();

        operations.start(ChatGptOperations.Kind.SIGN_IN);
        assertEquals(ChatGptOperations.Kind.SIGN_IN, operations.kind());
        operations.cancel();

        assertFalse(operations.isBusy());
        assertEquals(ChatGptOperations.Kind.NONE, operations.kind());
        assertEquals("Cancelled", operations.status());
        assertNull(operations.error());
        assertEquals(1, backend.cancelCalls);
        assertEquals("Only start and the single cancel notification are delivered", 2, observer.statuses.size());
        assertEquals("Cancelled", observer.statuses.get(1));
        assertEquals(1, observer.terminalNotifications());

        // Duplicate cancel and any late callback from the backend must not create another terminal result.
        operations.cancel();
        backend.complete(false, "ChatGPT operation cancelled.");
        assertEquals(1, backend.cancelCalls);
        assertEquals(2, observer.statuses.size());
        assertEquals(1, observer.terminalNotifications());
        assertEquals("Cancelled", operations.status());
    }

    @Test public void signInUrlIsDeliveredWhenAnObserverAttachesLater() {
        FakeBackend backend = new FakeBackend();
        ChatGptOperations operations = new ChatGptOperations(backend);

        assertTrue(operations.start(ChatGptOperations.Kind.SIGN_IN));
        backend.openUrl("https://auth.openai.com/authorize?state=abc");
        RecordingObserver first = new RecordingObserver(operations);
        operations.addObserver(first);

        assertEquals(List.of("https://auth.openai.com/authorize?state=abc"), first.urls);
        assertTrue(first.statuses.contains("Opening ChatGPT sign-in\u2026"));

        backend.complete(true, "ChatGPT sign-in completed. Test the connection to check plan access.");
        assertFalse(operations.isBusy());
        assertEquals("ChatGPT sign-in completed. Test the connection to check plan access.", operations.status());
        assertNull(operations.error());
        assertTrue(first.urls.contains("https://auth.openai.com/authorize?state=abc"));
    }

    @Test public void signInUrlFailingToOpenCancelsOnceAndIgnoresLateCompletion() {
        FakeBackend backend = new FakeBackend();
        ChatGptOperations operations = new ChatGptOperations(backend);
        RecordingObserver observer = new RecordingObserver(operations);
        observer.failOpen = true;
        operations.addObserver(observer);
        observer.reset();

        operations.start(ChatGptOperations.Kind.SIGN_IN);
        backend.openUrl("https://auth.openai.com/authorize?state=abc");

        assertFalse(operations.isBusy());
        assertEquals(ChatGptOperations.Kind.NONE, operations.kind());
        assertEquals("Could not open the sign-in page.", observer.capturedErrorOnFailure);
        assertEquals("Ready", operations.status());
        assertEquals(1, backend.cancelCalls);
        assertEquals(List.of("https://auth.openai.com/authorize?state=abc"), observer.urls);
        assertEquals(1, observer.terminalNotifications());

        backend.complete(false, "late");
        assertEquals("Could not open the sign-in page.", operations.error());
        assertEquals(1, observer.terminalNotifications());
    }

    @Test public void modelRefreshKeepsErrorForPickerAndReportsSuccessStatus() {
        FakeBackend backend = new FakeBackend();
        ChatGptOperations operations = new ChatGptOperations(backend);
        RecordingObserver observer = new RecordingObserver(operations);
        operations.addObserver(observer);
        observer.reset();

        assertTrue(operations.start(ChatGptOperations.Kind.REFRESH_MODELS));
        assertEquals(ChatGptOperations.Kind.REFRESH_MODELS, operations.kind());
        assertEquals("Fetching available models\u2026", operations.status());
        assertEquals(1, backend.listCalls);
        backend.complete(false, "ChatGPT failed while fetching available models: HTTP 401");

        assertFalse(operations.isBusy());
        assertEquals(ChatGptOperations.Kind.NONE, operations.kind());
        assertEquals("Ready", operations.status());
        assertEquals("ChatGPT failed while fetching available models: HTTP 401", operations.error());

        assertTrue(operations.start(ChatGptOperations.Kind.REFRESH_MODELS));
        assertNull("Starting again clears the previous error", operations.error());
        backend.complete(true, "Available ChatGPT models:\ngpt-6.1-luna");
        assertNull(operations.error());
        assertEquals("Available ChatGPT models:", operations.status());
        assertTrue(observer.statuses.contains("Fetching available models\u2026"));
    }

    @Test public void disconnectClearsBusyStateAndIgnoresDelayedCallbacks() {
        FakeBackend backend = new FakeBackend();
        ChatGptOperations operations = new ChatGptOperations(backend);
        RecordingObserver observer = new RecordingObserver(operations);
        operations.addObserver(observer);
        observer.reset();

        operations.start(ChatGptOperations.Kind.TEST);
        operations.disconnect();

        assertFalse(operations.isBusy());
        assertEquals(ChatGptOperations.Kind.NONE, operations.kind());
        assertEquals(1, backend.disconnectCalls);
        assertEquals("ChatGPT session removed from this device.", operations.status());
        assertNull(operations.error());

        backend.complete(false, "ChatGPT operation cancelled.");
        assertEquals("ChatGPT session removed from this device.", operations.status());
        assertNull(operations.error());
        assertEquals(1, observer.terminalNotifications());
    }

    @Test public void backendStartFailureReturnsToIdleWithError() {
        FakeBackend backend = new FakeBackend();
        backend.throwOnTest = true;
        ChatGptOperations operations = new ChatGptOperations(backend);
        RecordingObserver observer = new RecordingObserver(operations);
        operations.addObserver(observer);
        observer.reset();

        assertTrue(operations.start(ChatGptOperations.Kind.TEST));
        assertFalse(operations.isBusy());
        assertEquals(ChatGptOperations.Kind.NONE, operations.kind());
        assertEquals("ChatGPT operation failed to start.", operations.error());
        assertEquals("Ready", operations.status());
        assertEquals(1, observer.terminalNotifications());
    }
}

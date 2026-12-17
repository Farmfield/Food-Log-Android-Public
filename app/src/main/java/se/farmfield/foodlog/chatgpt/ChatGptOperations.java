package se.farmfield.foodlog.chatgpt;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * App-scoped ChatGPT settings operation state. Sign-in, connection tests and model
 * list refreshes survive activity recreation. Observers (the settings card) attach
 * and detach with the activity lifecycle and always read the current operation.
 */
public final class ChatGptOperations {
    public enum Kind { NONE, SIGN_IN, TEST, REFRESH_MODELS }

    public interface Backend {
        void signIn(ChatGptConnection.Listener listener);
        void test(ChatGptConnection.Listener listener);
        void listModels(ChatGptConnection.Listener listener);
        void cancel();
        void disconnect();
    }

    public interface Observer {
        void onChatGptOperationsChanged();
        void openSignInUrl(String url);
    }

    public static Backend backend(ChatGptConnection connection) {
        return new Backend() {
            @Override public void signIn(ChatGptConnection.Listener listener) { connection.signIn(listener); }
            @Override public void test(ChatGptConnection.Listener listener) { connection.test(listener); }
            @Override public void listModels(ChatGptConnection.Listener listener) { connection.listModels(listener); }
            @Override public void cancel() { connection.cancelOperation(); }
            @Override public void disconnect() { connection.disconnect(); }
        };
    }

    private final Backend backend;
    private final CopyOnWriteArrayList<Observer> observers = new CopyOnWriteArrayList<>();
    private Kind kind = Kind.NONE;
    private String status = "Ready";
    private String error;
    private int seq;
    private String pendingUrl;

    public ChatGptOperations(Backend backend) {
        this.backend = backend;
    }

    public boolean isBusy() { return kind != Kind.NONE; }
    public Kind kind() { return kind; }
    public String status() { return status; }
    public String error() { return error; }

    public void addObserver(Observer observer) {
        if (observer == null) return;
        if (!observers.contains(observer)) observers.add(observer);
        if (pendingUrl != null && kind == Kind.SIGN_IN) {
            String url = pendingUrl;
            pendingUrl = null;
            observer.openSignInUrl(url);
        }
        observer.onChatGptOperationsChanged();
    }

    public void removeObserver(Observer observer) {
        observers.remove(observer);
    }

    private void notifyChanged() {
        for (Observer observer : observers) observer.onChatGptOperationsChanged();
    }

    private static String statusFor(Kind kind) {
        return switch (kind) {
            case SIGN_IN -> "Opening ChatGPT sign-in\u2026";
            case TEST -> "Testing ChatGPT\u2026";
            case REFRESH_MODELS -> "Fetching available models\u2026";
            default -> "Ready";
        };
    }

    /** Starts a settings operation. Returns false when another operation is already running. */
    public boolean start(Kind operation) {
        if (operation == null || operation == Kind.NONE || isBusy()) return false;
        final int op = ++seq;
        kind = operation;
        error = null;
        pendingUrl = null;
        status = statusFor(operation);
        notifyChanged();
        ChatGptConnection.Listener listener = new ChatGptConnection.Listener() {
            @Override public void openBrowser(String url) {
                if (op != seq || kind != Kind.SIGN_IN) return;
                deliverUrl(url);
            }
            @Override public void complete(boolean success, String message) {
                if (op != seq || kind == Kind.NONE) return;
                seq++;
                kind = Kind.NONE;
                pendingUrl = null;
                if (success) {
                    error = null;
                    status = firstLine(message, "Ready");
                } else {
                    error = message;
                    status = "Ready";
                }
                notifyChanged();
            }
        };
        try {
            switch (operation) {
                case SIGN_IN -> backend.signIn(listener);
                case TEST -> backend.test(listener);
                case REFRESH_MODELS -> backend.listModels(listener);
                default -> { }
            }
        } catch (RuntimeException failure) {
            if (op == seq && kind != Kind.NONE) {
                seq++;
                kind = Kind.NONE;
                pendingUrl = null;
                error = "ChatGPT operation failed to start.";
                status = "Ready";
                notifyChanged();
            }
        }
        return true;
    }

    private void deliverUrl(String url) {
        if (url == null || url.isEmpty()) return;
        if (observers.isEmpty()) {
            // No activity is attached right now; deliver when the next one resumes.
            pendingUrl = url;
            return;
        }
        pendingUrl = null;
        for (Observer observer : observers) observer.openSignInUrl(url);
    }

    /** Cancels the running operation exactly once and produces its single terminal result. */
    public void cancel() {
        if (kind == Kind.NONE) return;
        seq++;
        kind = Kind.NONE;
        pendingUrl = null;
        backend.cancel();
        error = null;
        status = "Cancelled";
        notifyChanged();
    }

    public void disconnect() {
        seq++;
        kind = Kind.NONE;
        pendingUrl = null;
        backend.disconnect();
        error = null;
        status = "ChatGPT session removed from this device.";
        notifyChanged();
    }

    /** The activity could not launch the browser for sign-in. */
    public void signInPageFailed() {
        if (kind != Kind.SIGN_IN) return;
        seq++;
        kind = Kind.NONE;
        pendingUrl = null;
        backend.cancel();
        error = "Could not open the sign-in page.";
        status = "Ready";
        notifyChanged();
    }

    /** Sets an informational status while idle (for example after selecting a model). */
    public void note(String message) {
        if (isBusy()) return;
        error = null;
        status = message == null ? "Ready" : message;
        notifyChanged();
    }

    private static String firstLine(String value, String fallback) {
        if (value == null) return fallback;
        int newline = value.indexOf('\n');
        String line = (newline < 0 ? value : value.substring(0, newline)).trim();
        return line.isEmpty() ? fallback : line;
    }
}

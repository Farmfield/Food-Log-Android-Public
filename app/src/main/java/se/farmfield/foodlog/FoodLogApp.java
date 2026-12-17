package se.farmfield.foodlog;

import android.app.Application;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import se.farmfield.foodlog.chatgpt.ChatGptConnection;
import se.farmfield.foodlog.chatgpt.ChatGptOperations;

/** Holds app-scoped services so estimates, saves and photo imports survive activity recreation. */
public final class FoodLogApp extends Application {
    private ChatGptConnection connection;
    private ChatGptOperations chatGptOperations;
    private NutritionStore store;
    private ExecutorService io;
    private ExecutorService saves;
    private ExecutorService thumbnails;
    private MealSession session;
    private PhotoImports photoImports;

    public synchronized ChatGptConnection chatGpt() {
        if (connection == null) connection = new ChatGptConnection(this);
        return connection;
    }

    public synchronized ChatGptOperations chatGptOperations() {
        if (chatGptOperations == null) {
            chatGptOperations = new ChatGptOperations(ChatGptOperations.backend(chatGpt()));
        }
        return chatGptOperations;
    }

    public synchronized NutritionStore store() {
        if (store == null) store = new NutritionStore(this);
        return store;
    }

    public synchronized ExecutorService io() {
        if (io == null) io = Executors.newSingleThreadExecutor(r -> daemon(r, "foodlog-io"));
        return io;
    }

    public synchronized ExecutorService saves() {
        if (saves == null) saves = Executors.newSingleThreadExecutor(r -> daemon(r, "foodlog-save"));
        return saves;
    }

    public synchronized ExecutorService thumbnails() {
        if (thumbnails == null) {
            thumbnails = Executors.newSingleThreadExecutor(r -> daemon(r, "foodlog-thumbnails"));
        }
        return thumbnails;
    }

    private static Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    public synchronized MealSession session() {
        if (session == null) session = new MealSession(chatGpt(), store(), io(), saves());
        return session;
    }

    public synchronized PhotoImports photoImports() {
        if (photoImports == null) photoImports = new PhotoImports(io());
        return photoImports;
    }

    /** Test seam: replace the photo import queue with a deterministic executor-backed one. */
    synchronized void replacePhotoImports(PhotoImports imports) {
        photoImports = imports;
    }

    /** Test seam: replace the thumbnail executor. */
    synchronized void replaceThumbnails(ExecutorService executor) {
        thumbnails = executor;
    }

    /** Test seam: replace the ChatGPT settings operations with one backed by a fake. */
    synchronized void replaceChatGptOperations(ChatGptOperations operations) {
        chatGptOperations = operations;
    }

    /** Test seam: replace the store and reset the session that depends on it. */
    synchronized void replaceStore(NutritionStore replacement) {
        store = replacement;
        session = null;
    }

    /** Test seam: replace the save executor and reset the session that depends on it. */
    synchronized void replaceSaves(ExecutorService executor) {
        saves = executor;
        session = null;
    }
}

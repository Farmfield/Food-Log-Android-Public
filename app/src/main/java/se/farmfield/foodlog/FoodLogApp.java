package se.farmfield.foodlog;

import android.app.Application;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import se.farmfield.foodlog.chatgpt.ChatGptConnection;

/** Holds app-scoped services so estimates and saves survive activity recreation. */
public final class FoodLogApp extends Application {
    private ChatGptConnection connection;
    private NutritionStore store;
    private ExecutorService io;
    private ExecutorService saves;
    private MealSession session;

    public synchronized ChatGptConnection chatGpt() {
        if (connection == null) connection = new ChatGptConnection(this);
        return connection;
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

    private static Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    public synchronized MealSession session() {
        if (session == null) session = new MealSession(chatGpt(), store(), io(), saves());
        return session;
    }
}

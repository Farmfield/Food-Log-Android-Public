package se.farmfield.foodlog;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * App-scoped photo import queue. Imports survive activity recreation and are
 * associated with a composer revision so obsolete results cannot appear in a
 * different meal. All state access happens on the main thread.
 */
final class PhotoImports {
    interface Listener {
        void onPhotoImportsChanged();
    }

    interface Job {
        String run() throws Exception;
    }

    static final class Result {
        final String path;
        final String error;
        Result(String path, String error) {
            this.path = path;
            this.error = error;
        }
    }

    private static final class Pending {
        final int id;
        final int revision;
        Pending(int id, int revision) {
            this.id = id;
            this.revision = revision;
        }
    }

    private final Executor executor;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ArrayList<Pending> pending = new ArrayList<>();
    private final ArrayDeque<Result> completed = new ArrayDeque<>();
    private int nextId = 1;
    private int activeRevision;

    PhotoImports(Executor executor) {
        this.executor = executor;
    }

    void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (Listener listener : listeners) listener.onPhotoImportsChanged();
    }

    int activeRevision() { return activeRevision; }

    void setRevision(int revision) { activeRevision = revision; }

    boolean hasOutstandingImports() { return !pending.isEmpty() || !completed.isEmpty(); }

    int pendingCount() { return pending.size(); }

    /** True when one more photo may start, counting attached, pending and uncollected results. */
    boolean canAccept(int attachedCount) {
        return attachedCount + pending.size() + completed.size() < PhotoStore.MAX_PHOTOS;
    }

    /** Starts an import for the given composer revision and returns its id. */
    int start(int revision, Job job) {
        final int id = nextId++;
        pending.add(new Pending(id, revision));
        notifyListeners();
        executor.execute(() -> {
            String path = null;
            String error = null;
            try {
                path = job.run();
            } catch (Exception failure) {
                error = friendly(failure);
            }
            final String resultPath = path;
            final String resultError = error;
            main.post(() -> finish(id, resultPath, resultError));
        });
        return id;
    }

    private static String friendly(Exception failure) {
        if (failure instanceof IllegalArgumentException && failure.getMessage() != null
                && !failure.getMessage().isBlank()) {
            return failure.getMessage();
        }
        return "That photo could not be read. Try another photo.";
    }

    private void finish(int id, String path, String error) {
        Pending job = null;
        for (int i = 0; i < pending.size(); i++) {
            if (pending.get(i).id == id) {
                job = pending.remove(i);
                break;
            }
        }
        if (job == null) {
            delete(path);
            return;
        }
        if (job.revision != activeRevision) {
            // The composer was cleared (for example after saving a meal); drop the obsolete result.
            delete(path);
            notifyListeners();
            return;
        }
        completed.add(new Result(path, error));
        notifyListeners();
    }

    Result takeResult() {
        return completed.poll();
    }

    /** Drops queued results and their files when the composer revision changes. */
    void discardQueuedResults() {
        Result result;
        while ((result = completed.poll()) != null) delete(result.path);
    }

    private static void delete(String path) {
        if (path == null || path.isEmpty()) return;
        //noinspection ResultOfMethodCallIgnored
        new File(path).delete();
    }
}

package se.farmfield.foodlog;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;

import se.farmfield.foodlog.chatgpt.ChatGptConnection;

/**
 * App-scoped estimate and save orchestration. Operations outlive activity
 * recreation (rotation, theme change); the attached activity consumes results
 * when it is resumed. All callbacks and state access happen on the main thread.
 */
final class MealSession {
    interface Listener {
        void onMealSessionChanged();
    }

    static final class EstimateOutcome {
        final MealEstimate estimate;
        final String error;
        EstimateOutcome(MealEstimate estimate, String error) {
            this.estimate = estimate; this.error = error;
        }
    }

    static final class SaveOutcome {
        final MealEstimate meal;
        final NutritionStore.SaveResult result;
        /** True for a silent startup reconciliation check that must never insert. */
        final boolean auto;
        SaveOutcome(MealEstimate meal, NutritionStore.SaveResult result, boolean auto) {
            this.meal = meal; this.result = result; this.auto = auto;
        }
        boolean success() { return result.confirmed(); }
    }

    private final ChatGptConnection connection;
    private final NutritionStore store;
    private final ExecutorService io;
    private final ExecutorService saves;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private int estimateSeq;
    private int estimateFallback;
    private String estimateDescription = "";
    private List<String> estimatePhotos = List.of();
    private boolean generating;
    private MealEstimate pendingEstimate;
    private String pendingEstimateError;
    private boolean hasPendingEstimateOutcome;

    private boolean saving;
    private SaveOutcome pendingSave;

    MealSession(ChatGptConnection connection, NutritionStore store, ExecutorService io, ExecutorService saves) {
        this.connection = connection;
        this.store = store;
        this.io = io;
        this.saves = saves;
    }

    void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (Listener listener : listeners) listener.onMealSessionChanged();
    }

    boolean isGenerating() { return generating; }
    boolean isSaving() { return saving; }

    /** Starts an estimate. Returns false when another estimate or save is active. */
    boolean startEstimate(String description, int fallbackMealType, List<String> photos) {
        if (generating || saving) return false;
        final int seq = ++estimateSeq;
        estimateFallback = fallbackMealType;
        estimateDescription = description == null ? "" : description.trim();
        estimatePhotos = photos == null ? List.of() : List.copyOf(photos);
        generating = true;
        pendingEstimate = null;
        pendingEstimateError = null;
        hasPendingEstimateOutcome = false;
        final String prompt = EstimatePrompt.build(estimateDescription, fallbackMealType);
        final List<String> attached = estimatePhotos;
        notifyListeners();
        io.execute(() -> {
            List<String> dataUrls = new ArrayList<>();
            try {
                for (String path : attached) dataUrls.add(PhotoStore.dataUrl(path));
            } catch (Exception error) {
                final String message = photoError(error);
                main.post(() -> finishEstimate(seq, false, null, message));
                return;
            }
            main.post(() -> {
                if (seq != estimateSeq) return;
                connection.generate(prompt, dataUrls, new ChatGptConnection.Listener() {
                    public void openBrowser(String url) { }
                    public void complete(boolean success, String result) {
                        if (seq != estimateSeq) return;
                        finishEstimate(seq, success, result, success ? null : result);
                    }
                });
            });
        });
        return true;
    }

    private void finishEstimate(int seq, boolean success, String raw, String error) {
        if (seq != estimateSeq) return;
        generating = false;
        if (success) {
            try {
                MealEstimate parsed = MealEstimate.fromModel(raw, estimateFallback);
                parsed.attachSource(estimateDescription, estimatePhotos);
                pendingEstimate = parsed;
                pendingEstimateError = null;
            } catch (Exception invalid) {
                pendingEstimate = null;
                pendingEstimateError = invalid.getMessage() == null
                        ? "ChatGPT returned an incomplete estimate. Try again with the amounts included."
                        : invalid.getMessage();
            }
        } else {
            pendingEstimate = null;
            pendingEstimateError = error == null || error.isBlank()
                    ? "ChatGPT could not estimate this meal. Try again." : error;
        }
        hasPendingEstimateOutcome = true;
        notifyListeners();
    }

    private static String photoError(Exception error) {
        if (error instanceof IllegalArgumentException && error.getMessage() != null && !error.getMessage().isBlank()) {
            return error.getMessage();
        }
        return "The attached photo could not be prepared. Remove it and try again.";
    }

    EstimateOutcome takeEstimateOutcome() {
        if (!hasPendingEstimateOutcome) return null;
        hasPendingEstimateOutcome = false;
        EstimateOutcome outcome = new EstimateOutcome(pendingEstimate, pendingEstimateError);
        pendingEstimate = null;
        pendingEstimateError = null;
        return outcome;
    }

    /** Starts a save with an immutable snapshot. Returns false when busy or generating. */
    boolean startSave(MealEstimate meal) {
        return startSaveWork(meal, false, false);
    }

    /** Verifies the existing record without inserting. Used for reconciliation after restart. */
    boolean startVerify(MealEstimate meal, boolean auto) {
        return startSaveWork(meal, true, auto);
    }

    private boolean startSaveWork(MealEstimate meal, boolean verifyOnly, boolean auto) {
        if (saving || generating || meal == null) return false;
        final MealEstimate snapshot = meal.snapshot();
        saving = true;
        notifyListeners();
        saves.execute(() -> {
            NutritionStore.SaveResult result;
            try {
                result = verifyOnly ? store.verify(snapshot) : store.insert(snapshot);
            } catch (Exception error) {
                String message = error.getMessage();
                if (message == null || message.isBlank()) {
                    message = "Could not add the meal to Health Connect. Try again.";
                }
                result = new NutritionStore.SaveResult(NutritionStore.SaveStatus.FAILED, "", 0, message);
            }
            final NutritionStore.SaveResult finalResult = result;
            main.post(() -> {
                saving = false;
                pendingSave = new SaveOutcome(snapshot, finalResult, auto);
                notifyListeners();
            });
        });
        return true;
    }

    SaveOutcome takeSaveOutcome() {
        SaveOutcome outcome = pendingSave;
        pendingSave = null;
        return outcome;
    }
}

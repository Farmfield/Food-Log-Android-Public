package se.farmfield.foodlog;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.health.connect.HealthConnectManager;
import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Writes and reads only nutrition records in Health Connect. */
final class NutritionStore {
    static final String READ = "android.permission.health.READ_NUTRITION";
    static final String WRITE = "android.permission.health.WRITE_NUTRITION";
    private static final long REQUEST_TIMEOUT_MILLIS = 20_000L;
    private static final long JOURNAL_RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000;

    enum SaveStatus { CONFIRMED, UNCONFIRMED, CONFLICT, FAILED }

    /** Result of an insert or verification attempt. Only CONFIRMED means a matching record was read back. */
    static final class SaveResult {
        final SaveStatus status;
        final String recordId;
        final long time;
        final String message;
        final boolean canRetry;
        SaveResult(SaveStatus status, String recordId, long time, String message) {
            this(status, recordId, time, message, false);
        }
        private SaveResult(SaveStatus status, String recordId, long time, String message, boolean canRetry) {
            this.canRetry = canRetry;
            this.status = status;
            this.recordId = recordId == null ? "" : recordId;
            this.time = time;
            this.message = message == null ? "" : message;
        }
        boolean confirmed() { return status == SaveStatus.CONFIRMED; }
        boolean uncertain() { return status == SaveStatus.UNCONFIRMED || status == SaveStatus.CONFLICT; }
        boolean failed() { return status == SaveStatus.FAILED; }
    }

    private enum Verification { MATCH, MISMATCH, AMBIGUOUS, MISSING, READ_FAILED }

    private final Context context;
    private final String packageName;
    private final HealthClient client;
    private final SharedPreferences journal;

    NutritionStore(Context context) {
        this(context, createClient(context));
    }

    /** Test seam: inject a deterministic Health Connect client. */
    NutritionStore(Context context, HealthClient client) {
        this.context = context.getApplicationContext();
        this.packageName = context.getPackageName();
        this.client = client;
        this.journal = context.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE);
        pruneJournal();
    }

    private static HealthClient createClient(Context context) {
        HealthConnectManager manager;
        try {
            manager = context.getSystemService(HealthConnectManager.class);
        } catch (RuntimeException unavailable) {
            manager = null;
        }
        return manager == null ? null : new HealthConnectClient(manager, REQUEST_TIMEOUT_MILLIS);
    }

    /**
     * Drops old recovery entries and malformed ones, but never an entry that still
     * belongs to the active saved draft.
     */
    private void pruneJournal() {
        String activeDraftId = activeDraftId();
        long cutoff = System.currentTimeMillis() - JOURNAL_RETENTION_MILLIS;
        SharedPreferences.Editor editor = journal.edit();
        boolean changed = false;
        for (java.util.Map.Entry<String, ?> entry : journal.getAll().entrySet()) {
            String key = entry.getKey();
            if (key != null && key.equals(activeDraftId)) continue;
            Object value = entry.getValue();
            if (!(value instanceof String)) continue;
            try {
                JSONObject operation = new JSONObject((String) value);
                long time = operation.optLong("time", 0);
                if (time > 0 && time < cutoff) {
                    editor.remove(key);
                    changed = true;
                }
            } catch (Exception invalid) {
                editor.remove(key);
                changed = true;
            }
        }
        if (changed) editor.apply();
    }

    private String activeDraftId() {
        try {
            String raw = new AppSettings(context).savedEstimate();
            if (raw.isEmpty()) return "";
            return new JSONObject(raw).optString("id", "");
        } catch (Exception invalid) {
            return "";
        }
    }

    boolean allowed(String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    boolean available() {
        return client != null;
    }

    /**
     * Verifies the existing record for an unresolved save before any retry, and
     * inserts only when the journal has a matching fingerprint and Health Connect
     * confirms the record is missing. Never returns CONFIRMED without a matching read-back.
     */
    synchronized SaveResult insert(MealEstimate meal) {
        if (client == null) return failed("Health Connect is not available on this phone.");
        if (!allowed(WRITE) || !allowed(READ)) return failed("Allow nutrition access first.");
        String previous = journal.getString(meal.id, null);
        long time;
        String recordId;
        if (previous != null) {
            JSONObject operation = parse(previous);
            if (operation == null) {
                return conflict("", 0, "The previous save record is unreadable. Check Health Connect or Today before logging this meal again.");
            }
            recordId = operation.optString("recordId", "");
            time = operation.optLong("time", 0);
            if (recordId.isEmpty() || time <= 0) {
                return conflict("", 0, "The previous save has no usable record identifier. Check Today before logging this meal again.");
            }
            String storedFingerprint = operation.optString("fingerprint", "");
            Verification check = verifyRecord(meal, recordId, time);
            if (check == Verification.MATCH) {
                markState(meal, operation, "saved");
                return confirmed(recordId, time);
            }
            if (check == Verification.MISMATCH || check == Verification.AMBIGUOUS) {
                markState(meal, operation, "conflict");
                return conflict(recordId, time, recordIdConflictMessage(check));
            }
            if (check == Verification.READ_FAILED) {
                return new SaveResult(SaveStatus.UNCONFIRMED, recordId, time,
                        "Could not check Health Connect to confirm the earlier save. The meal may already be in Health Connect. Use Verify save again.");
            }
            if (storedFingerprint.isEmpty()) {
                markState(meal, operation, "conflict");
                return conflict(recordId, time,
                        "The earlier save has no verification fingerprint. Check Health Connect or Today before logging this meal again.");
            }
            if (!storedFingerprint.equals(meal.fingerprint())) {
                markState(meal, operation, "conflict");
                return conflict(recordId, time,
                        "The earlier save is still unconfirmed. Resolve it before saving edited values.");
            }
            if (!"pending".equals(operation.optString("state", "pending"))) {
                return conflict(recordId, time, "This save is no longer pending. Check Health Connect before logging again.");
            }
            // Exact retry of an unconfirmed save whose record is missing: reuse the same
            // client record ID and timestamp so a retry cannot create a duplicate meal.
        } else {
            time = System.currentTimeMillis() - 1000L;
            recordId = UUID.randomUUID().toString();
        }
        JSONObject operation;
        try {
            operation = new JSONObject().put("id", meal.id).put("kcal", meal.kcal)
                    .put("recordId", recordId).put("time", time).put("state", "pending")
                    .put("fingerprint", meal.fingerprint());
        } catch (Exception invalid) {
            return failed("Could not prepare the save request.");
        }
        if (!journal.edit().putString(meal.id, operation.toString()).commit()) {
            return failed("Could not record the save intent on this phone.");
        }
        HealthClient.Record record;
        try {
            record = toRecord(meal, recordId, time);
        } catch (Exception invalid) {
            if (previous == null) journal.edit().remove(meal.id).apply();
            return failed("Could not build the nutrition record for this meal.");
        }
        try {
            client.insert(record);
        } catch (HealthClient.RejectedException rejected) {
            // A rejected retry tells us nothing about the first attempt.
            if (previous != null) {
                return new SaveResult(SaveStatus.UNCONFIRMED, recordId, time,
                        "The retry was rejected. Verify the original save before trying again.");
            }
            journal.edit().remove(meal.id).apply();
            String detail = rejected.getMessage();
            return failed("Health Connect rejected the meal" +
                    (detail == null || detail.isBlank() ? "." : ": " + detail));
        } catch (Exception uncertain) {
            // Timeout, interruption or transport failure after submission: the record may exist.
            return new SaveResult(SaveStatus.UNCONFIRMED, recordId, time,
                    "The save request could not be confirmed. The meal may already be in Health Connect. Use Verify save to check before trying again.");
        }
        // Record read-back after insert can fail independently of the insert response.
        Verification check;
        try {
            check = verifyRecord(meal, recordId, time);
        } catch (Exception unexpected) {
            check = Verification.READ_FAILED;
        }
        if (check == Verification.MATCH) {
            markState(meal, operation, "saved");
            return confirmed(recordId, time);
        }
        if (check == Verification.MISMATCH || check == Verification.AMBIGUOUS) {
            markState(meal, operation, "conflict");
            return conflict(recordId, time, recordIdConflictMessage(check));
        }
        return new SaveResult(SaveStatus.UNCONFIRMED, recordId, time,
                "Health Connect accepted the meal, but it could not be confirmed yet. The meal may already be in Health Connect. Use Verify save to check again.");
    }

    /** Reads Health Connect to verify an unresolved save without ever inserting. */
    synchronized SaveResult verify(MealEstimate meal) {
        if (client == null) return failed("Health Connect is not available on this phone.");
        if (!allowed(READ)) return failed("Allow nutrition read access to check the save.");
        String previous = journal.getString(meal.id, null);
        if (previous == null) {
            return new SaveResult(SaveStatus.UNCONFIRMED, "", 0,
                    "No save attempt is recorded for this estimate.");
        }
        JSONObject operation = parse(previous);
        if (operation == null) {
            return conflict("", 0, "The previous save record is unreadable. Check Health Connect or Today before logging this meal again.");
        }
        String recordId = operation.optString("recordId", "");
        long time = operation.optLong("time", 0);
        if (recordId.isEmpty() || time <= 0) {
            return conflict("", 0, "The previous save has no usable record identifier. Check Today before logging this meal again.");
        }
        String storedFingerprint = operation.optString("fingerprint", "");
        Verification check = verifyRecord(meal, recordId, time);
        if (check == Verification.MATCH) {
            markState(meal, operation, "saved");
            return confirmed(recordId, time);
        }
        if (check == Verification.MISMATCH || check == Verification.AMBIGUOUS) {
            markState(meal, operation, "conflict");
            return conflict(recordId, time, recordIdConflictMessage(check));
        }
        if (check == Verification.READ_FAILED) {
            return new SaveResult(SaveStatus.UNCONFIRMED, recordId, time,
                    "Could not read Health Connect to confirm the save. Try again in a moment.");
        }
        if (!storedFingerprint.equals(meal.fingerprint())) {
            markState(meal, operation, "conflict");
            return conflict(recordId, time,
                    "The earlier save is still unconfirmed. Resolve it before saving edited values.");
        }
        return new SaveResult(SaveStatus.UNCONFIRMED, recordId, time,
                "No matching record was found. Retry save to add the meal with its original time.", true);
    }

    private static String recordIdConflictMessage(Verification check) {
        return check == Verification.AMBIGUOUS
                ? "Health Connect returned more than one record for this save. Check Health Connect or Today before trying again."
                : "A record for this save already exists in Health Connect with different values. Check Health Connect or Today before trying again.";
    }

    private JSONObject parse(String raw) {
        try {
            return new JSONObject(raw);
        } catch (Exception invalid) {
            return null;
        }
    }

    private void markState(MealEstimate meal, JSONObject operation, String state) {
        try {
            operation.put("state", state).put("id", meal.id).put("kcal", meal.kcal);
            if (!operation.has("fingerprint") || "saved".equals(state)) {
                operation.put("fingerprint", meal.fingerprint());
            }
            journal.edit().putString(meal.id, operation.toString()).commit();
        } catch (Exception ignored) {
            // The in-memory result still reflects what Health Connect returned.
        }
    }

    private static SaveResult confirmed(String recordId, long time) {
        return new SaveResult(SaveStatus.CONFIRMED, recordId, time, "Saved to Health Connect.");
    }

    private static SaveResult failed(String message) {
        return new SaveResult(SaveStatus.FAILED, "", 0, message);
    }

    private static SaveResult conflict(String recordId, long time, String message) {
        return new SaveResult(SaveStatus.CONFLICT, recordId, time, message);
    }

    private Verification verifyRecord(MealEstimate meal, String recordId, long time) {
        List<HealthClient.Record> records;
        try {
            records = client.readByClientRecordId(recordId);
        } catch (Exception readError) {
            return Verification.READ_FAILED;
        }
        List<HealthClient.Record> own = new ArrayList<>();
        if (records == null) return Verification.READ_FAILED;
        for (HealthClient.Record record : records) {
            if (record == null) return Verification.READ_FAILED;
            if (!packageName.equals(record.packageName)) continue;
            if (!recordId.equals(record.clientRecordId)) return Verification.MISMATCH;
            own.add(record);
        }
        if (own.isEmpty()) return Verification.MISSING;
        if (own.size() > 1) return Verification.AMBIGUOUS;
        return recordMatches(own.get(0), meal, time) ? Verification.MATCH : Verification.MISMATCH;
    }

    private boolean recordMatches(HealthClient.Record record, MealEstimate meal, long time) {
        if (record == null) return false;
        if (!packageName.equals(record.packageName)) return false;
        if (!meal.name.equals(record.mealName)) return false;
        if (record.mealType != meal.healthMealType()) return false;
        if (record.kcal == null || Math.abs(record.kcal - meal.kcal) > 0.001) return false;
        if (record.startMillis != time || record.endMillis != time + 1000) return false;
        return sameMass(record.carbs, meal.carbs)
                && sameMass(record.protein, meal.protein)
                && sameMass(record.fat, meal.fat)
                && sameMass(record.sugar, meal.sugar)
                && sameMass(record.fiber, meal.fiber);
    }

    private static HealthClient.Record toRecord(MealEstimate meal, String recordId, long time) {
        HealthClient.Record record = new HealthClient.Record();
        record.clientRecordId = recordId;
        record.packageName = "";
        record.mealName = meal.name;
        record.mealType = meal.healthMealType();
        record.kcal = meal.kcal;
        record.carbs = meal.carbs;
        record.protein = meal.protein;
        record.fat = meal.fat;
        record.sugar = meal.sugar;
        record.fiber = meal.fiber;
        record.startMillis = time;
        record.endMillis = time + 1000;
        return record;
    }

    /** Unknown and zero are treated as the same stored value for confirmation. */
    private static boolean sameMass(Double stored, Double grams) {
        if (grams == null) return stored == null || Math.abs(stored) < 0.001;
        if (stored == null) return Math.abs(grams) < 0.001;
        return Math.abs(stored - grams) < 0.001;
    }

    /** none, pending, conflict or saved. Anything except none may already be in Health Connect. */
    String journalState(String estimateId) {
        if (estimateId == null || estimateId.isEmpty()) return "none";
        String raw = journal.getString(estimateId, null);
        if (raw == null) return "none";
        try {
            return new JSONObject(raw).optString("state", "pending");
        } catch (Exception invalid) {
            return "pending";
        }
    }

    /** Removes a dead journal entry after the user discards an estimate. */
    void forget(String estimateId) {
        if (estimateId != null && !estimateId.isEmpty()) journal.edit().remove(estimateId).apply();
    }

    JSONObject day(LocalDate day) throws Exception {
        if (client == null) return new JSONObject().put("error", "Health Connect is not available on this phone.");
        if (!allowed(READ)) return new JSONObject().put("error", "Allow nutrition read access to see today's meals.");
        ZoneId zone = ZoneId.systemDefault();
        long start = day.atStartOfDay(zone).toInstant().toEpochMilli();
        long end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        JSONArray entries = new JSONArray();
        double total = 0;
        for (HealthClient.Record record : client.readBetween(start, end)) {
            Double kcal = record.kcal;
            if (kcal != null) total += kcal;
            entries.put(new JSONObject()
                    .put("name", record.mealName)
                    .put("kcal", kcal == null ? JSONObject.NULL : kcal)
                    .put("id", record.id)
                    .put("canDelete", packageName.equals(record.packageName) && allowed(WRITE))
                    .put("carbs", record.carbs == null ? JSONObject.NULL : record.carbs)
                    .put("protein", record.protein == null ? JSONObject.NULL : record.protein)
                    .put("fat", record.fat == null ? JSONObject.NULL : record.fat)
                    .put("sugar", record.sugar == null ? JSONObject.NULL : record.sugar)
                    .put("fiber", record.fiber == null ? JSONObject.NULL : record.fiber)
                    .put("source", record.packageName)
                    .put("time", record.startMillis)
                    .put("mealType", record.mealType));
        }
        return new JSONObject().put("totalKcal", total).put("entries", entries);
    }

    void delete(String id) throws Exception {
        if (client == null) throw new IllegalStateException("Health Connect is not available on this phone.");
        if (!allowed(READ) || !allowed(WRITE)) throw new SecurityException("Allow nutrition access first.");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Select an entry.");
        List<HealthClient.Record> records = client.readById(id);
        for (HealthClient.Record record : records) {
            if (!id.equals(record.id) || !packageName.equals(record.packageName)) {
                throw new IllegalArgumentException("Only Food Log entries can be removed here. Manage other entries in Health Connect.");
            }
        }
        if (records.isEmpty()) return;
        client.delete(id);
        if (!client.readById(id).isEmpty()) throw new IllegalStateException("Deletion was not confirmed. Refresh to check.");
    }

    void close() {
        if (client != null) client.close();
    }
}

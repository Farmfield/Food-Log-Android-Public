package se.farmfield.foodlog;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.ReadRecordsRequestUsingFilters;
import android.health.connect.ReadRecordsRequestUsingIds;
import android.health.connect.ReadRecordsResponse;
import android.health.connect.RecordIdFilter;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.DataOrigin;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.NutritionRecord;
import android.health.connect.datatypes.units.Energy;
import android.health.connect.datatypes.units.Mass;
import android.os.OutcomeReceiver;
import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Writes and reads only nutrition records in Health Connect. */
final class NutritionStore {
    static final String READ = "android.permission.health.READ_NUTRITION";
    static final String WRITE = "android.permission.health.WRITE_NUTRITION";

    private final Context context;
    private final HealthConnectManager health;
    private final SharedPreferences journal;
    private final ExecutorService callbacks = Executors.newSingleThreadExecutor();

    NutritionStore(Context context) {
        this.context = context.getApplicationContext();
        HealthConnectManager manager;
        try {
            manager = context.getSystemService(HealthConnectManager.class);
        } catch (RuntimeException unavailable) {
            manager = null;
        }
        this.health = manager;
        this.journal = context.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE);
        pruneJournal();
    }

    /** Drops recovery entries older than 30 days and malformed entries. */
    private void pruneJournal() {
        long cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000;
        SharedPreferences.Editor editor = journal.edit();
        boolean changed = false;
        for (java.util.Map.Entry<String, ?> entry : journal.getAll().entrySet()) {
            Object value = entry.getValue();
            if (!(value instanceof String)) continue;
            try {
                JSONObject operation = new JSONObject((String) value);
                long time = operation.optLong("time", 0);
                if (time > 0 && time < cutoff) {
                    editor.remove(entry.getKey());
                    changed = true;
                }
            } catch (Exception invalid) {
                editor.remove(entry.getKey());
                changed = true;
            }
        }
        if (changed) editor.apply();
    }

    boolean allowed(String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    boolean available() {
        return health != null;
    }

    static final class SaveResult {
        final String id;
        final long time;
        final boolean confirmed;
        SaveResult(String id, long time, boolean confirmed) {
            this.id = id; this.time = time; this.confirmed = confirmed;
        }
    }

    synchronized SaveResult insert(MealEstimate meal) throws Exception {
        if (health == null) throw new IllegalStateException("Health Connect is not available on this phone.");
        if (!allowed(WRITE) || !allowed(READ)) throw new SecurityException("Allow nutrition access first.");
        String previous = journal.getString(meal.id, null);
        long time;
        String recordId;
        if (previous != null) {
            JSONObject operation = new JSONObject(previous);
            recordId = operation.optString("recordId", "");
            time = operation.optLong("time");
            if (recordId.isEmpty() || time <= 0) {
                throw new IllegalStateException("The previous save could not be confirmed. Discard this estimate and create a new one.");
            }
            NutritionRecord existing = ownRecord(recordId);
            if (existing != null) {
                if (recordMatches(existing, meal, time)) {
                    operation.put("state", "saved").put("fingerprint", meal.fingerprint());
                    journal.edit().putString(meal.id, operation.toString()).commit();
                    return new SaveResult(recordId, time, true);
                }
                throw new IllegalStateException("This estimate was already saved with different values. Remove the saved entry or start a new estimate.");
            }
            String fingerprint = operation.optString("fingerprint", "");
            if (fingerprint.isEmpty()) {
                throw new IllegalStateException("The previous save could not be confirmed. Discard this estimate and create a new one, or refresh Today.");
            }
            if (!fingerprint.equals(meal.fingerprint())) {
                throw new IllegalStateException("The previous save could not be confirmed. Discard this estimate and create a new one before saving edited values.");
            }
            // Exact retry: keep the client record ID and time so Health Connect can deduplicate it.
        } else {
            time = System.currentTimeMillis() - 1000L;
            recordId = java.util.UUID.randomUUID().toString();
        }
        JSONObject operation = new JSONObject().put("id", meal.id).put("kcal", meal.kcal)
                .put("recordId", recordId).put("time", time).put("state", "pending")
                .put("fingerprint", meal.fingerprint());
        if (!journal.edit().putString(meal.id, operation.toString()).commit()) {
            throw new IllegalStateException("Could not record the save intent on this phone.");
        }
        Metadata metadata = new Metadata.Builder()
                .setClientRecordId(recordId)
                .setClientRecordVersion(1)
                .setRecordingMethod(Metadata.RECORDING_METHOD_MANUAL_ENTRY)
                .build();
        NutritionRecord.Builder builder = new NutritionRecord.Builder(
                metadata, Instant.ofEpochMilli(time), Instant.ofEpochMilli(time + 1000))
                .setMealName(meal.name)
                .setMealType(meal.healthMealType())
                .setEnergy(Energy.fromCalories(meal.kcal * 1000.0));
        if (meal.carbs != null) builder.setTotalCarbohydrate(Mass.fromGrams(meal.carbs));
        if (meal.protein != null) builder.setProtein(Mass.fromGrams(meal.protein));
        if (meal.fat != null) builder.setTotalFat(Mass.fromGrams(meal.fat));
        if (meal.sugar != null) builder.setSugar(Mass.fromGrams(meal.sugar));
        if (meal.fiber != null) builder.setDietaryFiber(Mass.fromGrams(meal.fiber));
        CompletableFuture<InsertRecordsResponse> inserted = new CompletableFuture<>();
        health.insertRecords(List.of(builder.build()), callbacks, receiver(inserted));
        await(inserted);
        NutritionRecord confirmation = ownRecord(recordId);
        boolean confirmed = recordMatches(confirmation, meal, time);
        if (confirmed) {
            operation.put("state", "saved");
            journal.edit().putString(meal.id, operation.toString()).commit();
        }
        return new SaveResult(recordId, time, confirmed);
    }

    private NutritionRecord ownRecord(String recordId) throws Exception {
        if (!allowed(READ) || recordId == null || recordId.isEmpty()) return null;
        NutritionRecord found = null;
        for (NutritionRecord record : readOwn(recordId)) {
            if (!context.getPackageName().equals(record.getMetadata().getDataOrigin().getPackageName())) continue;
            if (found != null) return null; // Ambiguous duplicate; never claim a match.
            found = record;
        }
        return found;
    }

    private boolean recordMatches(NutritionRecord record, MealEstimate meal, long time) {
        if (record == null) return false;
        if (!context.getPackageName().equals(record.getMetadata().getDataOrigin().getPackageName())) return false;
        if (!meal.name.equals(record.getMealName())) return false;
        if (record.getMealType() != meal.healthMealType()) return false;
        if (record.getEnergy() == null || Math.abs(record.getEnergy().getInCalories() / 1000.0 - meal.kcal) > 0.001) {
            return false;
        }
        if (record.getStartTime().toEpochMilli() != time) return false;
        return sameMass(record.getTotalCarbohydrate(), meal.carbs)
                && sameMass(record.getProtein(), meal.protein)
                && sameMass(record.getTotalFat(), meal.fat)
                && sameMass(record.getSugar(), meal.sugar)
                && sameMass(record.getDietaryFiber(), meal.fiber);
    }

    /** Unknown and zero are treated as the same stored value for confirmation. */
    private static boolean sameMass(Mass mass, Double grams) {
        if (grams == null) return mass == null || Math.abs(mass.getInGrams()) < 0.001;
        if (mass == null) return Math.abs(grams) < 0.001;
        return Math.abs(mass.getInGrams() - grams) < 0.001;
    }

    /** none, pending or saved. A saved/pending journal means Health Connect may already have it. */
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

    /** Removes a dead pending journal entry after the user discards an estimate. */
    void forget(String estimateId) {
        if (estimateId != null && !estimateId.isEmpty()) journal.edit().remove(estimateId).apply();
    }

    private List<NutritionRecord> readOwn(String recordId) throws Exception {
        CompletableFuture<ReadRecordsResponse<NutritionRecord>> result = new CompletableFuture<>();
        var request = new ReadRecordsRequestUsingIds.Builder<>(NutritionRecord.class)
                .addClientRecordId(recordId).build();
        health.readRecords(request, callbacks, receiver(result));
        return await(result).getRecords();
    }

    JSONObject day(LocalDate day) throws Exception {
        if (health == null) return new JSONObject().put("error", "Health Connect is not available on this phone.");
        if (!allowed(READ)) return new JSONObject().put("error", "Allow nutrition read access to see today's meals.");
        ZoneId zone = ZoneId.systemDefault();
        Instant start = day.atStartOfDay(zone).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        JSONArray entries = new JSONArray();
        double total = 0;
        long page = -1;
        do {
            var builder = new ReadRecordsRequestUsingFilters.Builder<>(NutritionRecord.class)
                    .setTimeRangeFilter(new TimeInstantRangeFilter.Builder()
                            .setStartTime(start).setEndTime(end).build())
                    .setPageSize(1000);
            if (page != -1) builder.setPageToken(page);
            CompletableFuture<ReadRecordsResponse<NutritionRecord>> result = new CompletableFuture<>();
            health.readRecords(builder.build(), callbacks, receiver(result));
            var response = await(result);
            for (NutritionRecord record : response.getRecords()) {
                Double kcal = record.getEnergy() == null ? null : record.getEnergy().getInCalories() / 1000.0;
                if (kcal != null) total += kcal;
                entries.put(new JSONObject()
                        .put("name", record.getMealName())
                        .put("kcal", kcal == null ? JSONObject.NULL : kcal)
                        .put("id", record.getMetadata().getId())
                        .put("canDelete", context.getPackageName().equals(
                                record.getMetadata().getDataOrigin().getPackageName()) && allowed(WRITE))
                        .put("carbs", grams(record.getTotalCarbohydrate()))
                        .put("protein", grams(record.getProtein()))
                        .put("fat", grams(record.getTotalFat()))
                        .put("sugar", grams(record.getSugar()))
                        .put("fiber", grams(record.getDietaryFiber()))
                        .put("source", record.getMetadata().getDataOrigin().getPackageName())
                        .put("time", record.getStartTime().toEpochMilli())
                        .put("mealType", record.getMealType()));
            }
            page = response.getNextPageToken();
        } while (page != -1 && entries.length() < 5000);
        return new JSONObject().put("totalKcal", total).put("entries", entries);
    }

    void delete(String id) throws Exception {
        if (health == null) throw new IllegalStateException("Health Connect is not available on this phone.");
        if (!allowed(READ) || !allowed(WRITE)) throw new SecurityException("Allow nutrition access first.");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Select an entry.");
        var request = new ReadRecordsRequestUsingIds.Builder<>(NutritionRecord.class).addId(id).build();
        CompletableFuture<ReadRecordsResponse<NutritionRecord>> before = new CompletableFuture<>();
        health.readRecords(request, callbacks, receiver(before));
        List<NutritionRecord> records = await(before).getRecords();
        for (NutritionRecord record : records) {
            if (!id.equals(record.getMetadata().getId()) ||
                    !context.getPackageName().equals(record.getMetadata().getDataOrigin().getPackageName())) {
                throw new IllegalArgumentException("Only Food Log entries can be removed here. Manage other entries in Health Connect.");
            }
        }
        if (records.isEmpty()) return;
        CompletableFuture<Void> removed = new CompletableFuture<>();
        health.deleteRecords(List.of(RecordIdFilter.fromId(NutritionRecord.class, id)), callbacks, receiver(removed));
        await(removed);
        CompletableFuture<ReadRecordsResponse<NutritionRecord>> after = new CompletableFuture<>();
        health.readRecords(request, callbacks, receiver(after));
        if (!await(after).getRecords().isEmpty()) throw new IllegalStateException("Deletion was not confirmed. Refresh to check.");
    }

    private static Object grams(Mass value) {
        return value == null ? JSONObject.NULL : value.getInGrams();
    }

    private static <T> OutcomeReceiver<T, HealthConnectException> receiver(CompletableFuture<T> future) {
        return new OutcomeReceiver<>() {
            public void onResult(T result) { future.complete(result); }
            public void onError(HealthConnectException error) { future.completeExceptionally(error); }
        };
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(20, TimeUnit.SECONDS);
    }

    void close() {
        callbacks.shutdownNow();
    }
}

package se.farmfield.foodlog;

import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.ReadRecordsRequestUsingFilters;
import android.health.connect.ReadRecordsRequestUsingIds;
import android.health.connect.ReadRecordsResponse;
import android.health.connect.RecordIdFilter;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.NutritionRecord;
import android.health.connect.datatypes.units.Energy;
import android.health.connect.datatypes.units.Mass;
import android.os.OutcomeReceiver;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Platform Health Connect implementation of {@link HealthClient}. */
final class HealthConnectClient implements HealthClient {
    private static final int MAX_RECORDS = 5000;
    private final HealthConnectManager health;
    private final ExecutorService callbacks = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "foodlog-health-callbacks");
        thread.setDaemon(true);
        return thread;
    });
    private final long timeoutMillis;

    HealthConnectClient(HealthConnectManager health, long timeoutMillis) {
        this.health = health;
        this.timeoutMillis = timeoutMillis;
    }

    @Override public void insert(Record record) throws Exception {
        CompletableFuture<InsertRecordsResponse> future = new CompletableFuture<>();
        try {
            health.insertRecords(List.of(toNutritionRecord(record)), callbacks, receiver(future));
        } catch (IllegalArgumentException | SecurityException rejected) {
            throw new RejectedException(message(rejected));
        }
        try {
            await(future);
        } catch (ExecutionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof HealthConnectException failure && switch (failure.getErrorCode()) {
                case HealthConnectException.ERROR_INVALID_ARGUMENT, HealthConnectException.ERROR_SECURITY,
                        HealthConnectException.ERROR_RATE_LIMIT_EXCEEDED -> true;
                default -> false; // Remote, internal and I/O errors can leave the write outcome unknown.
            }) {
                throw new RejectedException(message(cause));
            }
            throw error;
        }
    }

    @Override public List<Record> readByClientRecordId(String clientRecordId) throws Exception {
        var request = new ReadRecordsRequestUsingIds.Builder<>(NutritionRecord.class)
                .addClientRecordId(clientRecordId).build();
        CompletableFuture<ReadRecordsResponse<NutritionRecord>> future = new CompletableFuture<>();
        health.readRecords(request, callbacks, receiver(future));
        return convert(await(future).getRecords());
    }

    @Override public List<Record> readById(String recordId) throws Exception {
        var request = new ReadRecordsRequestUsingIds.Builder<>(NutritionRecord.class)
                .addId(recordId).build();
        CompletableFuture<ReadRecordsResponse<NutritionRecord>> future = new CompletableFuture<>();
        health.readRecords(request, callbacks, receiver(future));
        return convert(await(future).getRecords());
    }

    @Override public List<Record> readBetween(long startMillis, long endMillis) throws Exception {
        List<Record> records = new ArrayList<>();
        long page = -1;
        do {
            var builder = new ReadRecordsRequestUsingFilters.Builder<>(NutritionRecord.class)
                    .setTimeRangeFilter(new TimeInstantRangeFilter.Builder()
                            .setStartTime(Instant.ofEpochMilli(startMillis))
                            .setEndTime(Instant.ofEpochMilli(endMillis)).build())
                    .setPageSize(1000);
            if (page != -1) builder.setPageToken(page);
            CompletableFuture<ReadRecordsResponse<NutritionRecord>> future = new CompletableFuture<>();
            health.readRecords(builder.build(), callbacks, receiver(future));
            ReadRecordsResponse<NutritionRecord> response = await(future);
            records.addAll(convert(response.getRecords()));
            page = response.getNextPageToken();
        } while (page != -1 && records.size() < MAX_RECORDS);
        return records;
    }

    @Override public void delete(String recordId) throws Exception {
        CompletableFuture<Void> future = new CompletableFuture<>();
        health.deleteRecords(List.of(RecordIdFilter.fromId(NutritionRecord.class, recordId)), callbacks, receiver(future));
        await(future);
    }

    @Override public void close() {
        callbacks.shutdownNow();
    }

    private <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
    }

    private static String message(Throwable error) {
        String text = error.getMessage();
        return text == null || text.isBlank() ? error.getClass().getSimpleName() : text;
    }

    private static <T> OutcomeReceiver<T, HealthConnectException> receiver(CompletableFuture<T> future) {
        return new OutcomeReceiver<>() {
            public void onResult(T result) { future.complete(result); }
            public void onError(HealthConnectException error) { future.completeExceptionally(error); }
        };
    }

    private static NutritionRecord toNutritionRecord(Record record) {
        Metadata metadata = new Metadata.Builder()
                .setClientRecordId(record.clientRecordId)
                .setClientRecordVersion(1)
                .setRecordingMethod(Metadata.RECORDING_METHOD_MANUAL_ENTRY)
                .build();
        NutritionRecord.Builder builder = new NutritionRecord.Builder(
                metadata, Instant.ofEpochMilli(record.startMillis), Instant.ofEpochMilli(record.endMillis))
                .setMealName(record.mealName)
                .setMealType(record.mealType)
                .setEnergy(Energy.fromCalories((record.kcal == null ? 0 : record.kcal) * 1000.0));
        if (record.carbs != null) builder.setTotalCarbohydrate(Mass.fromGrams(record.carbs));
        if (record.protein != null) builder.setProtein(Mass.fromGrams(record.protein));
        if (record.fat != null) builder.setTotalFat(Mass.fromGrams(record.fat));
        if (record.sugar != null) builder.setSugar(Mass.fromGrams(record.sugar));
        if (record.fiber != null) builder.setDietaryFiber(Mass.fromGrams(record.fiber));
        return builder.build();
    }

    private static List<Record> convert(List<NutritionRecord> source) {
        List<Record> out = new ArrayList<>();
        if (source == null) return out;
        for (NutritionRecord nutrition : source) {
            if (nutrition == null || nutrition.getMetadata() == null) continue;
            Record record = new Record();
            Metadata metadata = nutrition.getMetadata();
            record.id = metadata.getId() == null ? "" : metadata.getId();
            record.clientRecordId = metadata.getClientRecordId() == null ? "" : metadata.getClientRecordId();
            record.packageName = metadata.getDataOrigin() == null ? "" : metadata.getDataOrigin().getPackageName();
            record.mealName = nutrition.getMealName() == null ? "" : nutrition.getMealName();
            record.mealType = nutrition.getMealType();
            record.kcal = nutrition.getEnergy() == null ? null : nutrition.getEnergy().getInCalories() / 1000.0;
            record.carbs = grams(nutrition.getTotalCarbohydrate());
            record.protein = grams(nutrition.getProtein());
            record.fat = grams(nutrition.getTotalFat());
            record.sugar = grams(nutrition.getSugar());
            record.fiber = grams(nutrition.getDietaryFiber());
            record.startMillis = nutrition.getStartTime() == null ? 0 : nutrition.getStartTime().toEpochMilli();
            record.endMillis = nutrition.getEndTime() == null ? 0 : nutrition.getEndTime().toEpochMilli();
            out.add(record);
        }
        return out;
    }

    private static Double grams(Mass mass) {
        return mass == null ? null : mass.getInGrams();
    }
}

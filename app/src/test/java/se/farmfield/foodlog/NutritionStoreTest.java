package se.farmfield.foodlog;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NutritionStoreTest {
    private Application app;
    private SharedPreferences journal;
    private SharedPreferences settings;
    private FakeHealthClient health;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        journal = app.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE);
        settings = app.getSharedPreferences("food_log_settings", Context.MODE_PRIVATE);
        journal.edit().clear().commit();
        settings.edit().clear().commit();
        health = new FakeHealthClient(app.getPackageName());
    }

    @After public void cleanup() {
        journal.edit().clear().commit();
        settings.edit().clear().commit();
    }

    private void grantPermissions() {
        Shadows.shadowOf(app).grantPermissions(NutritionStore.READ, NutritionStore.WRITE);
    }

    private static MealEstimate meal(String id) {
        return new MealEstimate(id, "Chicken wrap", "1 wrap", 1, 640,
                58.0, 38.0, 27.0, 7.0, 5.0, "Estimated");
    }

    private JSONObject journalEntry(String id) throws Exception {
        String raw = journal.getString(id, null);
        assertNotNull("Expected a journal entry for " + id, raw);
        return new JSONObject(raw);
    }

    @Test public void successfulInsertIsConfirmedOnlyAfterMatchingReadBack() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("ok");
        NutritionStore.SaveResult result = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.CONFIRMED, result.status);
        assertTrue(result.confirmed());
        assertFalse(result.recordId.isEmpty());
        assertTrue(result.time > 0);
        assertEquals(1, health.insertCalls);
        assertEquals(1, health.records.size());
        assertEquals("saved", store.journalState(meal.id));
        JSONObject entry = journalEntry(meal.id);
        assertEquals(result.recordId, entry.getString("recordId"));
        assertEquals(result.time, entry.getLong("time"));
        assertEquals(meal.fingerprint(), entry.getString("fingerprint"));
        assertEquals("saved", entry.getString("state"));
    }

    @Test public void readTimeoutAfterInsertLeavesPendingJournalAndCanBeVerifiedWithoutDuplicating() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("timeout-read");
        health.failReads = true;
        NutritionStore.SaveResult result = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, result.status);
        assertFalse(result.confirmed());
        assertEquals(1, health.insertCalls);
        assertEquals(1, health.records.size());
        assertEquals("pending", store.journalState(meal.id));
        JSONObject entry = journalEntry(meal.id);
        assertEquals(result.recordId, entry.getString("recordId"));
        assertEquals(result.time, entry.getLong("time"));
        assertEquals(meal.fingerprint(), entry.getString("fingerprint"));
        assertTrue(result.message.toLowerCase().contains("verify"));

        health.failReads = false;
        NutritionStore.SaveResult verified = store.verify(meal);
        assertEquals(NutritionStore.SaveStatus.CONFIRMED, verified.status);
        assertEquals(result.recordId, verified.recordId);
        assertEquals(result.time, verified.time);
        assertEquals(1, health.insertCalls);
        assertEquals(1, health.records.size());
        assertEquals("saved", store.journalState(meal.id));
    }

    @Test public void missingRecordAfterInsertIsUnconfirmedNotConfirmed() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("missing");
        health.mode = FakeHealthClient.Mode.DROP;
        NutritionStore.SaveResult result = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, result.status);
        assertFalse(result.confirmed());
        assertEquals("pending", store.journalState(meal.id));
        JSONObject entry = journalEntry(meal.id);
        assertEquals(result.recordId, entry.getString("recordId"));
        assertTrue(entry.getLong("time") > 0);
        assertFalse(entry.getString("fingerprint").isEmpty());
        assertTrue(health.records.isEmpty());
    }

    @Test public void mismatchedReadBackIsConflict() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("mismatch");
        health.mode = FakeHealthClient.Mode.MISMATCH;
        NutritionStore.SaveResult result = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.CONFLICT, result.status);
        assertTrue(result.uncertain());
        assertEquals("conflict", store.journalState(meal.id));
        assertFalse(result.recordId.isEmpty());
        assertTrue(result.time > 0);
        assertEquals(1, health.records.size());
        assertTrue(result.message.toLowerCase().contains("different values"));
    }

    @Test public void ambiguousReadBackIsConflict() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("ambiguous");
        health.mode = FakeHealthClient.Mode.DUPLICATE;
        NutritionStore.SaveResult result = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.CONFLICT, result.status);
        assertEquals("conflict", store.journalState(meal.id));
        assertEquals(2, health.records.size());
        assertTrue(result.message.toLowerCase().contains("more than one"));
    }

    @Test public void definiteRejectionIsFailedAndClearsJournal() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("rejected");
        health.mode = FakeHealthClient.Mode.REJECT;
        NutritionStore.SaveResult result = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.FAILED, result.status);
        assertTrue(result.failed());
        assertFalse(result.confirmed());
        assertEquals("none", store.journalState(meal.id));
        assertNull(journal.getString(meal.id, null));
        assertTrue(health.records.isEmpty());
        assertEquals(1, health.insertCalls);
        assertTrue(result.message.contains("rejected"));
        assertTrue(result.message.contains("rate limited"));
    }

    @Test public void exactRetryReusesRecordIdAndTimeWhenRecordIsMissing() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("retry-missing");
        health.mode = FakeHealthClient.Mode.DROP;
        NutritionStore.SaveResult first = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, first.status);
        String recordId = journalEntry(meal.id).getString("recordId");
        long time = journalEntry(meal.id).getLong("time");

        health.mode = FakeHealthClient.Mode.NORMAL;
        NutritionStore.SaveResult second = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.CONFIRMED, second.status);
        assertEquals(recordId, second.recordId);
        assertEquals(time, second.time);
        assertEquals(2, health.insertCalls);
        assertEquals(1, health.records.size());
        assertEquals(recordId, health.records.get(0).clientRecordId);
        assertEquals(time, health.records.get(0).startMillis);
        assertEquals("saved", store.journalState(meal.id));
    }

    @Test public void retryVerifiesExistingRecordBeforeInserting() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("retry-existing");
        health.mode = FakeHealthClient.Mode.STORE_THEN_TIMEOUT;
        NutritionStore.SaveResult first = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, first.status);
        assertEquals(1, health.records.size());
        assertEquals(1, health.insertCalls);

        health.mode = FakeHealthClient.Mode.NORMAL;
        NutritionStore.SaveResult second = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.CONFIRMED, second.status);
        assertEquals(first.recordId, second.recordId);
        assertEquals(first.time, second.time);
        assertEquals("A retry must confirm the existing record without inserting again", 1, health.insertCalls);
        assertEquals(1, health.records.size());
    }

    @Test public void editedRetryIsRejectedAsConflictWithoutInserting() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate original = meal("edited");
        health.mode = FakeHealthClient.Mode.DROP;
        NutritionStore.SaveResult first = store.insert(original);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, first.status);
        assertEquals(1, health.insertCalls);

        MealEstimate edited = new MealEstimate(original.id, "Chicken wrap", "1 wrap", 1, 700,
                58.0, 38.0, 27.0, 7.0, 5.0, "Estimated");
        health.mode = FakeHealthClient.Mode.NORMAL;
        NutritionStore.SaveResult retry = store.insert(edited);
        assertEquals(NutritionStore.SaveStatus.CONFLICT, retry.status);
        assertEquals("conflict", store.journalState(original.id));
        assertEquals(1, health.insertCalls);
        assertTrue(health.records.isEmpty());
        assertTrue(retry.message.toLowerCase().contains("edited"));

        NutritionStore.SaveResult verify = store.verify(edited);
        assertEquals(NutritionStore.SaveStatus.CONFLICT, verify.status);
        assertEquals(1, health.insertCalls);
    }

    @Test public void verifyNeverInsertsAndReportsReadFailuresAsUnconfirmed() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("verify-only");
        health.mode = FakeHealthClient.Mode.DROP;
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, store.insert(meal).status);
        int inserts = health.insertCalls;

        NutritionStore.SaveResult missing = store.verify(meal);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, missing.status);
        assertEquals(inserts, health.insertCalls);
        assertEquals("pending", store.journalState(meal.id));
        assertTrue(health.records.isEmpty());

        health.failReads = true;
        NutritionStore.SaveResult unreadable = store.verify(meal);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, unreadable.status);
        assertTrue(unreadable.message.toLowerCase().contains("could not read"));
        assertEquals(inserts, health.insertCalls);
        assertEquals("pending", store.journalState(meal.id));
    }

    @Test public void processDeathReconcilesPendingSaveWithNewStore() throws Exception {
        grantPermissions();
        NutritionStore firstStore = new NutritionStore(app, health);
        MealEstimate meal = meal("reconcile");
        health.mode = FakeHealthClient.Mode.STORE_THEN_TIMEOUT;
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, firstStore.insert(meal).status);
        firstStore.close();

        // New process: new store instance reads the persisted journal and the fake backend.
        NutritionStore restarted = new NutritionStore(app, health);
        assertEquals("pending", restarted.journalState(meal.id));
        NutritionStore.SaveResult reconciled = restarted.verify(meal);
        assertEquals(NutritionStore.SaveStatus.CONFIRMED, reconciled.status);
        assertEquals("saved", restarted.journalState(meal.id));
        assertEquals(1, health.insertCalls);
    }

    @Test public void processDeathWithMissingRecordStaysPendingWithoutInsert() throws Exception {
        grantPermissions();
        NutritionStore firstStore = new NutritionStore(app, health);
        MealEstimate meal = meal("reconcile-missing");
        health.mode = FakeHealthClient.Mode.DROP;
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, firstStore.insert(meal).status);

        NutritionStore restarted = new NutritionStore(app, health);
        NutritionStore.SaveResult reconciled = restarted.verify(meal);
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, reconciled.status);
        assertEquals("pending", restarted.journalState(meal.id));
        assertEquals(1, health.insertCalls);
    }

    @Test public void pruneProtectsJournalEntryOfActiveDraft() throws Exception {
        long now = System.currentTimeMillis();
        long old = now - 40L * 24 * 60 * 60 * 1000;
        journal.edit()
                .putString("active-draft", "{\"state\":\"pending\",\"time\":" + old + "}")
                .putString("other-draft", "{\"state\":\"pending\",\"time\":" + old + "}")
                .putString("broken", "not json")
                .commit();
        settings.edit().putString("saved_estimate",
                "{\"id\":\"active-draft\",\"name\":\"Soup\",\"portion\":\"1 bowl\",\"mealType\":1,\"kcal\":300}")
                .commit();

        NutritionStore store = new NutritionStore(app, health);
        assertEquals("pending", store.journalState("active-draft"));
        assertEquals("none", store.journalState("other-draft"));
        assertEquals("none", store.journalState("broken"));
    }

    @Test public void missingPermissionsFailBeforeWritingOrJournaling() throws Exception {
        Shadows.shadowOf(app).denyPermissions(NutritionStore.READ, NutritionStore.WRITE);
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("no-permission");
        NutritionStore.SaveResult result = store.insert(meal);
        assertEquals(NutritionStore.SaveStatus.FAILED, result.status);
        assertEquals("none", store.journalState(meal.id));
        assertEquals(0, health.insertCalls);
    }

    @Test public void rejectedRetryPreservesOriginalIdentity() throws Exception {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("retry-rejected");
        health.mode = FakeHealthClient.Mode.DROP;
        NutritionStore.SaveResult original = store.insert(meal);
        health.mode = FakeHealthClient.Mode.REJECT;
        assertEquals(NutritionStore.SaveStatus.UNCONFIRMED, store.insert(meal).status);
        assertEquals("pending", store.journalState(meal.id));
        assertEquals(original.recordId, journalEntry(meal.id).getString("recordId"));
        health.mode = FakeHealthClient.Mode.NORMAL;
        assertEquals(original.recordId, store.insert(meal).recordId);
    }

    @Test public void wrongEndTimeCannotConfirmSave() {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("wrong-end");
        health.mode = FakeHealthClient.Mode.STORE_THEN_TIMEOUT;
        store.insert(meal);
        health.records.get(0).endMillis++;
        assertEquals(NutritionStore.SaveStatus.CONFLICT, store.verify(meal).status);
    }

    @Test public void deletedConfirmedMealIsNotRecreatedByStaleRetry() {
        grantPermissions();
        NutritionStore store = new NutritionStore(app, health);
        MealEstimate meal = meal("removed");
        assertTrue(store.insert(meal).confirmed());
        health.records.clear();
        assertFalse(store.insert(meal).confirmed());
        assertEquals(1, health.insertCalls);
    }

    /** Deterministic in-memory Health Connect stand-in. */
    static final class FakeHealthClient implements HealthClient {
        enum Mode { NORMAL, REJECT, DROP, STORE_THEN_TIMEOUT, MISMATCH, DUPLICATE }

        final String packageName;
        final List<Record> records = new ArrayList<>();
        Mode mode = Mode.NORMAL;
        boolean failReads;
        int insertCalls;
        int deleteCalls;

        FakeHealthClient(String packageName) {
            this.packageName = packageName;
        }

        @Override public void insert(Record record) throws Exception {
            insertCalls++;
            if (mode == Mode.REJECT) throw new RejectedException("rate limited by Health Connect");
            if (mode == Mode.DROP) return;
            Record stored = copy(record);
            stored.id = UUID.randomUUID().toString();
            stored.packageName = packageName;
            if (mode == Mode.MISMATCH) stored.kcal = (stored.kcal == null ? 0 : stored.kcal) + 50;
            records.add(stored);
            if (mode == Mode.DUPLICATE) {
                Record duplicate = copy(stored);
                duplicate.id = UUID.randomUUID().toString();
                records.add(duplicate);
            }
            if (mode == Mode.STORE_THEN_TIMEOUT) {
                throw new TimeoutException("insert response timed out");
            }
        }

        @Override public List<Record> readByClientRecordId(String clientRecordId) throws Exception {
            if (failReads) throw new TimeoutException("read timed out");
            List<Record> matching = new ArrayList<>();
            for (Record record : records) {
                if (clientRecordId.equals(record.clientRecordId)) matching.add(record);
            }
            return matching;
        }

        @Override public List<Record> readById(String recordId) throws Exception {
            if (failReads) throw new TimeoutException("read timed out");
            List<Record> matching = new ArrayList<>();
            for (Record record : records) {
                if (recordId.equals(record.id)) matching.add(record);
            }
            return matching;
        }

        @Override public List<Record> readBetween(long startMillis, long endMillis) throws Exception {
            if (failReads) throw new TimeoutException("read timed out");
            List<Record> matching = new ArrayList<>();
            for (Record record : records) {
                if (record.startMillis >= startMillis && record.startMillis < endMillis) matching.add(record);
            }
            return matching;
        }

        @Override public void delete(String recordId) throws Exception {
            deleteCalls++;
            records.removeIf(record -> recordId.equals(record.id));
        }

        @Override public void close() { }

        private static Record copy(Record source) {
            Record copy = new Record();
            copy.clientRecordId = source.clientRecordId;
            copy.id = source.id;
            copy.packageName = source.packageName;
            copy.mealName = source.mealName;
            copy.mealType = source.mealType;
            copy.kcal = source.kcal;
            copy.carbs = source.carbs;
            copy.protein = source.protein;
            copy.fat = source.fat;
            copy.sugar = source.sugar;
            copy.fiber = source.fiber;
            copy.startMillis = source.startMillis;
            copy.endMillis = source.endMillis;
            return copy;
        }
    }
}

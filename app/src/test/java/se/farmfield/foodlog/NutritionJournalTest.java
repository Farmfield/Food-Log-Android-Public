package se.farmfield.foodlog;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NutritionJournalTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final SharedPreferences journal =
            context.getSharedPreferences("food_log_health_journal", Context.MODE_PRIVATE);

    @After public void cleanup() {
        journal.edit().clear().commit();
    }

    @Test public void reportsUnsavedPendingAndSavedRecoveryStates() throws Exception {
        NutritionStore store = new NutritionStore(context);
        try {
            assertEquals("none", store.journalState("missing"));
            journal.edit().putString("pending", "{\"state\":\"pending\"}").commit();
            assertEquals("pending", store.journalState("pending"));
            journal.edit().putString("saved", "{\"state\":\"saved\"}").commit();
            assertEquals("saved", store.journalState("saved"));
        } finally {
            store.close();
        }
    }

    @Test public void prunesJournalEntriesOlderThanThirtyDaysAndMalformedOnes() throws Exception {
        long now = System.currentTimeMillis();
        long day = 24L * 60 * 60 * 1000;
        journal.edit()
                .putString("old", "{\"state\":\"pending\",\"time\":" + (now - 40 * day) + "}")
                .putString("recent", "{\"state\":\"saved\",\"time\":" + (now - day) + "}")
                .putString("timeless", "{\"state\":\"pending\"}")
                .putString("broken", "not json")
                .commit();
        NutritionStore store = new NutritionStore(context);
        try {
            assertEquals("none", store.journalState("old"));
            assertEquals("saved", store.journalState("recent"));
            assertEquals("pending", store.journalState("timeless"));
            assertEquals("none", store.journalState("broken"));
        } finally {
            store.close();
        }
    }
}

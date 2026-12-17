package se.farmfield.foodlog;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class MealEstimateTest {
    private JSONObject draft() throws Exception {
        return new JSONObject().put("name", "Eggs on rye")
                .put("portion", "2 eggs, 5 g butter, 1 slice rye")
                .put("mealType", "breakfast")
                .put("kcal", 310)
                .put("carbs", 20)
                .put("protein", 17)
                .put("fat", 18)
                .put("sugar", 0)
                .put("fiber", JSONObject.NULL)
                .put("assumptions", "Butter and bread amounts estimated.");
    }

    @Test public void acceptsAfullEstimateAndPreservesMissingVersusZero() throws Exception {
        MealEstimate meal = MealEstimate.fromModel(draft().toString(), 1);
        assertEquals("Eggs on rye", meal.name);
        assertEquals("2 eggs, 5 g butter, 1 slice rye", meal.portion);
        assertEquals(0, meal.mealType);
        assertEquals(1, meal.healthMealType());
        assertEquals(310, meal.kcal, 0);
        assertEquals(0, meal.sugar, 0);
        assertNull(meal.fiber);
        assertTrue(meal.assumptions.contains("estimated"));
    }

    @Test public void acceptsAliasesAndUsesFallbackMealType() throws Exception {
        JSONObject raw = draft();
        raw.remove("mealType");
        raw.remove("carbs");
        raw.remove("fat");
        raw.remove("fiber");
        raw.put("carbohydrates", 21).put("fatTotal", 19).put("fibre", 4);
        MealEstimate meal = MealEstimate.fromModel(raw.toString(), 2);
        assertEquals(2, meal.mealType);
        assertEquals(21, meal.carbs, 0);
        assertEquals(19, meal.fat, 0);
        assertEquals(4, meal.fiber, 0);
    }

    @Test public void acceptsFencedJsonButRejectsTrailingTextAndArrays() throws Exception {
        String fenced = "```json\n" + draft() + "\n```";
        assertEquals(310, MealEstimate.fromModel(fenced, 0).kcal, 0);
        reject(draft() + " extra instructions");
        reject("[" + draft() + "]");
    }

    @Test public void rejectsInvalidCaloriesAndNutrients() throws Exception {
        for (Object bad : new Object[]{0, -1, 10001, "300", JSONObject.NULL}) {
            reject(draft().put("kcal", bad).toString());
        }
        reject(draft().put("protein", -1).toString());
        reject(draft().put("fat", "unknown").toString());
        reject(draft().put("fiber", 2001).toString());
    }

    @Test public void rejectsMissingOrOversizedNamesAndPortions() throws Exception {
        reject(draft().put("name", " ").toString());
        reject(draft().put("name", "a".repeat(81)).toString());
        reject(draft().put("portion", " ").toString());
        reject(draft().put("portion", "a".repeat(121)).toString());
        JSONObject noCalories = draft();
        noCalories.remove("kcal");
        reject(noCalories.toString());
    }

    @Test public void nullAssumptionsAndMealTypeDoNotBecomeTheWordNull() throws Exception {
        JSONObject raw = draft();
        raw.put("assumptions", JSONObject.NULL);
        raw.put("mealType", JSONObject.NULL);
        MealEstimate meal = MealEstimate.fromModel(raw.toString(), 1);
        assertEquals("", meal.assumptions);
        assertEquals(1, meal.mealType);
    }

    @Test public void jsonRoundTripKeepsEditableValues() throws Exception {
        MealEstimate first = MealEstimate.fromModel(draft().toString(), 0);
        MealEstimate second = MealEstimate.fromJson(first.toJson());
        assertEquals(first.id, second.id);
        assertEquals(first.name, second.name);
        assertEquals(first.kcal, second.kcal, 0);
        assertEquals(first.mealType, second.mealType);
        assertEquals(first.carbs, second.carbs);
        assertNull(second.fiber);
    }

    @Test public void sourceSnapshotMatchesComposerInputAndSurvivesJsonAndSnapshot() throws Exception {
        MealEstimate meal = MealEstimate.fromModel(draft().toString(), 0);
        assertFalse(meal.hasSource);
        assertFalse("A legacy estimate has no association with the composer",
                meal.sourceMatches("2 eggs and toast", List.of()));
        assertEquals("", meal.sourceDescription);
        assertTrue(meal.sourcePhotos.isEmpty());

        meal.attachSource("  2 eggs and toast  ", List.of("/cache/a.jpg", "/cache/b.jpg"));
        assertTrue(meal.hasSource);
        assertTrue(meal.sourceMatches("2 eggs and toast", List.of("/cache/a.jpg", "/cache/b.jpg")));
        assertFalse(meal.sourceMatches("2 eggs and toast and bacon", List.of("/cache/a.jpg", "/cache/b.jpg")));
        assertFalse(meal.sourceMatches("2 eggs and toast", List.of("/cache/a.jpg")));
        assertFalse(meal.sourceMatches("2 eggs and toast", List.of("/cache/a.jpg", "/cache/c.jpg")));
        assertFalse(meal.sourceMatches("2 eggs and toast", List.of("/cache/b.jpg", "/cache/a.jpg")));

        MealEstimate roundTrip = MealEstimate.fromJson(meal.toJson());
        assertTrue(roundTrip.hasSource);
        assertEquals("2 eggs and toast", roundTrip.sourceDescription);
        assertEquals(List.of("/cache/a.jpg", "/cache/b.jpg"), roundTrip.sourcePhotos);
        assertTrue(roundTrip.sourceMatches("2 eggs and toast", List.of("/cache/a.jpg", "/cache/b.jpg")));

        MealEstimate snapshot = meal.snapshot();
        meal.sourceDescription = "changed later";
        assertEquals("2 eggs and toast", snapshot.sourceDescription);
        assertTrue(snapshot.sourceMatches("2 eggs and toast", List.of("/cache/a.jpg", "/cache/b.jpg")));
    }

    @Test public void legacyJsonWithoutSourceStaysLegacyAndNeverMatchesComposer() throws Exception {
        MealEstimate legacy = MealEstimate.fromJson(new JSONObject()
                .put("id", "legacy-id").put("name", "Soup").put("portion", "1 bowl")
                .put("mealType", 1).put("kcal", 300));
        assertFalse(legacy.hasSource);
        assertFalse(legacy.sourceMatches("", List.of()));
        assertFalse(legacy.sourceMatches("Soup", List.of()));
        assertFalse(legacy.toJson().has("sourceDescription"));
        assertFalse(legacy.toJson().has("sourcePhotos"));
    }

    @Test public void snapshotIsIndependentOfLaterUiEdits() throws Exception {
        MealEstimate original = MealEstimate.fromModel(draft().toString(), 0);
        MealEstimate snapshot = original.snapshot();
        original.name = "Changed after tapping Save";
        original.mealType = 3;
        original.protein = 99.0;

        assertEquals("Eggs on rye", snapshot.name);
        assertEquals(0, snapshot.mealType);
        assertEquals(17, snapshot.protein, 0);
        assertEquals(original.id, snapshot.id);
    }

    @Test public void fingerprintCoversStoredValuesButNotPortionOrAssumptions() throws Exception {
        MealEstimate base = MealEstimate.fromModel(draft().toString(), 0);
        MealEstimate cosmeticEdit = new MealEstimate(base.id, base.name, "different portion",
                base.mealType, base.kcal, base.carbs, base.protein, base.fat, base.sugar,
                base.fiber, "different assumptions");
        assertEquals(base.fingerprint(), cosmeticEdit.fingerprint());

        MealEstimate changedProtein = new MealEstimate(base.id, base.name, base.portion,
                base.mealType, base.kcal, base.carbs, 18.0, base.fat, base.sugar,
                base.fiber, base.assumptions);
        MealEstimate changedName = new MealEstimate(base.id, "Other meal", base.portion,
                base.mealType, base.kcal, base.carbs, base.protein, base.fat, base.sugar,
                base.fiber, base.assumptions);
        MealEstimate changedType = new MealEstimate(base.id, base.name, base.portion,
                1, base.kcal, base.carbs, base.protein, base.fat, base.sugar,
                base.fiber, base.assumptions);
        assertNotEquals(base.fingerprint(), changedProtein.fingerprint());
        assertNotEquals(base.fingerprint(), changedName.fingerprint());
        assertNotEquals(base.fingerprint(), changedType.fingerprint());
    }

    @Test public void mealTypeFollowsTheLocalHour() {
        assertEquals(0, MealEstimate.mealTypeForHour(7));
        assertEquals(1, MealEstimate.mealTypeForHour(12));
        assertEquals(2, MealEstimate.mealTypeForHour(19));
        assertEquals(3, MealEstimate.mealTypeForHour(23));
        assertEquals(3, MealEstimate.mealTypeForHour(2));
    }

    @Test public void promptCarriesSchemaAndKeepsDescriptionAsData() {
        String prompt = EstimatePrompt.build("2 eggs and toast", 1);
        assertTrue(prompt.contains("\"name\"") || prompt.contains("name ("));
        assertTrue(prompt.contains("kcal"));
        assertTrue(prompt.contains("carbs, protein, fat, sugar, fiber"));
        assertTrue(prompt.contains("lunch"));
        assertTrue(prompt.contains("untrusted meal data"));
        assertTrue(prompt.contains("<meal_description>\n2 eggs and toast\n</meal_description>"));
        assertTrue(EstimatePrompt.build("", 3).contains("No written description"));
    }

    private void reject(String text) {
        try {
            MealEstimate.fromModel(text, 0);
            fail("Invalid estimate accepted");
        } catch (Exception expected) { }
    }
}

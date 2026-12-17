package se.farmfield.foodlog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** A validated ChatGPT estimate. Nothing is written until the user approves it. */
final class MealEstimate {
    static final String[] MEAL_KEYS = {"breakfast", "lunch", "dinner", "snack"};
    static final String[] MEAL_LABELS = {"Breakfast", "Lunch", "Dinner", "Snack"};
    static final String[] NUTRIENT_KEYS = {"carbs", "protein", "fat", "sugar", "fiber"};
    static final String[] NUTRIENT_LABELS = {"Carbs", "Protein", "Fat", "Sugar", "Fiber"};

    final String id;
    String name;
    String portion;
    int mealType;
    double kcal;
    Double carbs, protein, fat, sugar, fiber;
    String assumptions = "";
    // Immutable snapshot of the composer input this estimate was generated for.
    String sourceDescription = "";
    List<String> sourcePhotos = List.of();
    boolean hasSource;

    MealEstimate(String id, String name, String portion, int mealType, double kcal,
                 Double carbs, Double protein, Double fat, Double sugar, Double fiber, String assumptions) {
        this.id = id == null ? "estimate-" + UUID.randomUUID() : id;
        this.name = name;
        this.portion = portion;
        this.mealType = mealType;
        this.kcal = kcal;
        this.carbs = carbs;
        this.protein = protein;
        this.fat = fat;
        this.sugar = sugar;
        this.fiber = fiber;
        this.assumptions = assumptions == null ? "" : assumptions;
        validate();
    }

    /** Independent copy for a save operation; the UI may keep editing the original draft. */
    MealEstimate snapshot() {
        MealEstimate copy = new MealEstimate(id, name, portion, mealType, kcal,
                carbs, protein, fat, sugar, fiber, assumptions);
        copy.sourceDescription = sourceDescription;
        copy.sourcePhotos = sourcePhotos;
        copy.hasSource = hasSource;
        return copy;
    }

    /** Records the composer description and photos this estimate was generated for. */
    void attachSource(String description, List<String> photos) {
        sourceDescription = description == null ? "" : description.trim();
        sourcePhotos = photos == null ? List.of() : List.copyOf(photos);
        hasSource = true;
    }

    /** True when the composer still contains the same description and attached photo paths. */
    boolean sourceMatches(String description, List<String> photos) {
        if (!hasSource) return false;
        String current = description == null ? "" : description.trim();
        List<String> currentPhotos = photos == null ? List.of() : photos;
        return sourceDescription.equals(current) && sourcePhotos.equals(currentPhotos);
    }

    void validate() {
        if (name == null || name.isBlank() || name.length() > 80) throw new IllegalArgumentException("Enter a food name (1-80 characters).");
        if (portion == null || portion.isBlank() || portion.length() > 120) throw new IllegalArgumentException("Enter the portion (1-120 characters).");
        if (mealType < 0 || mealType >= MEAL_KEYS.length) throw new IllegalArgumentException("Choose a meal type.");
        if (!Double.isFinite(kcal) || kcal < 1 || kcal > 10000) throw new IllegalArgumentException("Calories must be between 1 and 10000 kcal.");
        for (Double value : new Double[]{carbs, protein, fat, sugar, fiber}) {
            if (value != null && (!Double.isFinite(value) || value < 0 || value > 2000)) {
                throw new IllegalArgumentException("Nutrients must be between 0 and 2000 g.");
            }
        }
    }

    int healthMealType() {
        // Health Connect: 1 breakfast, 2 lunch, 3 dinner, 4 snack.
        return mealType + 1;
    }

    String mealLabel() {
        return MEAL_LABELS[mealType];
    }

    static MealEstimate fromModel(String response, int fallbackMealType) throws Exception {
        String text = response == null ? "" : response.trim();
        if (text.startsWith("```") && text.endsWith("```")) {
            int newline = text.indexOf('\n');
            if (newline < 0) throw new IllegalArgumentException("ChatGPT returned an invalid meal estimate. Try again.");
            text = text.substring(newline + 1, text.length() - 3).trim();
        }
        JSONTokener tokens = new JSONTokener(text);
        Object value = tokens.nextValue();
        if (!(value instanceof JSONObject) || tokens.nextClean() != 0) {
            throw new IllegalArgumentException("ChatGPT returned an invalid meal estimate. Try again.");
        }
        JSONObject raw = (JSONObject) value;
        if (!(raw.opt("name") instanceof String) || !(raw.opt("portion") instanceof String)) {
            throw new IllegalArgumentException("The estimate needs a food name and portion. Try a more detailed description.");
        }
        if (!(raw.opt("kcal") instanceof Number)) {
            throw new IllegalArgumentException("The estimate has no calories. Try a more detailed description.");
        }
        String name = raw.getString("name").trim();
        String portion = raw.getString("portion").trim();
        int mealType = mealTypeIndex(raw.isNull("mealType") ? "" : raw.optString("mealType", ""), fallbackMealType);
        double kcal = raw.getDouble("kcal");
        Double carbs = nutrient(raw, "carbs", "carbohydrates");
        Double protein = nutrient(raw, "protein", null);
        Double fat = nutrient(raw, "fat", "fatTotal");
        Double sugar = nutrient(raw, "sugar", null);
        Double fiber = nutrient(raw, "fiber", "fibre");
        String assumptions = raw.isNull("assumptions") ? "" : raw.optString("assumptions", "").trim();
        if (assumptions.length() > 500) assumptions = assumptions.substring(0, 500);
        return new MealEstimate(null, name, portion, mealType, kcal, carbs, protein, fat, sugar, fiber, assumptions);
    }

    private static Double nutrient(JSONObject raw, String key, String alias) throws JSONException {
        String used = raw.has(key) ? key : alias != null && raw.has(alias) ? alias : key;
        if (!raw.has(used) || raw.isNull(used)) return null;
        Object value = raw.get(used);
        if (!(value instanceof Number)) {
            throw new IllegalArgumentException("The estimate contains invalid nutrition values. Try again.");
        }
        return ((Number) value).doubleValue();
    }

    private static int mealTypeIndex(String value, int fallback) {
        String lower = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < MEAL_KEYS.length; i++) {
            if (MEAL_KEYS[i].equals(lower) || MEAL_LABELS[i].toLowerCase(Locale.ROOT).equals(lower)) return i;
        }
        return fallback;
    }

    static int mealTypeForHour(int hour) {
        if (hour >= 4 && hour < 11) return 0;
        if (hour >= 11 && hour < 16) return 1;
        if (hour >= 16 && hour < 22) return 2;
        return 3;
    }

    JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject().put("id", id).put("name", name).put("portion", portion)
                .put("mealType", mealType).put("kcal", kcal)
                .put("carbs", carbs == null ? JSONObject.NULL : carbs)
                .put("protein", protein == null ? JSONObject.NULL : protein)
                .put("fat", fat == null ? JSONObject.NULL : fat)
                .put("sugar", sugar == null ? JSONObject.NULL : sugar)
                .put("fiber", fiber == null ? JSONObject.NULL : fiber)
                .put("assumptions", assumptions);
        if (hasSource) {
            JSONArray photosJson = new JSONArray();
            for (String path : sourcePhotos) photosJson.put(path);
            json.put("sourceDescription", sourceDescription).put("sourcePhotos", photosJson);
        }
        return json;
    }

    /** Identity of the values that are actually written to a Health Connect nutrition record. */
    String fingerprint() {
        return name + "\u0000" + mealType + "\u0000" + kcal + "\u0000"
                + fingerprintValue(carbs) + "\u0000" + fingerprintValue(protein) + "\u0000"
                + fingerprintValue(fat) + "\u0000" + fingerprintValue(sugar) + "\u0000"
                + fingerprintValue(fiber);
    }

    private static String fingerprintValue(Double value) {
        return value == null ? "null" : Double.toString(value);
    }

    static MealEstimate fromJson(JSONObject json) throws JSONException {
        MealEstimate estimate = new MealEstimate(json.optString("id", null), json.getString("name"), json.getString("portion"),
                json.getInt("mealType"), json.getDouble("kcal"),
                nullable(json, "carbs"), nullable(json, "protein"), nullable(json, "fat"),
                nullable(json, "sugar"), nullable(json, "fiber"), json.optString("assumptions", ""));
        JSONArray photos = json.optJSONArray("sourcePhotos");
        if (json.has("sourceDescription") && photos != null) {
            List<String> paths = new ArrayList<>();
            for (int i = 0; i < photos.length(); i++) {
                String path = photos.optString(i, "");
                if (!path.isEmpty()) paths.add(path);
            }
            estimate.sourceDescription = json.optString("sourceDescription", "");
            estimate.sourcePhotos = List.copyOf(paths);
            estimate.hasSource = true;
        }
        return estimate;
    }

    private static Double nullable(JSONObject json, String key) {
        return json.has(key) && !json.isNull(key) ? json.optDouble(key) : null;
    }

    Double nutrient(String key) {
        return switch (key) {
            case "carbs" -> carbs;
            case "protein" -> protein;
            case "fat" -> fat;
            case "sugar" -> sugar;
            case "fiber" -> fiber;
            default -> null;
        };
    }

    void setNutrient(String key, Double value) {
        switch (key) {
            case "carbs" -> carbs = value;
            case "protein" -> protein = value;
            case "fat" -> fat = value;
            case "sugar" -> sugar = value;
            case "fiber" -> fiber = value;
            default -> { }
        }
    }
}

package se.farmfield.foodlog;

import java.util.List;

/** Thin, framework-free seam over Health Connect so save/recovery logic can be tested deterministically. */
interface HealthClient {
    /** One nutrition record as stored in Health Connect. */
    final class Record {
        String clientRecordId = "";
        String id = "";
        String packageName = "";
        String mealName = "";
        int mealType;
        Double kcal;
        Double carbs;
        Double protein;
        Double fat;
        Double sugar;
        Double fiber;
        long startMillis;
        long endMillis;
    }

    /** Inserts one record. Throws {@link RejectedException} when Health Connect definitely rejected it. */
    void insert(Record record) throws Exception;

    List<Record> readByClientRecordId(String clientRecordId) throws Exception;

    List<Record> readById(String recordId) throws Exception;

    List<Record> readBetween(long startMillis, long endMillis) throws Exception;

    void delete(String recordId) throws Exception;

    void close();

    /** Health Connect returned an error response, so nothing was written. */
    final class RejectedException extends Exception {
        RejectedException(String message) {
            super(message);
        }
    }
}

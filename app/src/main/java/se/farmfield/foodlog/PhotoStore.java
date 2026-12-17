package se.farmfield.foodlog;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import androidx.exifinterface.media.ExifInterface;
import android.net.Uri;
import android.util.Base64;
import android.util.LruCache;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.UUID;

/** Camera/gallery import, EXIF rotation, downscaling and JPEG data URLs for ChatGPT. */
final class PhotoStore {
    static final int MAX_PHOTOS = 3;
    private static final int MAX_DIMENSION = 1440;
    private static final int JPEG_QUALITY = 84;
    private static final int PREVIEW_CACHE_BYTES = 6 * 1024 * 1024;
    private static final LruCache<String, Bitmap> PREVIEW_CACHE = new LruCache<>(PREVIEW_CACHE_BYTES) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount());
        }
    };

    private PhotoStore() {
    }

    private static File directory(Context context) {
        File dir = new File(context.getCacheDir(), "meal-photos");
        if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Could not prepare the photo folder.");
        return dir;
    }

    static File newCameraFile(Context context) {
        return new File(directory(context), "camera-" + UUID.randomUUID() + ".jpg");
    }

    static Uri cameraUri(Context context, File file) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
    }

    static String importUri(Context context, Uri source) {
        return importStream(context, () -> context.getContentResolver().openInputStream(source));
    }

    static String importCameraFile(Context context, File cameraFile) {
        if (cameraFile == null || !cameraFile.isFile() || cameraFile.length() == 0) {
            throw new IllegalArgumentException("The camera did not return a photo.");
        }
        String path = importStream(context, () -> new java.io.FileInputStream(cameraFile));
        // The original capture is not needed after the review-sized copy exists.
        //noinspection ResultOfMethodCallIgnored
        cameraFile.delete();
        return path;
    }

    /** Fallback for camera apps that return only a thumbnail bitmap. */
    static String importBitmap(Context context, Bitmap bitmap) {
        if (bitmap == null) throw new IllegalArgumentException("The camera did not return a photo.");
        try {
            return write(context, scaleDown(bitmap, MAX_DIMENSION));
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException("That photo could not be saved. Try again.");
        }
    }

    /**
     * Decodes from a fresh stream so the caller can pass content URIs and files
     * without buffering the whole original in memory.
     */
    static String importStream(Context context, StreamSupplier supplier) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = supplier.open()) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw new IllegalArgumentException("That image could not be read. Try another photo.");
            }
            int sample = 1;
            while (Math.max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) >= MAX_DIMENSION) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap bitmap;
            int orientation = ExifInterface.ORIENTATION_NORMAL;
            try (InputStream in = supplier.open()) {
                bitmap = BitmapFactory.decodeStream(in, null, options);
            }
            try (InputStream in = supplier.open()) {
                if (in != null) orientation = new ExifInterface(in).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            } catch (Exception ignored) {
                // Orientation is best-effort; the photo still decodes without it.
            }
            if (bitmap == null) throw new IllegalArgumentException("That image could not be read. Try another photo.");
            bitmap = rotate(bitmap, orientation);
            bitmap = scaleDown(bitmap, MAX_DIMENSION);
            return write(context, bitmap);
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException("That image could not be read. Try another photo.");
        }
    }

    static Bitmap rotate(Bitmap bitmap, int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90);
            case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180);
            case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270);
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1, 1);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1, -1);
            case ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postScale(-1, 1);
                matrix.postRotate(270);
            }
            case ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postScale(-1, 1);
                matrix.postRotate(90);
            }
            default -> { return bitmap; }
        }
        Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        if (rotated != bitmap) bitmap.recycle();
        return rotated;
    }

    private static Bitmap scaleDown(Bitmap bitmap, int max) {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        float factor = Math.min(1f, max / (float) Math.max(width, height));
        if (factor >= 1f) return bitmap;
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                Math.max(1, Math.round(width * factor)), Math.max(1, Math.round(height * factor)), true);
        if (scaled != bitmap) bitmap.recycle();
        return scaled;
    }

    private static String write(Context context, Bitmap bitmap) throws Exception {
        File file = new File(directory(context), "meal-" + UUID.randomUUID() + ".jpg");
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                throw new IllegalStateException("Could not encode the photo.");
            }
        } finally {
            bitmap.recycle();
        }
        if (file.length() == 0) throw new IllegalStateException("Could not save the photo.");
        return file.getAbsolutePath();
    }

    /** Returns a cached thumbnail without any disk I/O, or null when it must be decoded. */
    static Bitmap cachedPreview(String path) {
        return path == null ? null : PREVIEW_CACHE.get(path);
    }

    /** Background thumbnail decode/load with a bounded in-memory cache. */
    static Bitmap loadPreview(String path) {
        if (path == null) return null;
        Bitmap cached = PREVIEW_CACHE.get(path);
        if (cached != null) return cached;
        Bitmap decoded = decodePreview(path);
        cachePreview(path, decoded);
        return decoded;
    }

    static void cachePreview(String path, Bitmap bitmap) {
        if (path != null && bitmap != null) PREVIEW_CACHE.put(path, bitmap);
    }

    static void evictPreview(String path) {
        if (path != null) PREVIEW_CACHE.remove(path);
    }

    /** Decodes without touching the cache; callers cache only while the photo is still wanted. */
    static Bitmap decodePreview(String path) {
        if (path == null) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        int sample = 1;
        while (Math.max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) >= 360) {
            sample *= 2;
        }
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, options);
    }

    /** Kept for compatibility: now cached. Prefer cachedPreview/loadPreview off the main thread. */
    static Bitmap preview(String path) {
        return loadPreview(path);
    }

    static String dataUrl(String path) throws Exception {
        java.nio.file.Path file = java.nio.file.Path.of(path);
        if (!java.nio.file.Files.isRegularFile(file)) {
            throw new IllegalArgumentException("An attached photo is no longer available. Re-attach it and try again.");
        }
        byte[] bytes = java.nio.file.Files.readAllBytes(file);
        if (bytes.length == 0) throw new IllegalArgumentException("An attached photo is empty. Re-attach it and try again.");
        return "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    static void cleanup(Context context) {
        File dir = new File(context.getCacheDir(), "meal-photos");
        File[] files = dir.listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - 2L * 24 * 60 * 60 * 1000;
        for (File file : files) {
            if (file.isFile() && file.lastModified() < cutoff) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    interface StreamSupplier {
        InputStream open() throws Exception;
    }
}

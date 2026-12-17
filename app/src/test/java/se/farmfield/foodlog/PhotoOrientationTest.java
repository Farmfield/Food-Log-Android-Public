package se.farmfield.foodlog;

import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.exifinterface.media.ExifInterface;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PhotoOrientationTest {
    private Bitmap source() {
        Bitmap bitmap = Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, Color.RED);
        bitmap.setPixel(1, 0, Color.GREEN);
        bitmap.setPixel(0, 1, Color.BLUE);
        bitmap.setPixel(1, 1, Color.YELLOW);
        bitmap.setPixel(0, 2, Color.MAGENTA);
        bitmap.setPixel(1, 2, Color.CYAN);
        return bitmap;
    }

    @Test public void transposeMapsRowsToColumns() {
        Bitmap result = PhotoStore.rotate(source(), ExifInterface.ORIENTATION_TRANSPOSE);
        assertEquals(3, result.getWidth());
        assertEquals(2, result.getHeight());
        assertEquals(Color.RED, result.getPixel(0, 0));
        assertEquals(Color.BLUE, result.getPixel(1, 0));
        assertEquals(Color.MAGENTA, result.getPixel(2, 0));
        assertEquals(Color.GREEN, result.getPixel(0, 1));
        assertEquals(Color.YELLOW, result.getPixel(1, 1));
        assertEquals(Color.CYAN, result.getPixel(2, 1));
    }

    @Test public void transverseMapsRowsToReverseColumns() {
        Bitmap result = PhotoStore.rotate(source(), ExifInterface.ORIENTATION_TRANSVERSE);
        assertEquals(3, result.getWidth());
        assertEquals(2, result.getHeight());
        assertEquals(Color.CYAN, result.getPixel(0, 0));
        assertEquals(Color.YELLOW, result.getPixel(1, 0));
        assertEquals(Color.GREEN, result.getPixel(2, 0));
        assertEquals(Color.MAGENTA, result.getPixel(0, 1));
        assertEquals(Color.BLUE, result.getPixel(1, 1));
        assertEquals(Color.RED, result.getPixel(2, 1));
    }
}

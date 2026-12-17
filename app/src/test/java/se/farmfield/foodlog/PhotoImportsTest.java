package se.farmfield.foodlog;

import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhotoImportsTest {
    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static File tempFile(String name) throws Exception {
        File file = File.createTempFile(name, ".jpg");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("photo bytes".getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    @Test public void pendingAndCompletedResultsCountTowardTheThreePhotoLimit() {
        TestExecutors.ManualExecutor executor = new TestExecutors.ManualExecutor();
        PhotoImports imports = new PhotoImports(executor);
        assertTrue(imports.canAccept(0));
        imports.start(0, () -> "/result/one.jpg");
        imports.start(0, () -> "/result/two.jpg");
        imports.start(0, () -> "/result/three.jpg");
        assertEquals(3, imports.pendingCount());
        assertFalse("Three pending imports already fill the photo limit", imports.canAccept(0));
        assertFalse(imports.canAccept(1));

        executor.runAll();
        idle();
        assertEquals(0, imports.pendingCount());
        assertFalse("Completed but uncollected results still count", imports.canAccept(0));

        PhotoImports.Result first = imports.takeResult();
        assertEquals("/result/one.jpg", first.path);
        assertNull(first.error);
        assertTrue(imports.canAccept(0));
        assertFalse("One attached plus two queued reaches the limit", imports.canAccept(1));

        assertEquals("/result/two.jpg", imports.takeResult().path);
        assertEquals("/result/three.jpg", imports.takeResult().path);
        assertNull(imports.takeResult());
        assertTrue(imports.canAccept(0));
        assertFalse(imports.canAccept(3));
    }

    @Test public void mixedPendingAndCompletedCountsShareTheLimit() {
        TestExecutors.ManualExecutor executor = new TestExecutors.ManualExecutor();
        PhotoImports imports = new PhotoImports(executor);
        imports.start(0, () -> "/result/one.jpg");
        imports.start(0, () -> "/result/two.jpg");
        executor.runAll();
        idle();
        imports.start(0, () -> "/result/three.jpg");
        assertEquals(1, imports.pendingCount());
        assertFalse(imports.canAccept(0));

        executor.runAll();
        idle();
        assertEquals("/result/one.jpg", imports.takeResult().path);
        assertEquals("/result/two.jpg", imports.takeResult().path);
        assertEquals("/result/three.jpg", imports.takeResult().path);
    }

    @Test public void obsoleteRevisionDiscardsResultAndDeletesTempFile() throws Exception {
        File file = tempFile("foodlog-obsolete");
        PhotoImports imports = new PhotoImports(Runnable::run);
        imports.setRevision(4);
        imports.start(4, file::getAbsolutePath);
        assertTrue(file.exists());

        // The composer was cleared before the result was delivered on the main thread.
        imports.setRevision(5);
        idle();

        assertNull(imports.takeResult());
        assertFalse("Obsolete temp file must be cleaned up", file.exists());
        assertEquals(0, imports.pendingCount());
        assertTrue(imports.canAccept(0));
    }

    @Test public void discardQueuedResultsDeletesFiles() throws Exception {
        File first = tempFile("foodlog-discard-1");
        File second = tempFile("foodlog-discard-2");
        PhotoImports imports = new PhotoImports(Runnable::run);
        imports.start(0, first::getAbsolutePath);
        imports.start(0, second::getAbsolutePath);
        idle();
        assertTrue(first.exists());
        assertTrue(second.exists());

        imports.discardQueuedResults();

        assertFalse(first.exists());
        assertFalse(second.exists());
        assertNull(imports.takeResult());
    }

    @Test public void failedImportReportsFriendlyErrorAndFreesItsSlot() {
        PhotoImports imports = new PhotoImports(Runnable::run);
        imports.start(0, () -> { throw new IllegalArgumentException("That photo is not supported."); });
        idle();
        PhotoImports.Result result = imports.takeResult();
        assertNotNull(result);
        assertNull(result.path);
        assertEquals("That photo is not supported.", result.error);
        assertEquals(0, imports.pendingCount());
        assertTrue(imports.canAccept(0));

        imports.start(0, () -> { throw new java.io.IOException("disk full"); });
        idle();
        PhotoImports.Result generic = imports.takeResult();
        assertNull(generic.path);
        assertEquals("That photo could not be read. Try another photo.", generic.error);
    }

    @Test public void listenersAreNotifiedOnStartAndFinish() {
        PhotoImports imports = new PhotoImports(Runnable::run);
        List<Integer> pendingSeen = new ArrayList<>();
        imports.addListener(() -> pendingSeen.add(imports.pendingCount()));
        imports.start(0, () -> "/result/one.jpg");
        idle();
        assertEquals(List.of(1, 0), pendingSeen);
        imports.removeListener(null);
        imports.discardQueuedResults();
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureProgressTest {
    @Test void onlyCompletedBatchesAreReportedAcrossAllPhases() {
        var progress = new DrawerTextureProgress();
        List<Long> reports = new ArrayList<>();
        progress.report(() -> true, reports::add);
        assertTrue(reports.isEmpty());
        progress.completedBatch();
        progress.completedBatch();
        progress.report(() -> true, reports::add);
        progress.report(() -> true, reports::add);
        progress.completedBatch();
        progress.report(() -> true, reports::add);
        assertEquals(List.of(2L, 3L), reports);
    }

    @Test void rejectsOwnerLossBeforeOrAfterPublishingAndRevokesFutureWork() {
        var before = new DrawerTextureProgress();
        before.completedBatch();
        assertThrows(IllegalStateException.class, () -> before.report(() -> false, count -> {
            fail("No report without ownership");
            return true;
        }));
        assertThrows(IllegalStateException.class, before::completedBatch);

        var after = new DrawerTextureProgress();
        after.completedBatch();
        AtomicInteger checks = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> after.report(() -> checks.incrementAndGet() == 1, count -> true));
        assertThrows(IllegalStateException.class, after::completedBatch);
    }

    @Test void rejectedOrThrowingCoreReportIsTerminal() {
        var progress = new DrawerTextureProgress();
        progress.completedBatch();
        assertThrows(IllegalStateException.class, () -> progress.report(() -> true, count -> false));
        assertThrows(IllegalStateException.class, () -> progress.report(() -> true, count -> true));
        var throwing = new DrawerTextureProgress();
        throwing.completedBatch();
        assertThrows(IllegalStateException.class, () -> throwing.report(() -> true, count -> {
            throw new IllegalStateException("core failed");
        }));
        assertThrows(IllegalStateException.class, throwing::completedBatch);
    }

    @Test void primaryWorkCounterDoesNotWaitForWorkerFilesystemCheck() throws Exception {
        var progress = new DrawerTextureProgress();
        progress.completedBatch();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var report = executor.submit(() -> progress.report(() -> {
                entered.countDown();
                try {
                    return release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }, count -> true));
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                executor.submit(progress::completedBatch).get(2, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
            report.get(2, TimeUnit.SECONDS);
        }
    }
}

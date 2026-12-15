package com.ytdd9527.networksexpansion.utils.databases;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DrawerStartupGenerationTest {
    @Test
    void bootstrapHasNoPermissionToOpenDrawerGameplayOrMaintenance() {
        var generation = new DrawerStartupGeneration();
        assertEquals(DrawerStartupGeneration.Phase.BOOTSTRAP, generation.phase());
        assertFalse(generation.isRuntimeActive());
        assertFalse(generation.isMaintenanceCurrent());
    }

    @Test
    void publishedOrdinaryRuntimeIsNeverAValidMaintenanceGeneration() {
        var generation = new DrawerStartupGeneration();
        assertTrue(generation.publishRuntime());
        assertTrue(generation.isRuntimeActive());
        assertFalse(generation.enterMaintenanceOnly());
        assertFalse(generation.publishRuntime());
        assertFalse(generation.isMaintenanceCurrent());
    }

    @Test
    void maintenanceCannotBecomeRuntimeWithoutCreatingANewGeneration() {
        var generation = new DrawerStartupGeneration();
        assertTrue(generation.enterMaintenanceOnly());
        assertTrue(generation.isMaintenanceCurrent());
        assertFalse(generation.publishRuntime());
        generation.retireStopping();
        assertFalse(generation.isRuntimeActive());
        assertFalse(generation.isMaintenanceCurrent());
        var next = new DrawerStartupGeneration();
        assertTrue(next.publishRuntime());
        assertTrue(next.isRuntimeActive());
        assertFalse(generation.isRuntimeActive());
    }

    @Test
    void failedAndStoppingGenerationsArePermanentlyRetired() {
        var stopped = new DrawerStartupGeneration();
        assertTrue(stopped.publishRuntime());
        stopped.retireStopping();
        stopped.retireFailed();
        assertEquals(DrawerStartupGeneration.Phase.STOPPING, stopped.phase());
        assertFalse(stopped.publishRuntime());
        assertFalse(stopped.enterMaintenanceOnly());
        var failed = new DrawerStartupGeneration();
        failed.retireFailed();
        failed.retireStopping();
        assertEquals(DrawerStartupGeneration.Phase.FAILED, failed.phase());
        assertFalse(failed.publishRuntime());
        assertFalse(failed.enterMaintenanceOnly());
    }

    @Test
    void databasePermitIsSingleUseAndCannotPromoteMaintenanceOrIncompleteStartup() {
        var generation = new DrawerStartupGeneration();
        assertFalse(generation.claimOrdinaryDatabaseOpen());
        assertFalse(generation.publishDatabaseRuntime());
        assertTrue(generation.beginOrdinaryDatabaseStartup());
        assertFalse(generation.beginOrdinaryDatabaseStartup());
        assertFalse(generation.enterMaintenanceOnly());
        assertFalse(generation.publishRuntime());
        assertFalse(generation.publishDatabaseRuntime());
        assertTrue(generation.claimOrdinaryDatabaseOpen());
        assertTrue(generation.isOrdinaryDatabaseOpening());
        assertFalse(generation.claimOrdinaryDatabaseOpen());
        assertFalse(generation.publishRuntime());
        assertTrue(generation.publishDatabaseRuntime());
        assertFalse(generation.isOrdinaryDatabaseOpening());
        assertTrue(generation.isRuntimeActive());
        assertFalse(generation.claimOrdinaryDatabaseOpen());
        var maintenance = new DrawerStartupGeneration();
        assertTrue(maintenance.enterMaintenanceOnly());
        assertFalse(maintenance.beginOrdinaryDatabaseStartup());
        assertFalse(maintenance.claimOrdinaryDatabaseOpen());
        assertFalse(maintenance.publishDatabaseRuntime());
    }

    @Test
    void retiredDatabasePermitCannotAdmitOrBeClaimedAgain() {
        for (boolean claim : new boolean[] {false, true}) {
            var generation = new DrawerStartupGeneration();
            assertTrue(generation.beginOrdinaryDatabaseStartup());
            if (claim) assertTrue(generation.claimOrdinaryDatabaseOpen());
            generation.retireFailed();
            assertFalse(generation.isOrdinaryDatabaseOpening());
            assertFalse(generation.claimOrdinaryDatabaseOpen());
            assertFalse(generation.publishDatabaseRuntime());
            assertFalse(generation.publishRuntime());
        }
    }

    @Test
    void concurrentRetirementVersusRuntimePublicationHasNoRevivedOwner() throws Exception {
        for (int attempt = 0; attempt < 96; attempt++) {
            var generation = new DrawerStartupGeneration();
            var ready = new CountDownLatch(2);
            var release = new CountDownLatch(1);
            var publication = new AtomicBoolean();
            var publish = new Thread(() -> {
                ready.countDown();
                await(release);
                publication.set(generation.publishRuntime());
            });
            var stop = new Thread(() -> {
                ready.countDown();
                await(release);
                generation.retireStopping();
            });
            publish.start();
            stop.start();
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            release.countDown();
            publish.join(5000L);
            stop.join(5000L);
            assertFalse(publish.isAlive());
            assertFalse(stop.isAlive());
            assertFalse(generation.isRuntimeActive());
            assertEquals(DrawerStartupGeneration.Phase.STOPPING, generation.phase());
            assertFalse(generation.enterMaintenanceOnly());
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Timed out in controlled race");
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Controlled startup race interrupted", failure);
        }
    }
}

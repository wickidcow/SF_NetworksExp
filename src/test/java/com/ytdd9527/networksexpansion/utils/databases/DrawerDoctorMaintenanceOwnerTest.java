package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DrawerDoctorMaintenanceOwnerTest {
    @TempDir Path directory;

    private static DrawerTextureCoreBridge.Grant grant() {
        var grant = mock(DrawerTextureCoreBridge.Grant.class);
        when(grant.authorized()).thenReturn(true);
        when(grant.supportsRetirementAcknowledgement()).thenReturn(true);
        when(grant.isRetirementAcknowledged()).thenReturn(false);
        return grant;
    }

    @Test void liveDrawerLifecycleRefusesCallbackWithoutDispatch() {
        var lifecycle = new DrawerDoctorLifecycle();
        lifecycle.checkpointClear();
        lifecycle.beginDatabaseStartup();
        lifecycle.admitGameplay();
        var grant = grant();
        AtomicInteger work = new AtomicInteger();
        try (var owner = new DrawerDoctorMaintenanceOwner(lifecycle, () -> true, Runnable::run,
                (issued, scheduler) -> { work.incrementAndGet(); throw new AssertionError(); },
                handoff -> fail("No hydration"), failure -> fail("No worker"),
                Logger.getLogger("drawer-owner-test"))) {
            assertThrows(IllegalStateException.class, () -> owner.accept(grant));
            assertEquals(0, work.get());
            assertEquals(DrawerDoctorLifecycle.State.GAMEPLAY_ADMITTED, lifecycle.state());
        }
    }

    @Test void oneGrantDispatchesOffPrimaryAndOneHydrationConsumesOriginalLease() throws Exception {
        var lifecycle = new DrawerDoctorLifecycle();
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        var grant = grant();
        var primary = Thread.currentThread();
        var tasks = new LinkedBlockingQueue<Runnable>();
        var hydrationCalls = new AtomicInteger();
        var runtimeLease = new java.util.concurrent.atomic.AtomicReference<DrawerDatabaseLease>();
        var entered = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        try (var owner = new DrawerDoctorMaintenanceOwner(lifecycle, () -> Thread.currentThread() == primary,
                tasks::add, (issued, scheduler) -> {
                    assertNotSame(primary, Thread.currentThread());
                    lifecycle.beginMaintenance();
                    entered.countDown();
                    assertTrue(proceed.await(5, TimeUnit.SECONDS));
                    var lease = DrawerDatabaseLease.acquire(db.getParent());
                    when(grant.isRetirementAcknowledged()).thenReturn(true);
                    return DrawerTextureHydrationHandoff.afterRetirement(lifecycle, lease, db,
                        DrawerDatabasePath.capture(db), grant::isRetirementAcknowledged);
                }, handoff -> {
                    assertSame(primary, Thread.currentThread());
                    hydrationCalls.incrementAndGet();
                    runtimeLease.set(handoff.claim(lifecycle, db.getParent()));
                    lifecycle.admitGameplay();
                }, failure -> fail(failure), Logger.getLogger("drawer-owner-test"))) {
            owner.accept(grant);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertThrows(IllegalStateException.class, () -> owner.accept(grant()));
            proceed.countDown();
            Runnable delivery = tasks.poll(5, TimeUnit.SECONDS);
            assertNotNull(delivery);
            delivery.run();
            delivery.run();
            assertEquals(1, hydrationCalls.get());
            assertEquals(DrawerDoctorLifecycle.State.GAMEPLAY_ADMITTED, lifecycle.state());
            assertTrue(runtimeLease.get().owns(db.getParent()));
            assertThrows(IOException.class, () -> DrawerDatabaseLease.acquire(db.getParent()));
        } finally {
            proceed.countDown();
            if (runtimeLease.get() != null) runtimeLease.get().close();
        }
    }

    @Test void cancelledQueuedHydrationNeverRunsAndReleasesUnclaimedLease() throws Exception {
        var lifecycle = new DrawerDoctorLifecycle();
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        var grant = grant();
        var tasks = new LinkedBlockingQueue<Runnable>();
        try (var owner = new DrawerDoctorMaintenanceOwner(lifecycle, () -> true, tasks::add,
                (issued, scheduler) -> {
                    lifecycle.beginMaintenance();
                    var lease = DrawerDatabaseLease.acquire(db.getParent());
                    when(grant.isRetirementAcknowledged()).thenReturn(true);
                    return DrawerTextureHydrationHandoff.afterRetirement(lifecycle, lease, db,
                        DrawerDatabasePath.capture(db), grant::isRetirementAcknowledged);
                }, handoff -> fail("Cancelled callback"), failure -> fail(failure),
                Logger.getLogger("drawer-owner-test"))) {
            owner.accept(grant);
            Runnable delivery = tasks.poll(5, TimeUnit.SECONDS);
            assertNotNull(delivery);
            owner.close();
            delivery.run();
            assertEquals(DrawerDoctorLifecycle.State.REVOKED, lifecycle.state());
            try (var another = DrawerDatabaseLease.acquire(db.getParent())) {
                assertTrue(another.owns(db.getParent()));
            }
            verify(grant, atLeastOnce()).close();
        }
    }

    @Test void workerFailureRevokesAndReportsOnPrimaryOnly() throws Exception {
        var lifecycle = new DrawerDoctorLifecycle();
        var grant = grant();
        var primary = Thread.currentThread();
        var tasks = new LinkedBlockingQueue<Runnable>();
        var failures = new AtomicInteger();
        try (var owner = new DrawerDoctorMaintenanceOwner(lifecycle, () -> Thread.currentThread() == primary,
                tasks::add, (issued, scheduler) -> { throw new IOException("fixture"); },
                handoff -> fail("Failed worker"), cause -> {
                    assertSame(primary, Thread.currentThread());
                    failures.incrementAndGet();
                }, Logger.getLogger("drawer-owner-test"))) {
            owner.accept(grant);
            Runnable notification = tasks.poll(5, TimeUnit.SECONDS);
            assertNotNull(notification);
            assertEquals(DrawerDoctorLifecycle.State.REVOKED, lifecycle.state());
            notification.run();
            assertEquals(1, failures.get());
            verify(grant).close();
        }
    }

    @Test @EnabledOnOs(OS.LINUX)
    void maintenanceBackupRetainsOriginalsAndReceiptsWithoutPruning() throws Exception {
        Path db = Files.write(directory.toRealPath().resolve("CargoStorageUnits.db"), new byte[] {1, 2, 3});
        Path receipt = db.resolveSibling(DrawerTextureStartupGuard.FILE_NAME + ".tmp");
        Files.writeString(receipt, "pending before-images");
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            Path first = DrawerDoctorMaintenanceBackup.create(db, lease, () -> true);
            Path second = DrawerDoctorMaintenanceBackup.create(db, lease, () -> true);
            assertNotEquals(first, second);
            for (Path backup : java.util.List.of(first, second)) {
                assertArrayEquals(Files.readAllBytes(db), Files.readAllBytes(backup.resolve(db.getFileName())));
                assertEquals("pending before-images", Files.readString(backup.resolve(receipt.getFileName())));
                assertTrue(Files.isRegularFile(backup.resolve("verified-before-images")));
            }
            assertEquals("pending before-images", Files.readString(receipt));
            assertThrows(IOException.class, () -> DrawerDoctorMaintenanceBackup.create(db, lease, () -> false));
            assertTrue(lease.owns(db.getParent()));
        }
    }
}

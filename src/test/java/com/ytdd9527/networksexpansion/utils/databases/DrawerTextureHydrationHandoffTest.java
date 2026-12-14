package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureHydrationHandoffTest {
    @TempDir Path directory;

    @Test void unacknowledgedGrantCannotCreateHandoff() throws Exception {
        var gate = new DrawerDoctorLifecycle();
        gate.beginMaintenance();
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            var binding = DrawerDatabasePath.capture(db);
            assertThrows(IOException.class, () ->
                DrawerTextureHydrationHandoff.afterRetirement(gate, lease, db, binding, () -> false));
            assertEquals(DrawerDoctorLifecycle.State.MAINTENANCE_RUNNING, gate.state());
            assertTrue(lease.owns(db.getParent()));
        }
    }

    @Test void wrongOwnerCannotClaimAndAbandonmentReleasesOnlyUnclaimedLease() throws Exception {
        var gate = new DrawerDoctorLifecycle();
        gate.beginMaintenance();
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent());
             var handoff = DrawerTextureHydrationHandoff.afterRetirement(gate, lease, db,
                 DrawerDatabasePath.capture(db), () -> true)) {
            assertThrows(IOException.class, () -> handoff.claim(new DrawerDoctorLifecycle(), db.getParent()));
            assertThrows(IOException.class, () -> handoff.claim(gate, Files.createDirectory(directory.resolve("other"))));
            assertEquals(DrawerDoctorLifecycle.State.MAINTENANCE_VERIFIED, gate.state());
            assertThrows(IllegalStateException.class, gate::beginDatabaseStartup);
            assertTrue(lease.owns(db.getParent()));
            handoff.close();
            assertEquals(DrawerDoctorLifecycle.State.REVOKED, gate.state());
            assertFalse(lease.owns(db.getParent()));
            assertThrows(IOException.class, () -> handoff.claim(gate, db.getParent()));
        }
    }

    @Test void newReceiptPreventsClaimAndPreservesEvidence() throws Exception {
        var gate = new DrawerDoctorLifecycle();
        gate.beginMaintenance();
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent());
             var handoff = DrawerTextureHydrationHandoff.afterRetirement(gate, lease, db,
                 DrawerDatabasePath.capture(db), () -> true)) {
            Path marker = db.resolveSibling(DrawerTextureStartupGuard.FILE_NAME + ".tmp");
            Files.writeString(marker, "unresolved");
            assertThrows(SQLException.class, () -> handoff.claim(gate, db.getParent()));
            assertEquals("unresolved", Files.readString(marker));
            assertEquals(DrawerDoctorLifecycle.State.REVOKED, gate.state());
            assertTrue(lease.owns(db.getParent()));
        }
    }

    @Test void foreignDatabaseBindingCannotCreateHandoff() throws Exception {
        var gate = new DrawerDoctorLifecycle();
        gate.beginMaintenance();
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        Path other = Files.createDirectory(directory.resolve("other")).toRealPath();
        Path foreign = Files.createFile(other.resolve("CargoStorageUnits.db"));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            assertThrows(IOException.class, () -> DrawerTextureHydrationHandoff.afterRetirement(gate, lease,
                db, DrawerDatabasePath.capture(foreign), () -> true));
            assertTrue(lease.owns(db.getParent()));
        }
    }

    @Test void reappearingAmountOrTemplateJournalRefusesHydration() throws Exception {
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        for (Path journal : java.util.List.of(DrawerRecoveryJournal.pathFor(db.getParent()),
                DrawerTemplateJournal.pathFor(db.getParent()))) {
            var gate = new DrawerDoctorLifecycle();
            gate.beginMaintenance();
            try (var lease = DrawerDatabaseLease.acquire(db.getParent());
                 var handoff = DrawerTextureHydrationHandoff.afterRetirement(gate, lease, db,
                     DrawerDatabasePath.capture(db), () -> true)) {
                Files.writeString(journal, "retain");
                assertThrows(SQLException.class, () -> handoff.claim(gate, db.getParent()));
                assertEquals("retain", Files.readString(journal));
                assertTrue(lease.owns(db.getParent()));
                assertEquals(DrawerDoctorLifecycle.State.REVOKED, gate.state());
            }
            Files.delete(journal);
        }
    }

    @Test void lostRetirementOrRevokedLifecycleCannotAdmitHydration() throws Exception {
        var gate = new DrawerDoctorLifecycle();
        gate.beginMaintenance();
        Path db = Files.createFile(directory.toRealPath().resolve("CargoStorageUnits.db"));
        var retired = new AtomicBoolean(true);
        try (var lease = DrawerDatabaseLease.acquire(db.getParent());
             var handoff = DrawerTextureHydrationHandoff.afterRetirement(gate, lease, db,
                 DrawerDatabasePath.capture(db), retired::get)) {
            retired.set(false);
            assertThrows(IOException.class, () -> handoff.claim(gate, db.getParent()));
            assertEquals(DrawerDoctorLifecycle.State.REVOKED, gate.state());
            assertTrue(lease.owns(db.getParent()));
        }
    }
}

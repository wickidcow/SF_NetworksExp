package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;

class DrawerMaintenanceCompletionFenceTest {
    @TempDir Path directory;
    private static final String GRANT = "a".repeat(64);

    @Test @EnabledOnOs(OS.LINUX)
    void interruptedCompletionRefusesOrdinaryRestartAndRequiresOriginalGrant() throws Exception {
        Path db = Files.write(directory.toRealPath().resolve("CargoStorageUnits.db"), new byte[] {1, 2, 3});
        Path marker = db.resolveSibling(DrawerMaintenanceCompletionFence.FILE_NAME);
        assertDoesNotThrow(() -> DrawerMaintenanceCompletionFence.requireClear(db.getParent()));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            var fence = DrawerMaintenanceCompletionFence.arm(db, lease, GRANT, () -> true);
            assertThrows(IOException.class, () -> fence.retire(() -> false));
            assertTrue(DrawerMaintenanceCompletionFence.isPending(db.getParent()));
            assertEquals(GRANT, Files.readString(marker));
        }
        // New lease models a stopped and restarted server, not an in-process
        // promotion of the old generation.
        assertThrows(SQLException.class, () -> DrawerMaintenanceCompletionFence.requireClear(db.getParent()));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            assertThrows(IOException.class, () -> DrawerMaintenanceCompletionFence.arm(
                db, lease, "b".repeat(64), () -> true));
            assertEquals(GRANT, Files.readString(marker));
            var resumed = DrawerMaintenanceCompletionFence.arm(db, lease, GRANT, () -> true);
            assertThrows(IOException.class, () -> resumed.retire(() -> false));
            resumed.retire(() -> true);
            assertDoesNotThrow(() -> DrawerMaintenanceCompletionFence.requireClear(db.getParent()));
            assertFalse(Files.exists(marker));
            assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(db));
        }
    }

    @Test @EnabledOnOs(OS.LINUX)
    void wrongOwnerAndPartialEvidenceAreNeverOverwritten() throws Exception {
        Path db = Files.write(directory.toRealPath().resolve("CargoStorageUnits.db"), new byte[] {4, 5, 6});
        Path marker = db.resolveSibling(DrawerMaintenanceCompletionFence.FILE_NAME);
        Files.writeString(marker, "partial");
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            assertThrows(IOException.class, () -> DrawerMaintenanceCompletionFence.arm(db, lease, GRANT, () -> true));
            assertThrows(IOException.class, () -> DrawerMaintenanceCompletionFence.arm(db, lease, GRANT, () -> false));
            assertEquals("partial", Files.readString(marker));
        }
        assertThrows(SQLException.class, () -> DrawerMaintenanceCompletionFence.requireClear(db.getParent()));
        assertArrayEquals(new byte[] {4, 5, 6}, Files.readAllBytes(db));
    }

    @Test @EnabledOnOs(OS.LINUX)
    void replacedOrLinkedReceiptCannotBeRetired() throws Exception {
        Path db = Files.write(directory.toRealPath().resolve("CargoStorageUnits.db"), new byte[] {7});
        Path marker = db.resolveSibling(DrawerMaintenanceCompletionFence.FILE_NAME);
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            var fence = DrawerMaintenanceCompletionFence.arm(db, lease, GRANT, () -> true);
            Path original = directory.resolve("original");
            Files.move(marker, original);
            Files.writeString(marker, GRANT);
            assertThrows(IOException.class, () -> fence.retire(() -> true));
            assertEquals(GRANT, Files.readString(original));
            assertEquals(GRANT, Files.readString(marker));
            Files.delete(marker);
            Files.createLink(marker, original);
            assertThrows(IOException.class, () -> DrawerMaintenanceCompletionFence.arm(db, lease, GRANT, () -> true));
            assertThrows(SQLException.class, () -> DrawerMaintenanceCompletionFence.requireClear(db.getParent()));
        }
    }

    @Test
    void anyExistingPathBlocksOrdinaryStartupEvenWhenNotAFile() throws Exception {
        Files.createDirectory(directory.resolve(DrawerMaintenanceCompletionFence.FILE_NAME));
        assertTrue(DrawerMaintenanceCompletionFence.isPending(directory));
        assertThrows(SQLException.class, () -> DrawerMaintenanceCompletionFence.requireClear(directory));
    }
}

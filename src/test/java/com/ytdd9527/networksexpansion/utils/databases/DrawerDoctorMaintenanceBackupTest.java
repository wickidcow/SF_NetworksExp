package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;

class DrawerDoctorMaintenanceBackupTest {
    @TempDir Path directory;

    @Test @EnabledOnOs(OS.LINUX)
    void retainsIndependentBeforeImagesAndReceiptsWithoutPruning() throws Exception {
        Path db = Files.write(directory.toRealPath().resolve("CargoStorageUnits.db"), new byte[] {1, 2, 3});
        Path receipt = db.resolveSibling(DrawerTextureStartupGuard.FILE_NAME + ".tmp");
        Files.writeString(receipt, "pending before-images");
        Path completion = db.resolveSibling(DrawerMaintenanceCompletionFence.FILE_NAME);
        Files.writeString(completion, "a".repeat(64));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            Path first = DrawerDoctorMaintenanceBackup.create(db, lease, () -> true);
            Path second = DrawerDoctorMaintenanceBackup.create(db, lease, () -> true);
            assertNotEquals(first, second);
            for (Path backup : java.util.List.of(first, second)) {
                assertArrayEquals(Files.readAllBytes(db), Files.readAllBytes(backup.resolve(db.getFileName())));
                assertEquals("pending before-images", Files.readString(backup.resolve(receipt.getFileName())));
                assertEquals("a".repeat(64), Files.readString(backup.resolve(completion.getFileName())));
                assertFalse(Files.isSameFile(db, backup.resolve(db.getFileName())));
                assertTrue(Files.isRegularFile(backup.resolve("verified-before-images")));
            }
            assertEquals("pending before-images", Files.readString(receipt));
            assertThrows(IOException.class, () -> DrawerDoctorMaintenanceBackup.create(db, lease, () -> false));
            assertTrue(lease.owns(db.getParent()));
        }
    }
}

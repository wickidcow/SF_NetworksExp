package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Exercise the actual host filesystem. A missing Windows native binding or hard-link failure must fail CI. */
@EnabledOnOs({OS.WINDOWS, OS.LINUX})
class DrawerSqlWindowsFileTest {
    private static final String DATABASE = "CargoStorageUnits.db";
    private static final String MARKER = "verified-before-images";
    @TempDir Path temporary;

    private Path directory() throws IOException {
        return Files.createDirectory(temporary.resolve("drawers \u03a9")).toRealPath();
    }

    private static DrawerDatabaseLease acquire(Path directory) throws IOException {
        return DrawerDatabasePath.windows()
            ? DrawerDatabaseLease.acquire(directory, DrawerWindowsFile::identity)
            : DrawerDatabaseLease.acquire(directory);
    }

    @Test
    void equalBytesAndTimestampsCannotSubstituteForTheOriginalFile() throws Exception {
        Path dir = directory();
        Path db = Files.writeString(dir.resolve(DATABASE), "same before image");
        var original = DrawerDatabasePath.capture(db);
        assertTrue(original.isCurrent());
        Path saved = Files.move(db, dir.resolve("original.db"));
        Files.copy(saved, db, StandardCopyOption.COPY_ATTRIBUTES);
        assertEquals(-1L, Files.mismatch(saved, db));
        assertNotEquals(original.fileKey(), DrawerDatabasePath.capture(db).fileKey());
        assertFalse(original.isCurrent());
        Files.delete(db);
        Files.move(saved, db);
        assertEquals(original.fileKey(), DrawerDatabasePath.capture(db).fileKey());
        assertFalse(original.isCurrent(), "Observed replacement must permanently revoke the original binding");
    }

    @Test
    void hardLinksInvalidateTheDatabaseAndEverySidecar() throws Exception {
        Path dir = directory();
        Path db = Files.writeString(dir.resolve(DATABASE), "main");
        for (String suffix : List.of("", "-wal", "-shm", "-journal")) {
            Path file = suffix.isEmpty() ? db : Files.writeString(dir.resolve(DATABASE + suffix), suffix);
            var bound = DrawerDatabasePath.capture(db);
            assertTrue(bound.isCurrent());
            Path alias = Files.createLink(dir.resolve("alias"), file);
            assertThrows(IOException.class, () -> DrawerDatabasePath.capture(db), "Accepted linked " + file);
            assertFalse(bound.isCurrent());
            Files.delete(alias);
            assertFalse(bound.isCurrent());
            assertTrue(DrawerDatabasePath.capture(db).isCurrent());
        }
    }

    @Test
    void linkedLockIsRefusedAndOnlyTheCurrentExclusiveOwnerCanBackUp() throws Exception {
        Path dir = directory();
        Path db = Files.writeString(dir.resolve(DATABASE), "retained");
        Path lock = Files.createFile(dir.resolve(DrawerDatabaseLease.FILE_NAME));
        Path alias = Files.createLink(dir.resolve("lock-alias"), lock);
        assertThrows(IOException.class, () -> acquire(dir));
        Files.delete(alias);
        Path foreign = Files.createDirectory(dir.resolve("other"));
        var current = acquire(dir);
        try (current; var other = acquire(foreign)) {
            assertTrue(current.owns(dir));
            assertThrows(IOException.class, () -> acquire(dir));
            assertThrows(IOException.class, () -> DrawerDoctorMaintenanceBackup.create(db, other, () -> true));
            assertThrows(IOException.class, () -> DrawerDoctorMaintenanceBackup.create(db, current, () -> false));
            assertTrue(current.owns(dir));
        }
        assertFalse(current.owns(dir));
        assertThrows(IOException.class, () -> DrawerDoctorMaintenanceBackup.create(db, current, () -> true));
        assertTrue(Files.notExists(dir.resolve("doctor-drawer-backups")));
        assertEquals("retained", Files.readString(db));
        try (var next = acquire(dir)) {
            assertTrue(next.owns(dir));
        }
    }

    @Test
    void independentBackupsRetainSidecarsAndRecoveryEvidenceAcrossPasses() throws Exception {
        Path dir = directory();
        Path db = dir.resolve(DATABASE);
        // Byte fixtures only. No SQLite connection may consume or clean up this interrupted set.
        List<String> names = List.of(DATABASE, DATABASE + "-wal", DATABASE + "-shm", DATABASE + "-journal",
            DrawerRecoveryJournal.FILE_NAME, DrawerTemplateJournal.FILE_NAME + ".tmp",
            DrawerTextureStartupGuard.FILE_NAME + ".tmp", DrawerMaintenanceCompletionFence.FILE_NAME);
        for (String name : names) Files.writeString(dir.resolve(name), "original-" + name);
        try (var owner = acquire(dir)) {
            Path first = DrawerDoctorMaintenanceBackup.create(db, owner, () -> true);
            Files.writeString(db, "next main");
            Path second = DrawerDoctorMaintenanceBackup.create(db, owner, () -> true);
            Path root = dir.resolve("doctor-drawer-backups");
            try (var children = Files.list(root)) {
                assertEquals(Set.of(first, second), children.collect(Collectors.toSet()));
            }
            for (Path backup : List.of(first, second)) {
                assertTrue(backup.getFileName().toString().startsWith("pass-"));
                assertTrue(Files.isRegularFile(backup.resolve(MARKER)));
                assertEquals(0, Files.size(backup.resolve(MARKER)));
                for (String name : names) {
                    Path copy = backup.resolve(name);
                    assertFalse(Files.isSameFile(dir.resolve(name), copy));
                    String expected = backup.equals(second) && name.equals(DATABASE) ? "next main" : "original-" + name;
                    assertEquals(expected, Files.readString(copy));
                }
            }
            assertTrue(owner.owns(dir));
            assertEquals("next main", Files.readString(db));
        }
    }

    @Test @EnabledOnOs(OS.WINDOWS)
    void nativeIdentitySurvivesRenameAndRejectsNonFilesAndAliases() throws Exception {
        assertTrue(DrawerDatabasePath.windows());
        Path dir = directory();
        Path db = Files.writeString(dir.resolve(DATABASE), "before");
        Object key = DrawerWindowsFile.identity(db);
        assertNotNull(key);
        assertEquals(key, DrawerDatabasePath.capture(db).fileKey());
        Path moved = Files.move(db, dir.resolve("renamed"));
        assertEquals(key, DrawerWindowsFile.identity(moved));
        assertThrows(IOException.class, () -> DrawerWindowsFile.identity(db));
        assertThrows(IOException.class, () -> DrawerWindowsFile.identity(dir));
        Path alias = Files.createLink(db, moved);
        assertThrows(IOException.class, () -> DrawerWindowsFile.identity(alias));
        assertThrows(IOException.class, () -> DrawerWindowsFile.identity(moved));
    }

    @Test @EnabledOnOs(OS.WINDOWS)
    void nativePublicationNeverOverwritesOrMovesAcrossParents() throws Exception {
        Path root = directory();
        Path staged = Files.createDirectory(root.resolve(".staging-test"));
        Path published = Files.createDirectory(root.resolve("pass-existing"));
        Path other = Files.createDirectory(root.resolve("other")).resolve("pass-foreign");
        Files.writeString(staged.resolve(DATABASE), "incoming");
        Files.writeString(published.resolve(DATABASE), "existing");
        assertThrows(IOException.class, () -> DrawerWindowsFile.publishBackup(staged, published));
        assertThrows(IOException.class, () -> DrawerWindowsFile.publishBackup(staged, other));
        assertTrue(Files.notExists(other));
        assertEquals("existing", Files.readString(published.resolve(DATABASE)));
        assertEquals("incoming", Files.readString(staged.resolve(DATABASE)));
    }
}

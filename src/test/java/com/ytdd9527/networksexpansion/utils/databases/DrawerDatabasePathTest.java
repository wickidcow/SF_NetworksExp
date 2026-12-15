package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DrawerDatabasePathTest {
    @TempDir Path temp;

    @Test void startupAllowsNewDatabaseButNeverCreatesItOrOverwritesOrphanSidecar() throws Exception {
        Path db = temp.toRealPath().resolve("CargoStorageUnits.db");
        Path wal = db.resolveSibling("CargoStorageUnits.db-wal");
        DrawerDatabasePath.requireStartup(db);
        assertFalse(Files.exists(db));
        assertThrows(IOException.class, () -> DrawerDatabasePath.capture(db));
        Files.write(wal, new byte[] {1, 2});
        assertThrows(IOException.class, () -> DrawerDatabasePath.requireStartup(db));
        assertArrayEquals(new byte[] {1, 2}, Files.readAllBytes(wal));
        assertFalse(Files.exists(db));
    }

    @Test void hardLinkedDatabaseAndSidecarsRefuseBothStartupAndAnExistingBinding() throws Exception {
        assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("unix"));
        Path db = temp.toRealPath().resolve("CargoStorageUnits.db");
        Files.write(db, new byte[] {1, 2, 3});
        Path other = Files.createDirectory(temp.resolve("other")).toRealPath();
        Path alias = other.resolve(db.getFileName());
        var bound = DrawerDatabasePath.capture(db);
        Files.createLink(alias, db);
        assertThrows(IOException.class, () -> DrawerDatabasePath.requireStartup(db));
        assertThrows(IOException.class, () -> DrawerDatabasePath.requireStartup(alias));
        assertThrows(IOException.class, () -> DrawerDatabasePath.capture(db));
        assertFalse(bound.isCurrent());
        assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(alias));
        Files.delete(alias);
        assertFalse(bound.isCurrent());
        for (String suffix : List.of("-wal", "-shm", "-journal")) {
            Path sidecar = db.resolveSibling(db.getFileName() + suffix);
            Path foreign = other.resolve(sidecar.getFileName());
            Files.write(sidecar, new byte[] {4});
            var fresh = DrawerDatabasePath.capture(db);
            assertTrue(fresh.isCurrent());
            Files.createLink(foreign, sidecar);
            assertThrows(IOException.class, () -> DrawerDatabasePath.requireStartup(db));
            assertFalse(fresh.isCurrent());
            assertArrayEquals(new byte[] {4}, Files.readAllBytes(foreign));
            Files.delete(foreign);
            Files.delete(sidecar);
            assertFalse(fresh.isCurrent());
        }
        assertTrue(DrawerDatabasePath.capture(db).isCurrent());
    }

    @Test void replacementLatchesLossEvenIfOriginalPathReturns() throws Exception {
        Path db = temp.toRealPath().resolve("CargoStorageUnits.db");
        Path old = db.resolveSibling("original");
        Files.write(db, new byte[] {1});
        var bound = DrawerDatabasePath.capture(db);
        Files.move(db, old);
        Files.write(db, new byte[] {2});
        assertFalse(bound.isCurrent());
        Files.delete(db);
        Files.move(old, db);
        assertFalse(bound.isCurrent());
        assertArrayEquals(new byte[] {1}, Files.readAllBytes(db));
        assertTrue(DrawerDatabasePath.capture(db).isCurrent());
    }

    @Test void linkedSidecarAndMainFileAreRefused() throws Exception {
        assumeTrue(temp.getFileSystem().supportedFileAttributeViews().contains("unix"));
        Path db = temp.toRealPath().resolve("CargoStorageUnits.db");
        Path foreign = db.resolveSibling("foreign");
        Files.write(foreign, new byte[] {9});
        Files.createSymbolicLink(db, foreign);
        assertThrows(IOException.class, () -> DrawerDatabasePath.requireStartup(db));
        Files.delete(db);
        Files.write(db, new byte[] {1});
        Path wal = db.resolveSibling("CargoStorageUnits.db-wal");
        Files.createSymbolicLink(wal, foreign);
        assertThrows(IOException.class, () -> DrawerDatabasePath.capture(db));
        assertArrayEquals(new byte[] {9}, Files.readAllBytes(foreign));
    }

    @Test void migrationRefusesWrongClosedOrUnauthorizedLeaseBeforeOpeningSql() throws Exception {
        Path dir = temp.toRealPath();
        Path db = dir.resolve("CargoStorageUnits.db");
        Files.write(db, new byte[] {1});
        Path foreign = Files.createDirectory(dir.resolve("foreign"));
        DrawerTextureTransaction.ConnectionFactory forbidden = () -> {
            throw new AssertionError("SQL opened before admission");
        };
        try (var wrong = DrawerDatabaseLease.acquire(foreign);
             var correct = DrawerDatabaseLease.acquire(dir)) {
            assertThrows(SQLException.class, () -> DrawerTextureTransaction.migrate(forbidden, wrong, () -> true,
                db, "a".repeat(64), List.of()));
            assertThrows(SQLException.class, () -> DrawerTextureTransaction.migrate(forbidden, correct, () -> false,
                db, "a".repeat(64), List.of()));
        }
        var closed = DrawerDatabaseLease.acquire(dir);
        closed.close();
        assertThrows(SQLException.class, () -> DrawerTextureTransaction.migrate(forbidden, closed, () -> true,
            db, "a".repeat(64), List.of()));
        assertArrayEquals(new byte[] {1}, Files.readAllBytes(db));
        assertFalse(Files.exists(dir.resolve(DrawerTextureReceipt.FILE_NAME)));
    }
}

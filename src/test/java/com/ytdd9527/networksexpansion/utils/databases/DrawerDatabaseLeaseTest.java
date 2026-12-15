package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DrawerDatabaseLeaseTest {
    @TempDir Path directory;

    @Test
    void refusesSecondOwnerAndRetainsLockPathAfterRelease() throws Exception {
        Path database = directory.resolve("CargoStorageUnits.db");
        byte[] original = {1, 4, 9};
        Files.write(database, original);
        try (DrawerDatabaseLease first = DrawerDatabaseLease.acquire(directory)) {
            assertTrue(first.owns(directory));
            assertThrows(IOException.class, () -> DrawerDatabaseLease.acquire(directory));
            assertTrue(first.owns(directory));
            assertArrayEquals(original, Files.readAllBytes(database));
        }
        assertTrue(Files.isRegularFile(directory.resolve(DrawerDatabaseLease.FILE_NAME)));
        try (DrawerDatabaseLease second = DrawerDatabaseLease.acquire(directory)) {
            assertTrue(second.owns(directory));
        }
        assertArrayEquals(original, Files.readAllBytes(database));
    }

    @Test
    void invalidLockPathDoesNotLeavePhantomOwner() throws Exception {
        Path lock = Files.createDirectory(directory.resolve(DrawerDatabaseLease.FILE_NAME));
        assertThrows(IOException.class, () -> DrawerDatabaseLease.acquire(directory));
        Files.delete(lock);
        try (DrawerDatabaseLease owner = DrawerDatabaseLease.acquire(directory)) {
            assertTrue(owner.owns(directory));
        }
    }

    @Test
    void independentDirectoriesHaveIndependentOwners() throws Exception {
        Path other = Files.createDirectory(directory.resolve("other"));
        try (DrawerDatabaseLease first = DrawerDatabaseLease.acquire(directory);
             DrawerDatabaseLease second = DrawerDatabaseLease.acquire(other)) {
            assertTrue(first.owns(directory));
            assertFalse(first.owns(other));
            assertTrue(second.owns(other));
            assertFalse(second.owns(directory));
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void replacedLockCannotRetainOrRegainObservedOwnership() throws Exception {
        Path lock = directory.resolve(DrawerDatabaseLease.FILE_NAME);
        Path original = directory.resolve("original-lock");
        Path database = directory.resolve("CargoStorageUnits.db");
        byte[] before = {1, 4, 9};
        Files.write(database, before);
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertTrue(lease.owns(directory));
            assertFalse(lease.owns(Files.createDirectory(directory.resolve("other"))));
            assertTrue(lease.owns(directory));
            Files.move(lock, original);
            Files.createFile(lock);
            assertFalse(lease.owns(directory));
            Files.delete(lock);
            Files.move(original, lock);
            assertFalse(lease.owns(directory));
            assertThrows(IOException.class, () -> DrawerDatabaseLease.acquire(directory));
            assertArrayEquals(before, Files.readAllBytes(database));
        }
        try (var newLease = DrawerDatabaseLease.acquire(directory)) {
            assertTrue(newLease.owns(directory));
        }
        assertArrayEquals(before, Files.readAllBytes(database));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void missingLockCannotRegainObservedOwnershipWhenRestored() throws Exception {
        Path lock = directory.resolve(DrawerDatabaseLease.FILE_NAME);
        Path original = directory.resolve("original-lock");
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            Files.move(lock, original);
            assertFalse(lease.owns(directory));
            Files.move(original, lock);
            assertFalse(lease.owns(directory));
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void hardLinkedOwnerRefusalDoesNotReleaseOriginalProcessLock() throws Exception {
        Path other = Files.createDirectory(directory.resolve("other"));
        Path lock = directory.resolve(DrawerDatabaseLease.FILE_NAME);
        Path alias = other.resolve(DrawerDatabaseLease.FILE_NAME);
        Path database = directory.resolve("CargoStorageUnits.db");
        byte[] before = {1, 4, 9};
        Files.write(database, before);
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertEquals(10, externalLockAttempt(lock));
            Files.createLink(alias, lock);
            try {
                assertThrows(IOException.class, () -> DrawerDatabaseLease.acquire(other));
            } finally {
                Files.delete(alias);
            }
            assertTrue(lease.owns(directory));
            // isValid() alone is insufficient: on POSIX the rejected channel
            // can release the first lock even though Java still reports it valid.
            assertEquals(10, externalLockAttempt(lock));
            assertArrayEquals(before, Files.readAllBytes(database));
        }
        assertEquals(11, externalLockAttempt(lock));
        try (var first = DrawerDatabaseLease.acquire(directory);
             var second = DrawerDatabaseLease.acquire(other)) {
            assertTrue(first.owns(directory));
            assertTrue(second.owns(other));
        }
        assertArrayEquals(before, Files.readAllBytes(database));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void observedHardLinkLossCannotBeReversedByRemovingAlias() throws Exception {
        Path lock = directory.resolve(DrawerDatabaseLease.FILE_NAME);
        Path alias = directory.resolve("alias");
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            Files.createLink(alias, lock);
            assertFalse(lease.owns(directory));
            Files.delete(alias);
            assertFalse(lease.owns(directory));
            assertEquals(10, externalLockAttempt(lock));
        }
        assertEquals(11, externalLockAttempt(lock));
    }

    private static int externalLockAttempt(Path lock) throws Exception {
        Path javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java");
        Path classes = Path.of(ExternalDrawerLockProbe.class.getProtectionDomain()
            .getCodeSource().getLocation().toURI());
        Process child = new ProcessBuilder(javaExecutable.toString(), "-cp", classes.toString(),
            ExternalDrawerLockProbe.class.getName(), lock.toString()).inheritIO().start();
        try {
            assertTrue(child.waitFor(10, java.util.concurrent.TimeUnit.SECONDS), "Child lock probe timed out");
            return child.exitValue();
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
    }
}

/** JDK-only child process; never imports JUnit or opens the database. */
final class ExternalDrawerLockProbe {
    public static void main(String[] args) throws Exception {
        try (var channel = java.nio.channels.FileChannel.open(Path.of(args[0]),
                java.nio.file.StandardOpenOption.WRITE)) {
            var lock = channel.tryLock();
            if (lock == null) System.exit(10);
            lock.release();
        }
        System.exit(11);
    }
}

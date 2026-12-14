package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Independent, non-pruning backup for an exclusive pre-hydration Doctor pass. */
final class DrawerDoctorMaintenanceBackup {
    private static final String ROOT = "doctor-drawer-backups";
    private static final String COMPLETE = "verified-before-images";
    private DrawerDoctorMaintenanceBackup() { }

    static Path create(Path database, DrawerDatabaseLease lease, BooleanSupplier current) throws IOException {
        Objects.requireNonNull(current);
        Path directory = database.getParent();
        var binding = DrawerDatabasePath.capture(database);
        BooleanSupplier owned = () -> !Thread.currentThread().isInterrupted()
            && current.getAsBoolean() && lease.owns(directory) && binding.isCurrent();
        requireOwner(owned);
        Path root = directory.resolve(ROOT);
        if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(root);
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || !root.equals(root.toRealPath())) {
            throw new IOException("Unsafe Networks Doctor backup directory");
        }
        boolean windows = DrawerDatabasePath.windows();
        if (!windows) DrawerTextureReceiptFiles.forceDirectory(directory);
        Path target = Files.createTempDirectory(root, windows ? ".staging-" : "pass-");
        Map<Path, Original> originals = new LinkedHashMap<>();
        String dbName = database.getFileName().toString();
        String texture = DrawerTextureStartupGuard.FILE_NAME;
        for (String name : List.of(dbName, dbName + "-wal", dbName + "-shm", dbName + "-journal",
                DrawerRecoveryJournal.FILE_NAME, DrawerRecoveryJournal.FILE_NAME + ".tmp",
                DrawerTemplateJournal.FILE_NAME, DrawerTemplateJournal.FILE_NAME + ".tmp",
                texture, texture + ".tmp", DrawerMaintenanceCompletionFence.FILE_NAME)) {
            Path source = directory.resolve(name);
            requireOwner(owned);
            if (!source.equals(database) && Files.notExists(source, LinkOption.NOFOLLOW_LINKS)) {
                originals.put(source, null);
                continue;
            }
            var before = ordinary(source);
            Path copy = target.resolve(name);
            Files.copy(source, copy, LinkOption.NOFOLLOW_LINKS);
            try (var out = FileChannel.open(copy, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                out.force(true);
            }
            requireUnchanged(source, before, copy);
            originals.put(source, before);
        }
        for (var entry : originals.entrySet()) {
            requireOwner(owned);
            if (entry.getValue() == null) {
                if (!Files.notExists(entry.getKey(), LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Drawer recovery evidence appeared during backup");
                }
            } else {
                requireUnchanged(entry.getKey(), entry.getValue(), target.resolve(entry.getKey().getFileName()));
            }
        }
        if (!windows) {
            DrawerTextureReceiptFiles.forceDirectory(target);
            DrawerTextureReceiptFiles.forceDirectory(root);
        }
        requireOwner(owned);
        // A partial directory is never represented as a verified backup. No
        // existing backup or original receipt is deleted, even on failure.
        try (var marker = FileChannel.open(target.resolve(COMPLETE),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            marker.force(true);
        }
        if (windows) {
            // Publish the entire verified set together. Never switch a failed
            // file-receipt operation over to this Windows-only path.
            requireOwner(owned);
            Path published = root.resolve("pass-" + java.util.UUID.randomUUID());
            DrawerWindowsFile.publishBackup(target, published);
            target = published;
            for (var entry : originals.entrySet()) {
                requireOwner(owned);
                Path copy = target.resolve(entry.getKey().getFileName());
                if (entry.getValue() != null) {
                    requireUnchanged(entry.getKey(), entry.getValue(), copy);
                } else if (!Files.notExists(entry.getKey(), LinkOption.NOFOLLOW_LINKS)
                        || !Files.notExists(copy, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Unexpected Networks Doctor backup evidence");
                }
            }
            if (ordinary(target.resolve(COMPLETE)).size() != 0) throw new IOException("Invalid backup marker");
        } else {
            DrawerTextureReceiptFiles.forceDirectory(target);
        }
        requireOwner(owned);
        return target;
    }

    private record Original(Object fileKey, long size, java.nio.file.attribute.FileTime lastModifiedTime) { }

    private static Original ordinary(Path source) throws IOException {
        var attrs = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        Object key = DrawerDatabasePath.windows() ? DrawerWindowsFile.identity(source) : attrs.fileKey();
        if (!attrs.isRegularFile() || key == null) {
            throw new IOException("Drawer backup source has no ordinary file identity: " + source.getFileName());
        }
        return new Original(key, attrs.size(), attrs.lastModifiedTime());
    }

    private static void requireUnchanged(Path source, Original before, Path copy) throws IOException {
        var copied = ordinary(copy);
        if (before.fileKey().equals(copied.fileKey()) || before.size() != copied.size()
                || Files.mismatch(source, copy) != -1L) {
            throw new IOException("Drawer backup bytes or independent copy differ: " + source.getFileName());
        }
        var after = ordinary(source);
        if (!before.fileKey().equals(after.fileKey()) || before.size() != after.size()
                || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
            throw new IOException("Drawer backup source changed: " + source.getFileName());
        }
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException {
        if (!owned.getAsBoolean()) throw new IOException("Networks Doctor backup ownership lost");
    }
}

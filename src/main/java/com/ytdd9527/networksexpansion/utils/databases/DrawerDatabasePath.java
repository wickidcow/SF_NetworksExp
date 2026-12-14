package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Objects;

/** Cooperative path admission for the SQLite main file and its path-specific sidecars. */
final class DrawerDatabasePath {
    private static final String NAME = "CargoStorageUnits.db";
    private static final List<String> SIDECARS = List.of("-wal", "-shm", "-journal");
    private final Path database;
    private final Object fileKey;
    private boolean lost;

    private DrawerDatabasePath(Path database, Object fileKey) {
        this.database = database;
        this.fileKey = fileKey;
    }

    static boolean windows() {
        return java.io.File.separatorChar == '\\';
    }

    static void requireStartup(Path database) throws IOException {
        inspect(database, false);
    }

    static DrawerDatabasePath capture(Path database) throws IOException {
        Object key = inspect(database, true);
        if (key == null) throw new IOException("Stable drawer database file identity unavailable");
        return new DrawerDatabasePath(database, key);
    }

    Object fileKey() {
        return fileKey;
    }

    synchronized boolean isCurrent() {
        if (lost) return false;
        try {
            if (Objects.equals(fileKey, inspect(database, true))) return true;
        } catch (IOException | RuntimeException failure) {
            // Refuse an inaccessible or ambiguous observation below.
        }
        lost = true;
        return false;
    }

    private static Object inspect(Path database, boolean required) throws IOException {
        Path directory = database.getParent();
        if (directory == null || !NAME.equals(database.getFileName().toString())
            || !database.equals(database.toAbsolutePath().normalize())
            || !directory.equals(directory.toRealPath())) {
            throw new IOException("Unexpected or aliased drawer database path");
        }
        boolean missing = Files.notExists(database, LinkOption.NOFOLLOW_LINKS);
        if (required && missing) throw new IOException("Missing drawer database");
        Object key = missing ? null : ordinaryFileKey(database, required);
        for (String suffix : SIDECARS) {
            Path sidecar = database.resolveSibling(NAME + suffix);
            if (!Files.notExists(sidecar, LinkOption.NOFOLLOW_LINKS)) {
                if (missing) throw new IOException("Orphan drawer database sidecar: " + suffix);
                ordinaryFileKey(sidecar, required);
            }
        }
        return key;
    }

    private static Object ordinaryFileKey(Path file, boolean requireIdentity) throws IOException {
        if (requireIdentity && windows()) return DrawerWindowsFile.identity(file);
        // SQLite identifies WAL/SHM/journal files by path, not main-file inode.
        // Two hard-linked main names can use independent WALs even with distinct
        // valid directory leases. Reject aliases before SQLite is opened.
        if (file.getFileSystem().supportedFileAttributeViews().contains("unix")) {
            var attrs = Files.readAttributes(file, "unix:isRegularFile,fileKey,nlink", LinkOption.NOFOLLOW_LINKS);
            if (!Boolean.TRUE.equals(attrs.get("isRegularFile"))
                || !Integer.valueOf(1).equals(attrs.get("nlink")) || attrs.get("fileKey") == null) {
                throw new IOException("Drawer database file is not a singly linked ordinary file: " + file.getFileName());
            }
            return attrs.get("fileKey");
        }
        var attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile()) throw new IOException("Drawer database file is not an ordinary file: " + file.getFileName());
        // Non-Unix providers expose no portable link count. This is not a proof
        // against hard-link aliases there, or against non-cooperating races.
        return attrs.fileKey();
    }
}

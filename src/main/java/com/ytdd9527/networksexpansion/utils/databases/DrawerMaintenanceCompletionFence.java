package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Addon-owned startup blocker spanning the core's retirement acknowledgement
 * and the final independent drawer ledger readback. A crash in that interval
 * must not admit gameplay merely because the core's pending marker is absent.
 * This marker does not authorize SQL, supply a grant, or prove any item repair.
 */
final class DrawerMaintenanceCompletionFence {
    static final String FILE_NAME = "CargoStorageUnits.doctor-completion.pending";
    private final Path database;
    private final Path marker;
    private final DrawerDatabaseLease lease;
    private final DrawerDatabasePath binding;
    private final byte[] authorization;
    private final Object fileKey;

    private DrawerMaintenanceCompletionFence(Path database, DrawerDatabaseLease lease,
            DrawerDatabasePath binding, byte[] authorization, Object fileKey) {
        this.database = database;
        this.marker = database.resolveSibling(FILE_NAME);
        this.lease = lease;
        this.binding = binding;
        this.authorization = authorization;
        this.fileKey = fileKey;
    }

    static boolean isPending(Path directory) {
        try {
            return !Files.notExists(directory.resolve(FILE_NAME), LinkOption.NOFOLLOW_LINKS);
        } catch (SecurityException inaccessible) {
            return true;
        }
    }

    /** Ordinary DataSource only; the exclusive recovery worker must not use this check. */
    static void requireClear(Path directory) throws SQLException {
        if (isPending(directory)) {
            throw new SQLException("Unresolved Networks Doctor completion receipt; resume the original "
                + "maintenance checkpoint before ordinary database startup");
        }
    }

    static DrawerMaintenanceCompletionFence arm(Path database, DrawerDatabaseLease lease,
            String authorization, BooleanSupplier current) throws IOException {
        Objects.requireNonNull(current);
        if (authorization == null || !authorization.matches("[0-9a-f]{64}")) {
            throw new IOException("Invalid Networks Doctor completion authorization");
        }
        Path db = database.toAbsolutePath().normalize();
        Path directory = db.getParent();
        var binding = DrawerDatabasePath.capture(db);
        BooleanSupplier owned = () -> current.getAsBoolean() && lease.owns(directory) && binding.isCurrent();
        requireOwner(owned);
        byte[] bytes = authorization.getBytes(StandardCharsets.US_ASCII);
        Path marker = directory.resolve(FILE_NAME);
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        if (Files.notExists(marker, LinkOption.NOFOLLOW_LINKS)) {
            // A partial/crashed write remains a startup blocker. Never replace
            // it with a new grant or infer completion from malformed contents.
            try (var file = FileChannel.open(marker, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer payload = ByteBuffer.wrap(bytes);
                while (payload.hasRemaining()) file.write(payload);
                file.force(true);
            }
        }
        Object key = exact(marker, bytes);
        requireOwner(owned);
        try (var file = FileChannel.open(marker, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            file.force(true);
        }
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        if (!key.equals(exact(marker, bytes))) throw new IOException("Drawer completion receipt identity changed");
        return new DrawerMaintenanceCompletionFence(db, lease, binding, bytes, key);
    }

    /**
     * Call only after the worker returned from its final independent ledger
     * readback AND the same core grant acknowledged retirement. The active SQL
     * authorization has ended; this only retires the addon's startup blocker.
     */
    void retire(BooleanSupplier finalReadbackAndRetirement) throws IOException {
        BooleanSupplier owned = () -> finalReadbackAndRetirement.getAsBoolean()
            && lease.owns(database.getParent()) && binding.isCurrent();
        requireOwner(owned);
        if (!fileKey.equals(exact(marker, authorization))) {
            throw new IOException("Drawer completion receipt identity changed before retirement");
        }
        requireOwner(owned);
        Files.delete(marker);
        DrawerTextureReceiptFiles.forceDirectory(database.getParent());
        requireOwner(owned);
        if (isPending(database.getParent())) throw new IOException("Drawer completion receipt retirement not verified");
    }

    private static Object exact(Path marker, byte[] expected) throws IOException {
        var before = ordinary(marker);
        if (before.size() != expected.length) throw new IOException("Invalid drawer completion receipt length");
        try (var in = Files.newInputStream(marker, LinkOption.NOFOLLOW_LINKS)) {
            if (!Arrays.equals(expected, in.readNBytes(expected.length + 1))) {
                throw new IOException("Drawer completion receipt belongs to another checkpoint or is corrupt");
            }
        }
        var after = ordinary(marker);
        if (!before.fileKey().equals(after.fileKey()) || before.size() != after.size()
                || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
            throw new IOException("Drawer completion receipt changed during verification");
        }
        return before.fileKey();
    }

    private static BasicFileAttributes ordinary(Path marker) throws IOException {
        var attrs = Files.readAttributes(marker, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile() || attrs.fileKey() == null) {
            throw new IOException("Drawer completion receipt is not an ordinary, identifiable file");
        }
        if (marker.getFileSystem().supportedFileAttributeViews().contains("unix")
                && !Integer.valueOf(1).equals(Files.getAttribute(marker, "unix:nlink", LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Linked drawer completion receipt");
        }
        return attrs;
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException {
        if (!owned.getAsBoolean()) throw new IOException("Drawer completion receipt owner or proof lost");
    }
}

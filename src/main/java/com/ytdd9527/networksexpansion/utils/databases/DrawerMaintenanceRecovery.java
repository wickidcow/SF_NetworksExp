package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Reconcile one complete active receipt from the ORIGINAL verified numeric
 * grant. This does not replay, reverse, compensate, or initiate any SQL write.
 *
 * <p>The recovery owner must already hold an exclusive cooperative lease and
 * a current matching Doctor authorization. It selects only on-disk receipt
 * shapes supported by the existing independently verified recovery routines;
 * all SQL decisions, WAL durability and archive retirement are then rechecked
 * by those routines. Mixed/foreign ledgers or invalid links remain blocked.
 */
final class DrawerMaintenanceRecovery {
    private DrawerMaintenanceRecovery() {}

    static boolean reconcileActive(
            DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease,
            BooleanSupplier authorizationCurrent,
            Path database,
            String authorization) throws SQLException, IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(lease);
        Objects.requireNonNull(authorizationCurrent);
        Objects.requireNonNull(database);
        Objects.requireNonNull(authorization);
        Path db = database.toAbsolutePath().normalize();
        if (db.getParent() == null || !"CargoStorageUnits.db".equals(db.getFileName().toString())) {
            throw new IOException("Unexpected Networks drawer database path");
        }
        Path directory = db.getParent();
        DrawerDatabasePath binding = DrawerDatabasePath.capture(db);
        BooleanSupplier owned = () -> authorizationCurrent.getAsBoolean()
                && lease.owns(directory) && binding.isCurrent() && authorizationCurrent.getAsBoolean();
        if (!owned.getAsBoolean()) {
            throw new SQLException("Drawer recovery grant or database owner is unavailable");
        }
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path temporary = receipt.resolveSibling(receipt.getFileName() + ".tmp");
        if (!Files.notExists(temporary, LinkOption.NOFOLLOW_LINKS)) {
            reconcileTemporary(factory, lease, owned, db, authorization, receipt, temporary);
            DrawerTextureStartupGuard.requireClear(directory);
            if (!owned.getAsBoolean()) throw new SQLException("Drawer recovery owner lost after marker retirement");
            return true;
        }
        if (Files.notExists(receipt, LinkOption.NOFOLLOW_LINKS)) {
            DrawerTextureStartupGuard.requireClear(directory);
            if (!owned.getAsBoolean()) throw new SQLException("Drawer recovery owner lost before first pass");
            return false;
        }
        if (!Files.isRegularFile(receipt, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid active drawer receipt; preserve all evidence");
        }
        DrawerTextureRowUpdate.ReceiptState state;
        try (var connection = DrawerDatabaseConnection.verifyOpened(factory.open(), db, owned)) {
            try (var sql = connection.createStatement()) {
                sql.execute("PRAGMA main.synchronous = FULL");
            }
            connection.setAutoCommit(false);
            try {
                if (!owned.getAsBoolean()) throw new SQLException("Drawer recovery lost its original grant");
                state = DrawerTextureReceipt.inspect(connection, db, receipt,
                        DrawerRecoveryJournal.pathFor(directory),
                        DrawerTemplateJournal.pathFor(directory), authorization);
                if (!owned.getAsBoolean()) throw new SQLException("Drawer recovery lost its original grant");
            } finally {
                connection.rollback();
            }
        }
        if (state != DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE
                && state != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
            throw new SQLException("Drawer receipt does not prove a complete before/after database state");
        }
        // Resolve performs a NEW transaction readback, forces/checkpoints WAL,
        // reclassifies the exact receipt, and only then archives its original
        // bytes. No SQL UPDATE or template reconstruction is permitted.
        DrawerTextureReceiptRecovery.resolve(factory, lease, owned, db, authorization, state);
        DrawerTextureStartupGuard.requireClear(directory);
        if (!owned.getAsBoolean()) throw new SQLException("Drawer recovery owner lost after receipt retirement");
        return true;
    }

    /**
     * A temporary receipt is not itself a command to replay or retire SQL.
     * Select only a known filesystem shape, then delegate the *entire* durable
     * database and archival proof to the existing explicit recovery APIs.
     *
     * <p>Unusual hardlinks, foreign/missing archives, swapped bytes, invalid
     * grants and ambiguous SQL state fail inside those APIs, preserving the
     * startup-blocking evidence for manual restoration.
     */
    private static void reconcileTemporary(
            DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease,
            BooleanSupplier owned,
            Path db,
            String authorization,
            Path active,
            Path marker) throws SQLException, IOException {
        if (!owned.getAsBoolean()
                || !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid or unowned interrupted drawer receipt marker");
        }
        boolean activeMissing = Files.notExists(active, LinkOption.NOFOLLOW_LINKS);
        if (!activeMissing && !Files.isRegularFile(active, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid active drawer receipt beside temporary evidence");
        }
        if (activeMissing) {
            // An archived committed marker has a known SHA256-named sibling.
            // Do not trust that sibling's bytes or links: the lower resolver
            // validates its identity, exact SQL after-state and file durability.
            String digest = markerDigest(marker);
            Path archive = active.resolveSibling(active.getFileName() + ".archive-" + digest);
            if (Files.notExists(archive, LinkOption.NOFOLLOW_LINKS)) {
                // ALL_BEFORE: publication had not yet supplied the active name.
                // A committed or partially applied ledger will be rejected.
                DrawerTextureReceiptRecovery.resolveInterruptedPublication(
                        factory, lease, owned, db, authorization);
            } else {
                // ALL_AFTER: the committed marker has an independent archive.
                // A missing/foreign/linked archive is still refused below.
                DrawerTextureReceiptRecovery.resolveInterruptedCommitted(
                        factory, lease, owned, db, authorization);
            }
        } else if (Files.isSameFile(active, marker)) {
            // ALL_BEFORE: interrupted hardlink publication. It must prove the
            // original before ledger and the exact shared-inode link count.
            DrawerTextureReceiptRecovery.resolveInterruptedPublication(
                    factory, lease, owned, db, authorization);
        } else {
            // ALL_AFTER: interrupted archive before active-name retirement.
            // Works only when the marker and original active are independent,
            // exact copies and the archive tail can be verified/created safely.
            DrawerTextureReceiptRecovery.resolveInterruptedBeforeArchive(
                    factory, lease, owned, db, authorization);
        }
    }

    private static String markerDigest(Path marker) throws IOException {
        final int maximum = 32 * 1024 * 1024;
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                || Files.size(marker) == 0 || Files.size(marker) > maximum) {
            throw new IOException("Invalid interrupted drawer receipt length");
        }
        byte[] bytes;
        try (var in = Files.newInputStream(marker, LinkOption.NOFOLLOW_LINKS)) {
            bytes = in.readNBytes(maximum + 1);
        }
        if (bytes.length == 0 || bytes.length > maximum) {
            throw new IOException("Oversized interrupted drawer receipt");
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}

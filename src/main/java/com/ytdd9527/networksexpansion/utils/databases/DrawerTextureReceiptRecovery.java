package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Explicit recovery of a classified numeric receipt before cache hydration.
 * No replay, model change or stock mutation. The caller must independently
 * prove exclusive ownership and current authorization for the whole operation.
 */
final class DrawerTextureReceiptRecovery {
    private static final int MAX_BYTES = 32 * 1024 * 1024;
    private enum Interruption { NONE, MARKER_ONLY, ACTIVE_AND_MARKER, BEFORE_ARCHIVE, BEFORE_PUBLICATION }

    private DrawerTextureReceiptRecovery() { }

    static Path resolve(DrawerTextureTransaction.ConnectionFactory factory, DrawerDatabaseLease lease,
                        BooleanSupplier authorized,
                        Path database, String authorization, DrawerTextureRowUpdate.ReceiptState expected)
        throws SQLException, IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(lease);
        Objects.requireNonNull(authorized);
        if (expected != DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE
            && expected != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
            throw new IOException("Explicit exact drawer recovery classification required");
        }
        Path db = database.toAbsolutePath().normalize();
        if (db.getParent() == null || !"CargoStorageUnits.db".equals(db.getFileName().toString())) {
            throw new IOException("Unexpected drawer database path");
        }
        DrawerDatabasePath binding = DrawerDatabasePath.capture(db);
        BooleanSupplier owned = () ->
            authorized.getAsBoolean() && lease.owns(db.getParent()) && binding.isCurrent();
        return resolveBound(factory, db, authorization, expected, owned, null, Interruption.NONE);
    }

    /**
     * Resume an explicitly authorized startup pass. First classify exactly one
     * retained receipt on a query-only connection; then select the existing
     * recovery protocol. Never infer authorization from a receipt, replay a
     * previous write, or try another protocol after a failure.
     *
     * Return null only if both startup blockers are proven absent. The caller
     * keeps the same lease, and must freshly review the entire ledger afterward.
     */
    static Path recoverForStartup(DrawerTextureTransaction.ConnectionFactory factory, DrawerDatabaseLease lease,
            BooleanSupplier authorized, Path database, String authorization) throws SQLException, IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(lease);
        Objects.requireNonNull(authorized);
        if (authorization == null || !authorization.matches("[0-9a-f]{64}")) {
            throw new IOException("Invalid drawer startup recovery authorization");
        }
        Path db = database.toAbsolutePath().normalize();
        var binding = DrawerDatabasePath.capture(db);
        BooleanSupplier owned = () -> authorized.getAsBoolean() && lease.owns(db.getParent())
            && binding.isCurrent();
        if (!owned.getAsBoolean()) throw new SQLException("Drawer recovery grant or database owner is unavailable");
        Path active = db.resolveSibling(DrawerTextureReceipt.FILE_NAME);
        Path temp = active.resolveSibling(active.getFileName() + ".tmp");
        boolean activePresent = !Files.notExists(active, LinkOption.NOFOLLOW_LINKS);
        boolean temporaryPresent = !Files.notExists(temp, LinkOption.NOFOLLOW_LINKS);
        if (!activePresent && !temporaryPresent) {
            DrawerTextureStartupGuard.requireClear(db.getParent());
            requireOwner(owned);
            return null;
        }
        Path evidencePath = temporaryPresent ? temp : active;
        // Authenticate the canonical receipt and exact grant before even opening
        // a classification connection. Bind the same bytes through retirement.
        String digest = DrawerTextureReceipt.verifiedMarkerDigest(evidencePath, authorization);
        byte[] evidence = read(evidencePath);
        if (!digest.equals(java.util.HexFormat.of().formatHex(sha256(evidence)))) {
            throw new IOException("Drawer receipt bytes changed after canonical authentication");
        }
        DrawerTextureRowUpdate.ReceiptState state;
        requireOwner(owned);
        try (Connection connection = DrawerDatabaseConnection.verifyOpened(factory.open(), db, owned)) {
            try (var sql = connection.createStatement()) {
                sql.execute("PRAGMA query_only = ON");
                try (var result = sql.executeQuery("PRAGMA query_only")) {
                    if (!result.next() || result.getInt(1) != 1) {
                        throw new SQLException("Drawer recovery classification is not query-only");
                    }
                }
            }
            connection.setAutoCommit(false);
            Path amounts = DrawerRecoveryJournal.pathFor(db.getParent());
            Path templates = DrawerTemplateJournal.pathFor(db.getParent());
            state = temporaryPresent
                ? DrawerTextureReceipt.inspectInterrupted(connection, db, active, amounts, templates,
                    authorization, activePresent)
                : DrawerTextureReceipt.inspect(connection, db, active, amounts, templates, authorization);
            requireEvidence(evidencePath, evidence);
            requireOwner(owned);
            connection.rollback();
        }
        if (state != DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE
                && state != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
            throw new SQLException("Drawer startup recovery has mixed or changed ledger evidence");
        }
        requireOwner(owned);
        if (activePresent != !Files.notExists(active, LinkOption.NOFOLLOW_LINKS)
                || temporaryPresent != !Files.notExists(temp, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Drawer recovery receipt topology changed during classification");
        }
        // Require topology and SQL state to agree before selecting a resolver.
        // A committed marker without an archive, or independent before-marker
        // names, is ambiguous and is not an alternative recovery protocol.
        Interruption interruption = Interruption.NONE;
        if (temporaryPresent) {
            if (state == DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE) {
                if (activePresent && !Files.isSameFile(active, temp)) {
                    throw new SQLException("Independent drawer markers cannot prove a before-publication interruption");
                }
                if (!Files.notExists(active.resolveSibling(active.getFileName() + ".archive-" + digest),
                        LinkOption.NOFOLLOW_LINKS)) {
                    throw new SQLException("Committed archive conflicts with an uncommitted drawer marker");
                }
                interruption = Interruption.BEFORE_PUBLICATION;
            } else if (activePresent) {
                if (Files.isSameFile(active, temp)) {
                    throw new SQLException("Linked drawer publication marker cannot prove committed archival");
                }
                interruption = Interruption.BEFORE_ARCHIVE;
            } else {
                Path archive = active.resolveSibling(active.getFileName() + ".archive-" + digest);
                if (Files.notExists(archive, LinkOption.NOFOLLOW_LINKS)) {
                    throw new SQLException("Committed drawer marker has no verified archive");
                }
                interruption = Interruption.MARKER_ONLY;
            }
        }
        Path archive = resolveBound(factory, db, authorization, state, owned, null, interruption, evidence);
        DrawerTextureStartupGuard.requireClear(db.getParent());
        requireOwner(owned);
        return archive;
    }

    /** The live same-grant path can resolve only the exact reviewed committed batch. */
    static Path resolveCommitted(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerTextureCandidateReview.Reviewed reviewed) throws SQLException, IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(reviewed);
        var snapshot = reviewed.snapshot();
        if (reviewed.changes().isEmpty()) throw new SQLException("Missing reviewed committed drawer batch");
        return resolveBound(factory, snapshot.database(), snapshot.authorization(),
            DrawerTextureRowUpdate.ReceiptState.ALL_AFTER, snapshot::owned, reviewed.changes(), Interruption.NONE);
    }

    /**
     * Explicit marker-only recovery. Caller independently supplies the retained receipt
     * fingerprint and current recovery authority; neither the marker nor archive grants it.
     * Active-plus-marker, missing archive and conflicting states remain blocked.
     */
    static Path resolveInterruptedCommitted(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier authorized, Path database, String authorization)
        throws SQLException, IOException {
        return resolveInterrupted(factory, lease, authorized, database, authorization, Interruption.MARKER_ONLY);
    }

    /** Explicit active-plus-marker committed archival recovery; existing verified archive required. */
    static Path resolveInterruptedCommittedWithActive(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier authorized, Path database, String authorization)
        throws SQLException, IOException {
        return resolveInterrupted(factory, lease, authorized, database, authorization, Interruption.ACTIVE_AND_MARKER);
    }

    /** Explicit ALL_AFTER recovery when the independent archive marker exists but publication was interrupted. */
    static Path resolveInterruptedBeforeArchive(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier authorized, Path database, String authorization)
            throws SQLException, IOException {
        return resolveInterrupted(factory, lease, authorized, database, authorization, Interruption.BEFORE_ARCHIVE);
    }

    /** Explicit recovery of a fully written but interrupted ALL_BEFORE publication; never reapply the batch. */
    static Path resolveInterruptedPublication(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier authorized, Path database, String authorization)
            throws SQLException, IOException {
        return resolveInterrupted(factory, lease, authorized, database, authorization, Interruption.BEFORE_PUBLICATION);
    }

    private static Path resolveInterrupted(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier authorized, Path database, String authorization,
            Interruption interrupted) throws SQLException, IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(lease);
        Objects.requireNonNull(authorized);
        Path db = database.toAbsolutePath().normalize();
        if (db.getParent() == null || !"CargoStorageUnits.db".equals(db.getFileName().toString())) {
            throw new IOException("Unexpected drawer database path");
        }
        DrawerDatabasePath binding = DrawerDatabasePath.capture(db);
        BooleanSupplier owned = () ->
            authorized.getAsBoolean() && lease.owns(db.getParent()) && binding.isCurrent();
        var expected = interrupted == Interruption.BEFORE_PUBLICATION
            ? DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE : DrawerTextureRowUpdate.ReceiptState.ALL_AFTER;
        return resolveBound(factory, db, authorization, expected, owned, null, interrupted);
    }

    private static Path resolveBound(DrawerTextureTransaction.ConnectionFactory factory, Path db,
            String authorization, DrawerTextureRowUpdate.ReceiptState expected, BooleanSupplier owned,
            List<DrawerTextureRowUpdate.Change> committedBatch, Interruption interrupted) throws SQLException, IOException {
        return resolveBound(factory, db, authorization, expected, owned, committedBatch, interrupted, null);
    }

    private static Path resolveBound(DrawerTextureTransaction.ConnectionFactory factory, Path db,
            String authorization, DrawerTextureRowUpdate.ReceiptState expected, BooleanSupplier owned,
            List<DrawerTextureRowUpdate.Change> committedBatch, Interruption interrupted,
            byte[] classifiedEvidence) throws SQLException, IOException {
        Path active = db.resolveSibling(DrawerTextureReceipt.FILE_NAME);
        Path receipt = interrupted != Interruption.NONE ? active.resolveSibling(active.getFileName() + ".tmp") : active;
        if (interrupted == Interruption.MARKER_ONLY && !Files.notExists(active, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Active drawer receipt still present");
        }
        requireOwner(owned);
        byte[] evidence = read(receipt);
        if (classifiedEvidence != null && !MessageDigest.isEqual(classifiedEvidence, evidence)) {
            throw new IOException("Drawer receipt changed after startup classification");
        }
        // First classify the exact original evidence before checkpointing any
        // database. A mixed, foreign or corrupt receipt must remain active.
        try (Connection connection = DrawerDatabaseConnection.verifyOpened(factory.open(), db, owned)) {
            configure(connection);
            verify(connection, db, receipt, authorization, expected, evidence, owned, committedBatch, interrupted);
        }
        requireOwner(owned);
        // An earlier commit may have reached WAL without a durable receipt
        // resolution. Force a complete checkpoint on a fresh idle connection,
        // then classify again before any archive name can be published.
        try (Connection connection = DrawerDatabaseConnection.verifyOpened(factory.open(), db, owned)) {
            configure(connection);
            requireDatabase(connection, db);
            requireOwner(owned);
            requireEvidence(receipt, evidence);
            try (var sql = connection.createStatement();
                 var result = sql.executeQuery("PRAGMA main.wal_checkpoint(FULL)")) {
                if (!result.next() || result.getInt(1) != 0 || result.getInt(2) < 0
                    || result.getInt(2) != result.getInt(3) || result.next()) {
                    throw new SQLException("Could not fully checkpoint drawer recovery database");
                }
            }
            verify(connection, db, receipt, authorization, expected, evidence, owned, committedBatch, interrupted);
        }
        requireOwner(owned);
        // Preserve the previously qualified explicit recovery path and archive naming.
        // New live committed retirement adds a separate durable marker and independent copy.
        if (interrupted == Interruption.BEFORE_PUBLICATION) {
            Path completed = DrawerTexturePublicationRecovery.finish(active, evidence, owned);
            return DrawerTextureReceiptArchive.retire(completed, evidence, owned);
        }
        if (interrupted == Interruption.BEFORE_ARCHIVE) {
            return DrawerTextureInterruptedArchive.resumeBeforeArchive(active, evidence, owned);
        }
        if (interrupted != Interruption.NONE) return DrawerTextureInterruptedArchive.retire(
            active, evidence, owned, interrupted == Interruption.ACTIVE_AND_MARKER);
        return committedBatch == null ? DrawerTextureReceiptArchive.retire(receipt, evidence, owned)
            : DrawerTextureCommittedArchive.retire(receipt, evidence, owned);
    }

    private static void configure(Connection connection) throws SQLException {
        if (!connection.getAutoCommit()) throw new SQLException("Drawer recovery requires a dedicated idle connection");
        try (var sql = connection.createStatement()) {
            sql.execute("PRAGMA main.synchronous = FULL");
            try (var mode = sql.executeQuery("PRAGMA main.journal_mode")) {
                if (!mode.next() || !"wal".equalsIgnoreCase(mode.getString(1))) {
                    throw new SQLException("Drawer recovery requires WAL");
                }
            }
            try (var durability = sql.executeQuery("PRAGMA main.synchronous")) {
                if (!durability.next() || durability.getInt(1) < 2) {
                    throw new SQLException("Drawer recovery requires FULL durability");
                }
            }
        }
    }

    private static void requireDatabase(Connection connection, Path database) throws SQLException, IOException {
        if (!Files.isRegularFile(database, LinkOption.NOFOLLOW_LINKS) || !database.equals(database.toRealPath())) {
            throw new IOException("Drawer recovery database path changed");
        }
        try (var sql = connection.createStatement(); var rows = sql.executeQuery("PRAGMA database_list")) {
            while (rows.next()) {
                if ("main".equals(rows.getString("name"))) {
                    String file = rows.getString("file");
                    if (file != null && !file.isBlank() && database.equals(Path.of(file).toAbsolutePath().normalize())) return;
                    break;
                }
            }
        }
        throw new SQLException("Drawer recovery connection is not bound to the expected database");
    }

    private static void verify(Connection connection, Path database, Path receipt, String authorization,
                               DrawerTextureRowUpdate.ReceiptState expected, byte[] evidence, BooleanSupplier owned,
                               List<DrawerTextureRowUpdate.Change> committedBatch, Interruption interrupted) throws SQLException, IOException {
        requireOwner(owned);
        requireEvidence(receipt, evidence);
        connection.setAutoCommit(false);
        try {
            Path amounts = DrawerRecoveryJournal.pathFor(database.getParent());
            Path templates = DrawerTemplateJournal.pathFor(database.getParent());
            if (interrupted == Interruption.BEFORE_PUBLICATION) {
                if (!MessageDigest.isEqual(evidence, DrawerTextureReceipt.verifiedInterruptedBeforePayload(
                    connection, database, database.resolveSibling(DrawerTextureReceipt.FILE_NAME),
                    amounts, templates, authorization))) {
                    throw new IOException("Interrupted drawer publication receipt bytes changed");
                }
            } else if (interrupted != Interruption.NONE) {
                if (!MessageDigest.isEqual(evidence, DrawerTextureReceipt.verifiedInterruptedCommittedPayload(
                    connection, database, database.resolveSibling(DrawerTextureReceipt.FILE_NAME),
                    amounts, templates, authorization, interrupted != Interruption.MARKER_ONLY))) {
                    throw new IOException("Interrupted drawer receipt bytes changed");
                }
            } else if (committedBatch != null) {
                if (!MessageDigest.isEqual(evidence, DrawerTextureReceipt.verifiedCommittedPayload(connection,
                    database, receipt, amounts, templates, authorization, committedBatch))) {
                    throw new IOException("Verified committed drawer receipt bytes changed");
                }
            } else if (DrawerTextureReceipt.inspect(connection, database, receipt, amounts, templates,
                authorization) != expected) {
                throw new SQLException("Drawer recovery classification changed");
            }
            requireEvidence(receipt, evidence);
            requireOwner(owned);
        } catch (SQLException | IOException | RuntimeException | Error failure) {
            try {
                connection.rollback();
            } catch (SQLException | RuntimeException | Error rollback) {
                if (rollback != failure) failure.addSuppressed(rollback);
            }
            throw failure;
        }
        // Never turn auto-commit back on. These are dedicated read transactions.
        connection.rollback();
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException {
        if (!owned.getAsBoolean()) throw new IOException("Drawer recovery ownership or authorization lost");
    }

    private static byte[] read(Path receipt) throws IOException {
        if (!Files.isRegularFile(receipt, LinkOption.NOFOLLOW_LINKS) || Files.size(receipt) > MAX_BYTES) {
            throw new IOException("Missing or oversized drawer recovery receipt");
        }
        try (var input = Files.newInputStream(receipt, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new IOException("Invalid drawer recovery receipt size");
            return bytes;
        }
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static void requireEvidence(Path receipt, byte[] expected) throws IOException {
        if (!MessageDigest.isEqual(expected, read(receipt))) throw new IOException("Drawer recovery evidence changed");
    }
}

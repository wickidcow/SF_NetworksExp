package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Immutable SQL-only before-image for primary-thread review, bound to one live grant and owner lease. */
final class DrawerTextureReviewSnapshot {
    private final Path database;
    private final DrawerDatabasePath binding;
    private final DrawerDatabaseLease lease;
    private final BooleanSupplier grant;
    // Independent monotonic startup generation. Never replace the raw grant supplier:
    // matchesGrant compares the original callback's exact identity.
    private final BooleanSupplier lifecycleCurrent;
    private final String authorization;
    private final DrawerSqlReceiptStore.Pass sqlPass;
    private final String fingerprint;
    private final Map<Integer, String> templates;
    private final long templateBytes;

    private DrawerTextureReviewSnapshot(Path database, DrawerDatabasePath binding, DrawerDatabaseLease lease,
            BooleanSupplier grant, BooleanSupplier lifecycleCurrent, String authorization,
            String fingerprint, Map<Integer, String> templates, DrawerSqlReceiptStore.Pass sqlPass) {
        this.sqlPass = sqlPass;
        this.database = database;
        this.binding = binding;
        this.lease = lease;
        this.grant = grant;
        this.lifecycleCurrent = lifecycleCurrent;
        this.authorization = authorization;
        this.fingerprint = fingerprint;
        this.templates = Collections.unmodifiableMap(new LinkedHashMap<>(templates));
        this.templateBytes = templates.values().stream()
            .mapToLong(value -> value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum();
    }

    static DrawerTextureReviewSnapshot capture(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier grant, Path database, String authorization)
        throws SQLException, IOException {
        // Legacy one-off detached diagnosis has no maintenance startup generation.
        // Only capturePass is used for authorized maintenance writes.
        return capture(factory, lease, grant, () -> true, database, authorization, false, null, List.of(), null);
    }

    /** Every new batch must preserve the original whole ledger, normalizing only previously committed templates. */
    static DrawerTextureReviewSnapshot capturePass(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier grant, BooleanSupplier lifecycleCurrent,
            Path database, String authorization, String baseline, List<DrawerTextureRowUpdate.Change> completed)
        throws SQLException, IOException {
        return capture(factory, lease, grant, lifecycleCurrent, database, authorization,
            true, baseline, List.copyOf(completed), null);
    }

    static DrawerTextureReviewSnapshot captureSqlPass(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier grant, BooleanSupplier lifecycleCurrent,
            Path db, DrawerSqlReceiptStore.Pass expected) throws SQLException, IOException {
        return capture(factory, lease, grant, lifecycleCurrent, db, expected.authorization(), true,
            expected.baseline(), expected.changes(), expected);
    }

    private static DrawerTextureReviewSnapshot capture(DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease, BooleanSupplier grant, BooleanSupplier lifecycleCurrent,
            Path database, String authorization, boolean pass, String baseline,
            List<DrawerTextureRowUpdate.Change> completed, DrawerSqlReceiptStore.Pass sqlPass)
            throws SQLException, IOException {
        Objects.requireNonNull(lease);
        Objects.requireNonNull(grant);
        Objects.requireNonNull(lifecycleCurrent);
        if (pass && baseline == null && !completed.isEmpty()) throw new IOException("Missing original drawer ledger fingerprint");
        if (authorization == null || !authorization.matches("[0-9a-f]{64}")) {
            throw new IOException("Missing numeric drawer pass authorization");
        }
        Path db = database.toAbsolutePath().normalize();
        var binding = DrawerDatabasePath.capture(db);
        // Check before opening JDBC and again after the potentially blocking
        // lease/path checks. Loss of the startup generation must never be
        // interpreted as a still-current grant from the preceding runtime.
        BooleanSupplier owned = () -> lifecycleCurrent.getAsBoolean() && grant.getAsBoolean()
            && lease.owns(db.getParent()) && binding.isCurrent() && lifecycleCurrent.getAsBoolean();
        if (!owned.getAsBoolean()) throw new SQLException("Drawer review ownership or authorization lost");
        try (var connection = DrawerDatabaseConnection.verifyOpened(factory.open(), db, owned)) {
            if (sqlPass == null) connection.setAutoCommit(false);
            else DrawerSqlMaintenance.beginRead(connection);
            try {
                if (!owned.getAsBoolean()) throw new SQLException("Drawer review ownership or authorization lost");
                if (pass) DrawerTextureStartupGuard.requireClear(db.getParent());
                String fingerprint;
                if (sqlPass == null) {
                    admit(connection, db);
                    if (pass && baseline != null && !baseline.equals(DrawerTextureReceipt.snapshot(connection, completed))) {
                        throw new SQLException("Drawer ledger changed between committed batches");
                    }
                    fingerprint = DrawerTextureReceipt.snapshot(connection, List.of());
                } else {
                    var actual = DrawerSqlReceiptStore.verify(connection, db, DrawerRecoveryJournal.pathFor(db.getParent()),
                        DrawerTemplateJournal.pathFor(db.getParent()), authorization, owned);
                    if (!sqlPass.equals(actual)) throw new SQLException("SQL drawer pass changed before review");
                    fingerprint = actual.finalLedger();
                }
                Map<Integer, String> templates = new LinkedHashMap<>();
                try (var sql = connection.createStatement(); var rows = sql.executeQuery(
                    "SELECT ItemID, Item FROM main.ItemStack ORDER BY ItemID COLLATE BINARY")) {
                    while (rows.next()) {
                        int id = rows.getInt(1);
                        String encoded = rows.getString(2);
                        if (id < 0 || encoded == null || templates.size() >= DrawerTextureAdmission.MAX_TEMPLATES
                            || templates.put(id, encoded) != null) {
                            throw new SQLException("Invalid drawer review snapshot");
                        }
                    }
                }
                if (pass) {
                    for (var change : completed) {
                        if (!change.after().equals(templates.get(Integer.valueOf(change.id())))) {
                            throw new SQLException("Previously committed drawer template changed: " + change.id());
                        }
                    }
                    DrawerTextureStartupGuard.requireClear(db.getParent());
                }
                if (!owned.getAsBoolean()) throw new SQLException("Drawer review ownership or authorization lost");
                connection.rollback();
                return new DrawerTextureReviewSnapshot(
                    db, binding, lease, grant, lifecycleCurrent, authorization, fingerprint, templates, sqlPass);
            } catch (SQLException | IOException | RuntimeException | Error failure) {
                try {
                    connection.rollback();
                } catch (SQLException | RuntimeException | Error rollback) {
                    if (rollback != failure) failure.addSuppressed(rollback);
                }
                throw failure;
            }
        }
    }

    private static void admit(Connection connection, Path db) throws SQLException {
        DrawerTextureAdmission.requireSupported(connection, DrawerRecoveryJournal.pathFor(db.getParent()),
            DrawerTemplateJournal.pathFor(db.getParent()));
    }

    Map<Integer, String> templates() { return templates; }
    long templateBytes() { return templateBytes; }
    Path database() { return database; }
    String fingerprint() { return fingerprint; }
    DrawerSqlReceiptStore.Pass sqlPass() { return sqlPass; }
    String authorization() { return authorization; }
    boolean authorized() { return lifecycleCurrent.getAsBoolean() && grant.getAsBoolean(); }
    boolean matchesGrant(DrawerTextureCoreBridge.Grant actual) {
        return actual != null && grant == actual.supplier() && authorization.equals(actual.authorization());
    }

    boolean owned() {
        return authorized() && lease.owns(database.getParent()) && binding.isCurrent()
            && lifecycleCurrent.getAsBoolean();
    }

    /** Recheck every owner, counter, stock row and unrelated template inside the write transaction. */
    void requireCurrent(Connection connection) throws SQLException {
        if (connection.getAutoCommit() || !owned()) throw new SQLException("Drawer review no longer owns the database");
        if (sqlPass == null) admit(connection, database);
        else {
            DrawerMaintenanceCompletionFence.requireClear(database.getParent());
            DrawerTextureStartupGuard.requireClear(database.getParent());
            DrawerTextureAdmission.requireSupported(connection, DrawerRecoveryJournal.pathFor(database.getParent()),
                DrawerTemplateJournal.pathFor(database.getParent()), true);
        }
        if (!fingerprint.equals(DrawerTextureReceipt.snapshot(connection, List.of())) || !owned()) {
            throw new SQLException("Drawer database changed after detached semantic review");
        }
    }
}

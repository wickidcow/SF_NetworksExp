package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** One leased pre-hydration SQL pass. All database access stays on the maintenance worker. */
final class DrawerSqlMaintenance {
    private final DrawerTextureTransaction.ConnectionFactory factory;
    private final Path db;
    private final Path amounts;
    private final Path templates;
    private final String authorization;
    private final BooleanSupplier current;
    private DrawerSqlReceiptStore.Pass pass;

    private DrawerSqlMaintenance(DrawerTextureTransaction.ConnectionFactory factory, Path db,
            String authorization, BooleanSupplier current) {
        this.factory = factory;
        this.db = db;
        this.amounts = DrawerRecoveryJournal.pathFor(db.getParent());
        this.templates = DrawerTemplateJournal.pathFor(db.getParent());
        this.authorization = authorization;
        this.current = current;
    }

    static DrawerSqlMaintenance open(DrawerTextureTransaction.ConnectionFactory factory, Path db,
            String authorization, BooleanSupplier current) throws SQLException, IOException {
        var run = new DrawerSqlMaintenance(factory, db, authorization, current);
        // Classify an uncertain prior commit on a new, query-only connection. A
        // completed pass can still have a live core marker. Never write it again.
        try (var c = run.connection()) {
            beginRead(c);
            run.pass = DrawerSqlReceiptStore.existing(c, db, authorization, current);
            if (DrawerSqlReceiptStore.hasReceiptObjects(c)) DrawerSqlReceiptStore.requireArchived(c);
            c.rollback();
        }
        if (run.pass == null) {
            run.write(c -> DrawerSqlReceiptStore.beginOrResume(c, db, run.amounts, run.templates,
                authorization, current));
        }
        run.requireCurrent();
        return run;
    }

    DrawerSqlReceiptStore.Pass pass() {
        return pass;
    }

    void commit(DrawerTextureCandidateReview.Reviewed proof) throws SQLException, IOException {
        var snapshot = checkedSnapshot(proof);
        if (pass.ownerVerified() || proof.changes().isEmpty()) throw new SQLException("No active SQL batch");
        write(c -> {
            snapshot.requireCurrent(c);
            return DrawerSqlReceiptStore.append(c, db, amounts, templates, authorization,
                snapshot.fingerprint(), proof.changes(), current);
        });
    }

    void finish(DrawerTextureCandidateReview.Reviewed proof, BooleanSupplier owned,
            DrawerTextureCoreBridge.Grant grant) throws Exception {
        var snapshot = checkedSnapshot(proof);
        if (!proof.changes().isEmpty() || !proof.coverage().fullySelected() || !snapshot.matchesGrant(grant)) {
            throw new SQLException("Drawer SQL final verification is incomplete");
        }
        DrawerSqlFinalizationGate.finish(new DrawerSqlFinalizationGate.Evidence() {
            @Override
            public void verifyUnacknowledgedLedger() throws SQLException, IOException {
                readBack(pass, false);
            }

            @Override
            public void commitOwnerVerification() throws SQLException, IOException {
                if (!pass.ownerVerified()) {
                    write(c -> {
                        snapshot.requireCurrent(c);
                        return DrawerSqlReceiptStore.markOwnerVerified(c, db, amounts, templates,
                            authorization, snapshot.fingerprint(), current);
                    });
                }
                checkpoint();
            }

            @Override
            public void verifyCommittedLedger() throws SQLException, IOException {
                if (!pass.ownerVerified()) throw new SQLException("Missing SQL owner verification");
                readBack(pass, true);
            }
        }, owned, grant::authorized, grant::complete, grant::isRetirementAcknowledged,
            System::nanoTime, () -> Thread.sleep(100), TimeUnit.SECONDS.toNanos(30));
    }

    private DrawerTextureReviewSnapshot checkedSnapshot(DrawerTextureCandidateReview.Reviewed proof)
            throws SQLException {
        requireCurrent();
        var snapshot = proof.snapshot();
        var coverage = proof.coverage();
        if (!snapshot.owned() || !db.equals(snapshot.database()) || !pass.equals(snapshot.sqlPass())
                || !pass.finalLedger().equals(snapshot.fingerprint()) || coverage == null
                || coverage.scanned() != snapshot.templates().size() || coverage.selected() != proof.changes().size()
                || coverage.unclassified() != 0 || coverage.failed() != 0
                || coverage.protectedConflicts() != 0 || coverage.deferred() != 0) {
            throw new SQLException("SQL drawer review no longer matches the original pass");
        }
        return snapshot;
    }

    @FunctionalInterface
    private interface Mutation {
        DrawerSqlReceiptStore.Pass apply(Connection c) throws SQLException, IOException;
    }

    private void write(Mutation mutation) throws SQLException, IOException {
        class Write implements DrawerTextureTransaction.Work {
            private DrawerSqlReceiptStore.Pass result;

            @Override
            public void prepare(Connection c) throws SQLException, IOException {
                if (!Objects.equals(pass, DrawerSqlReceiptStore.existing(c, db, authorization, current))) {
                    throw new SQLException("SQL drawer receipt set changed after review");
                }
            }

            @Override
            public void apply(Connection c) throws SQLException, IOException {
                result = mutation.apply(c);
            }

            @Override
            public void verifyCommitted(Connection c) throws SQLException, IOException {
                queryOnly(c);
                verify(c, result);
            }
        }
        var write = new Write();
        DrawerTextureTransaction.execute(this::connection, current, write);
        pass = write.result;
    }

    private Connection connection() throws SQLException {
        requireCurrent();
        return DrawerDatabaseConnection.verifyOpened(factory.open(), db, current);
    }

    private void requireCurrent() throws SQLException {
        if (!current.getAsBoolean()) throw new SQLException("Lost SQL drawer worker ownership");
        DrawerMaintenanceCompletionFence.requireClear(db.getParent());
        DrawerTextureStartupGuard.requireClear(db.getParent());
    }

    private void verify(Connection c, DrawerSqlReceiptStore.Pass expected) throws SQLException, IOException {
        if (!expected.equals(DrawerSqlReceiptStore.verify(c, db, amounts, templates, authorization, current))) {
            throw new SQLException("Committed SQL drawer evidence differs from the reviewed pass");
        }
    }

    private void readBack(DrawerSqlReceiptStore.Pass expected, boolean finalRead) throws SQLException, IOException {
        try (var c = connection()) {
            beginRead(c);
            verify(c, expected);
            if (finalRead) DrawerSqlReceiptStore.requireClear(c);
            c.rollback();
        }
        requireCurrent();
    }

    private void checkpoint() throws SQLException {
        try (var c = connection(); var sql = c.createStatement()) {
            sql.execute("PRAGMA main.synchronous = FULL");
            requireCurrent();
            try (var row = sql.executeQuery("PRAGMA main.wal_checkpoint(FULL)")) {
                if (!row.next() || row.getInt(1) != 0 || row.getInt(2) < 0
                        || row.getInt(2) != row.getInt(3) || row.next()) {
                    throw new SQLException("Incomplete SQL drawer verification checkpoint");
                }
            }
        }
        requireCurrent();
    }

    static void beginRead(Connection c) throws SQLException {
        try (var sql = c.createStatement()) {
            sql.execute("PRAGMA main.synchronous = FULL");
        }
        queryOnly(c);
        c.setAutoCommit(false);
    }

    private static void queryOnly(Connection c) throws SQLException {
        try (var sql = c.createStatement()) {
            sql.execute("PRAGMA query_only = ON");
            try (var row = sql.executeQuery("PRAGMA query_only")) {
                if (!row.next() || row.getInt(1) != 1) throw new SQLException("Expected query-only drawer reader");
            }
        }
    }

    /** Called on the ordinary idle connection before schema changes, replay or hydration. */
    static void requireStartupClear(Connection c, Path database, DrawerDatabaseLease lease) throws SQLException {
        if (!c.getAutoCommit()) throw new SQLException("Expected an idle drawer startup connection");
        if (!DrawerSqlReceiptStore.hasReceiptObjects(c)) return;
        try {
            Path directory = database.getParent().toRealPath();
            Path db = directory.resolve(database.getFileName());
            var binding = DrawerDatabasePath.capture(db);
            if (!lease.owns(directory)) throw new SQLException("Missing SQL drawer startup lease");
            DrawerMaintenanceCompletionFence.requireClear(directory);
            DrawerTextureStartupGuard.requireClear(directory);
            beginRead(c);
            DrawerTextureReceipt.requireSqlDatabase(c, db);
            DrawerSqlReceiptStore.requireClear(c);
            c.rollback();
            // Only a successful, rolled-back read can return to ordinary startup.
            c.setAutoCommit(true);
            try (var sql = c.createStatement()) {
                sql.execute("PRAGMA query_only = OFF");
            }
            if (!binding.isCurrent() || !lease.owns(directory)) throw new SQLException("Lost SQL drawer startup lease");
        } catch (IOException failure) {
            throw new SQLException("Could not verify SQL drawer startup identity", failure);
        }
    }
}

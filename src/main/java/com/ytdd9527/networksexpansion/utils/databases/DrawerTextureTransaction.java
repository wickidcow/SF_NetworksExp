package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * One isolated, pre-hydration database transaction. This is not a live storage
 * owner, an authorization grant, or an automatic journal replay. The caller
 * must hold exclusive drawer ownership across both connections and must not
 * admit gameplay on any failure. Connections are dedicated and never reused.
 */
final class DrawerTextureTransaction {
    @FunctionalInterface
    interface ConnectionFactory {
        Connection open() throws SQLException;
    }

    interface Work {
        void prepare(Connection connection) throws SQLException, IOException;
        void apply(Connection connection) throws SQLException, IOException;
        void verifyCommitted(Connection connection) throws SQLException, IOException;
    }

    private DrawerTextureTransaction() { }

    /** Bind the actual semantic review and receipt to the isolated transaction. */
    static void migrate(ConnectionFactory factory, DrawerDatabaseLease lease, BooleanSupplier authorized,
                        Path database, String authorization,
                        List<DrawerTextureRowUpdate.Change> proposed) throws SQLException, IOException {
        Path db = database.toAbsolutePath().normalize();
        if (db.getParent() == null || !"CargoStorageUnits.db".equals(db.getFileName().toString())) {
            throw new IOException("Unexpected drawer database path");
        }
        Objects.requireNonNull(lease);
        Objects.requireNonNull(authorized);
        Path directory = db.getParent();
        DrawerDatabasePath binding = DrawerDatabasePath.capture(db);
        BooleanSupplier stillAuthorizedAndOwned = () ->
            authorized.getAsBoolean() && lease.owns(directory) && binding.isCurrent();
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path amounts = DrawerRecoveryJournal.pathFor(directory);
        Path templates = DrawerTemplateJournal.pathFor(directory);
        List<DrawerTextureRowUpdate.Change> changes = List.copyOf(proposed);
        execute(() -> DrawerDatabaseConnection.verifyOpened(factory.open(), db, stillAuthorizedAndOwned),
            stillAuthorizedAndOwned, new Work() {
            @Override
            public void prepare(Connection connection) throws SQLException, IOException {
                DrawerTextureCandidateReview.requireSafe(connection, amounts, templates, changes);
                DrawerTextureReceipt.prepare(connection, db, receipt, amounts, templates, authorization, changes);
            }

            @Override
            public void apply(Connection connection) throws SQLException, IOException {
                DrawerTextureReceipt.applyPreparedInTransaction(connection, db, receipt, amounts, templates,
                    authorization, changes);
            }

            @Override
            public void verifyCommitted(Connection connection) throws SQLException, IOException {
                if (DrawerTextureReceipt.inspect(connection, db, receipt, amounts, templates, authorization)
                    != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
                    throw new SQLException("Committed drawer texture receipt does not match persisted rows");
                }
            }
        });
    }


    /** SQL-only paired production building block: the exact primary-thread proof travels with its grant. */
    static void migrateReviewed(ConnectionFactory factory, DrawerTextureCandidateReview.Reviewed reviewed)
        throws SQLException, IOException {
        Objects.requireNonNull(reviewed);
        var snapshot = reviewed.snapshot();
        Path db = snapshot.database();
        Path directory = db.getParent();
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path amounts = DrawerRecoveryJournal.pathFor(directory);
        Path templates = DrawerTemplateJournal.pathFor(directory);
        String authorization = snapshot.authorization();
        var changes = reviewed.changes();
        if (changes.isEmpty()) throw new SQLException("No approved drawer changes to migrate");
        execute(() -> DrawerDatabaseConnection.verifyOpened(factory.open(), db, snapshot::owned),
            snapshot::owned, new Work() {
                @Override
                public void prepare(Connection connection) throws SQLException, IOException {
                    snapshot.requireCurrent(connection);
                    DrawerTextureReceipt.prepare(connection, db, receipt, amounts, templates, authorization, changes);
                }

                @Override
                public void apply(Connection connection) throws SQLException, IOException {
                    DrawerTextureReceipt.applyPreparedInTransaction(connection, db, receipt, amounts, templates,
                        authorization, changes);
                }

                @Override
                public void verifyCommitted(Connection connection) throws SQLException, IOException {
                    if (DrawerTextureReceipt.inspect(connection, db, receipt, amounts, templates, authorization)
                        != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
                        throw new SQLException("Committed drawer texture receipt does not match persisted rows");
                    }
                }
            });
    }

    /** Verify the exact current batch, checkpoint WAL and retain its receipt before retirement.
     * Never completes a grant or admits gameplay. The caller still owns the startup lifecycle.
     */
    static Path archiveReviewed(ConnectionFactory factory, DrawerTextureCandidateReview.Reviewed reviewed)
        throws SQLException, IOException {
        return DrawerTextureReceiptRecovery.resolveCommitted(factory, reviewed);
    }

    /**
     * No setAutoCommit(true): JDBC may commit an active transaction when that
     * mode changes. In particular, a failed rollback must never fall through
     * into implicit commit. Even successful writes require a new connection
     * and exact persisted readback. Receipt cleanup is deliberately absent.
     */
    static void execute(ConnectionFactory factory, BooleanSupplier stillAuthorizedAndOwned, Work work)
        throws SQLException, IOException {
        Objects.requireNonNull(factory);
        Objects.requireNonNull(stillAuthorizedAndOwned);
        Objects.requireNonNull(work);
        requireOwner(stillAuthorizedAndOwned);
        try (Connection connection = factory.open()) {
            begin(connection);
            try {
                requireOwner(stillAuthorizedAndOwned);
                work.prepare(connection);
                requireOwner(stillAuthorizedAndOwned);
                work.apply(connection);
                requireOwner(stillAuthorizedAndOwned);
                connection.commit();
            } catch (SQLException | IOException | RuntimeException | Error failure) {
                // A thrown commit can mean that the commit reached disk. Preserve
                // the receipt and do not retry, compensate or admit the cache.
                rollbackOnFailure(connection, failure);
                throw failure;
            }
        }
        requireOwner(stillAuthorizedAndOwned);
        try (Connection connection = factory.open()) {
            begin(connection);
            try {
                requireOwner(stillAuthorizedAndOwned);
                work.verifyCommitted(connection);
                requireOwner(stillAuthorizedAndOwned);
            } catch (SQLException | IOException | RuntimeException | Error failure) {
                rollbackOnFailure(connection, failure);
                throw failure;
            }
            // The second transaction is read-only. Never commit it.
            connection.rollback();
        }
        requireOwner(stillAuthorizedAndOwned);
    }

    private static void begin(Connection connection) throws SQLException {
        if (!connection.getAutoCommit()) throw new SQLException("Drawer migration requires a dedicated idle connection");
        try (var statement = connection.createStatement()) {
            statement.execute("PRAGMA main.synchronous = FULL");
        }
        connection.setAutoCommit(false);
    }

    private static void requireOwner(BooleanSupplier stillAuthorizedAndOwned) throws SQLException {
        if (!stillAuthorizedAndOwned.getAsBoolean()) throw new SQLException("Drawer migration ownership or authorization lost");
    }

    private static void rollbackOnFailure(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException | RuntimeException | Error rollback) {
            if (rollback != failure) failure.addSuppressed(rollback);
        }
    }
}

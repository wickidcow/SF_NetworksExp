package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicReference;

/** An uncertain runtime transaction permanently closes SQL admission for this database owner. */
final class DrawerRuntimeTransaction {
    private final AtomicReference<Throwable> failure = new AtomicReference<>();

    boolean isQuarantined() {
        return failure.get() != null;
    }

    boolean quarantine(Throwable cause) {
        return failure.compareAndSet(null, cause);
    }

    Connection requireIdle(Connection connection) throws SQLException {
        if (isQuarantined()) {
            throw new SQLException("Networks drawer database is quarantined; restart required", failure.get());
        }
        try {
            if (connection == null || connection.isClosed() || !connection.getAutoCommit()) {
                throw new SQLException("Networks drawer SQL requires the idle owned connection");
            }
            return connection;
        } catch (SQLException | RuntimeException | Error cause) {
            quarantine(cause);
            throw cause;
        }
    }

    static void requireMetadataColumn(String key) {
        if (!"IsPlaced".equals(key) && !"SizeType".equals(key) && !"LastLocation".equals(key)) {
            throw new IllegalArgumentException("Unsupported drawer column: " + key);
        }
    }

    /** A queued metadata write may already have been published to gameplay. Even a
     * verified SQL rollback cannot authorize reuse of that potentially divergent cache. */
    void updateContainerMetadata(Connection connection, int id, String key, String value) throws SQLException {
        requireMetadataColumn(key);
        try {
            execute(connection, () -> {
                String table = "main." + DataTables.CONTAINER;
                try (var statement = connection.prepareStatement(
                    "UPDATE " + table + " SET " + key + " = ? WHERE ContainerID = ?;")) {
                    statement.setString(1, value);
                    statement.setInt(2, id);
                    if (statement.executeUpdate() != 1) {
                        throw new SQLException("Drawer metadata update did not affect exactly one row");
                    }
                }
                try (var statement = connection.prepareStatement(
                    "SELECT " + key + " FROM " + table + " WHERE ContainerID = ?;")) {
                    statement.setInt(1, id);
                    try (var rows = statement.executeQuery()) {
                        if (!rows.next() || !value.equals(rows.getString(1)) || rows.next()) {
                            throw new SQLException("Drawer metadata readback mismatch");
                        }
                    }
                }
            });
        } catch (SQLException | RuntimeException | Error cause) {
            quarantine(cause);
            throw cause;
        }
    }

    void execute(Connection connection, DrawerStartupTransaction.Work work) throws SQLException {
        requireIdle(connection);
        try {
            connection.setAutoCommit(false);
        } catch (SQLException | RuntimeException | Error cause) {
            quarantine(cause);
            throw cause;
        }
        try {
            work.run();
        } catch (SQLException | RuntimeException | Error cause) {
            // A known work failure can retry only after both rollback and idle
            // restoration succeeded. Never restore auto-commit on failed rollback.
            try {
                connection.rollback();
                connection.setAutoCommit(true);
                requireIdle(connection);
            } catch (SQLException | RuntimeException | Error recoveryFailure) {
                if (recoveryFailure != cause) cause.addSuppressed(recoveryFailure);
                quarantine(cause);
            }
            throw cause;
        }
        try {
            connection.commit();
        } catch (SQLException | RuntimeException | Error cause) {
            // A commit can fail after reaching disk. Preserve absolute receipts;
            // never authorize more SQL or restore auto-commit on this connection.
            quarantine(cause);
            try {
                connection.rollback();
            } catch (SQLException | RuntimeException | Error rollbackFailure) {
                if (rollbackFailure != cause) cause.addSuppressed(rollbackFailure);
            }
            throw cause;
        }
        try {
            connection.setAutoCommit(true);
            requireIdle(connection);
        } catch (SQLException | RuntimeException | Error cause) {
            quarantine(cause);
            throw cause;
        }
    }
}

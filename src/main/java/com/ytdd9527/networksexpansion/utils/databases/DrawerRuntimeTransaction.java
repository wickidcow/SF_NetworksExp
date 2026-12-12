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

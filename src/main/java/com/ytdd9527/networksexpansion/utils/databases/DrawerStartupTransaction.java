package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.SQLException;

/** Startup-only transaction: failure never authorizes further SQL or cache admission. */
final class DrawerStartupTransaction {
    private DrawerStartupTransaction() { }

    @FunctionalInterface
    interface Work {
        void run() throws SQLException;
    }

    static void execute(Connection connection, Work work) throws SQLException {
        if (!connection.getAutoCommit()) {
            throw new SQLException("Networks startup requires an idle, exclusively owned transaction");
        }
        connection.setAutoCommit(false);
        try {
            work.run();
            connection.commit();
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                connection.rollback();
            } catch (SQLException | RuntimeException | Error rollbackFailure) {
                if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
            }
            // Do not call setAutoCommit(true), even after successful rollback: the
            // startup owner must close the failed connection, not reuse it.
            throw failure;
        }
        connection.setAutoCommit(true);
    }
}

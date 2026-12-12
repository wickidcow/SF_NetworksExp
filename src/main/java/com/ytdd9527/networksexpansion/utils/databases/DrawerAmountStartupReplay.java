package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

/** Startup-only amount recovery: verify the selected balances before releasing their receipt. */
final class DrawerAmountStartupReplay {
    private DrawerAmountStartupReplay() {
    }

    @FunctionalInterface
    interface Write {
        void run() throws SQLException;
    }

    static void apply(Connection connection, Map<Integer, ? extends Map<Integer, Integer>> changes,
                      Write write) throws SQLException {
        if (!connection.getAutoCommit()) {
            throw new SQLException("Networks amount recovery requires its own transaction");
        }
        int synchronous;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA synchronous;")) {
            if (!result.next()) {
                throw new SQLException("Could not read SQLite durability mode for Networks amount recovery");
            }
            synchronous = result.getInt(1);
            if (result.wasNull() || synchronous < 0 || synchronous > 3) {
                throw new SQLException("Invalid SQLite durability mode for Networks amount recovery");
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA synchronous = FULL;");
        }
        try {
            connection.setAutoCommit(false);
            try {
                write.run();
                verifyRows(connection, changes);
                connection.commit();
            } catch (SQLException | RuntimeException | Error failure) {
                try {
                    connection.rollback();
                    connection.setAutoCommit(true);
                } catch (SQLException rollback) {
                    // In particular, never implicitly commit an uncertain transaction by
                    // restoring auto-commit after a failed rollback. Startup must fail.
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
            connection.setAutoCommit(true);
            // A replay can be a no-op when the earlier NORMAL WAL transaction already
            // committed. Force its WAL frames as well before allowing receipt retirement.
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("PRAGMA wal_checkpoint(FULL);")) {
                if (!result.next() || result.getInt(1) != 0 || result.getInt(2) < 0
                    || result.getInt(3) != result.getInt(2)) {
                    throw new SQLException("Could not fully checkpoint recovered Networks drawer amounts");
                }
            }
            verifyRows(connection, changes);
        } finally {
            if (connection.getAutoCommit()) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA synchronous = " + synchronous + ';');
                }
            }
        }
    }

    private static void verifyRows(Connection connection, Map<Integer, ? extends Map<Integer, Integer>> changes)
        throws SQLException {
        String sql = "SELECT Amount, typeof(Amount) FROM " + DataTables.ITEM_STORED
            + " WHERE ContainerID = ? AND ItemID = ?;";
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            for (var container : changes.entrySet()) {
                for (var item : container.getValue().entrySet()) {
                    select.setInt(1, container.getKey());
                    select.setInt(2, item.getKey());
                    try (ResultSet row = select.executeQuery()) {
                        boolean exists = row.next();
                        int amount = item.getValue();
                        if (amount < 0 ? exists : !exists || !Integer.toString(amount).equals(row.getString(1))
                            || !"text".equals(row.getString(2)) || row.next()) {
                            throw new SQLException("Networks amount recovery readback mismatch for "
                                + container.getKey() + ':' + item.getKey());
                        }
                    }
                }
            }
        }
    }
}

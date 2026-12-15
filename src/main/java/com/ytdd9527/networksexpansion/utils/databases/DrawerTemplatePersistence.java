package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.function.Consumer;

/** Persist exact drawer template receipts without committing an uncertain transaction. */
final class DrawerTemplatePersistence {
    private DrawerTemplatePersistence() {
    }

    static void persist(Connection connection, Map<Integer, String> receipts, boolean startup) throws SQLException {
        persist(connection, receipts, startup, ignored -> { });
    }

    static void persist(Connection connection, Map<Integer, String> receipts, boolean startup,
                        Consumer<Throwable> quarantine) throws SQLException {
        boolean[] uncertain = {false};
        Consumer<Throwable> markUncertain = failure -> {
            uncertain[0] = true;
            quarantine.accept(failure);
        };
        if (!connection.getAutoCommit()) {
            throw new SQLException("Networks item-template persistence requires its own transaction");
        }
        int synchronous;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA synchronous;")) {
            if (!result.next()) {
                throw new SQLException("Could not read SQLite durability mode");
            }
            synchronous = result.getInt(1);
            if (result.wasNull() || synchronous < 0 || synchronous > 3) {
                throw new SQLException("Invalid SQLite durability mode");
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA synchronous = FULL;");
        }
        Throwable primary = null;
        try {
            begin(connection, markUncertain);
            boolean inserted;
            try {
                requireNoTemplateTriggers(connection);
                inserted = insertMissing(connection, receipts);
                verify(connection, receipts);
            } catch (SQLException | RuntimeException | Error failure) {
                rollback(connection, failure, markUncertain);
                throw failure;
            }
            try {
                connection.commit();
            } catch (SQLException | RuntimeException | Error failure) {
                // A reported commit failure is not proof that nothing reached disk.
                // Preserve the receipt and prohibit reuse, even after rollback.
                markUncertain.accept(failure);
                try {
                    connection.rollback();
                } catch (SQLException | RuntimeException | Error rollbackFailure) {
                    if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
                }
                closeUncertain(connection, failure, markUncertain);
                throw failure;
            }
            end(connection, markUncertain);
            if (startup || !inserted) {
                try (Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("PRAGMA wal_checkpoint(FULL);")) {
                    if (!result.next() || result.getInt(1) != 0 || result.getInt(2) < 0
                        || result.getInt(3) != result.getInt(2)) {
                        throw new SQLException("Could not fully checkpoint recovered Networks item identities");
                    }
                }
            }
            verify(connection, receipts);
        } catch (SQLException | RuntimeException | Error failure) {
            primary = failure;
            throw failure;
        } finally {
            try {
                if (!uncertain[0] && !connection.isClosed() && connection.getAutoCommit()) {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("PRAGMA synchronous = " + synchronous + ';');
                    }
                }
            } catch (SQLException | RuntimeException | Error failure) {
                closeUncertain(connection, failure, markUncertain);
                if (primary != null) {
                    if (primary != failure) primary.addSuppressed(failure);
                } else {
                    throw failure;
                }
            }
        }
    }

    private static void requireNoTemplateTriggers(Connection connection) throws SQLException {
        String query = "SELECT 1 FROM main.sqlite_master WHERE type = 'trigger'"
            + " AND tbl_name = 'ItemStack' COLLATE NOCASE UNION ALL SELECT 1 FROM sqlite_temp_master"
            + " WHERE type = 'trigger' AND tbl_name = 'ItemStack' COLLATE NOCASE LIMIT 1";
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(query)) {
            if (rows.next()) {
                throw new SQLException("Networks drawer item-template triggers are unsupported; receipts retained");
            }
        }
    }

    private static boolean insertMissing(Connection connection, Map<Integer, String> receipts) throws SQLException {
        boolean inserted = false;
        try (PreparedStatement select = connection.prepareStatement(
                 "SELECT Item, typeof(Item) FROM main." + DataTables.ITEM_STACK + " WHERE ItemID = ?;");
             PreparedStatement insert = connection.prepareStatement(
                 "INSERT INTO main." + DataTables.ITEM_STACK + " (ItemID, Item) VALUES (?,?);")) {
            for (Map.Entry<Integer, String> receipt : receipts.entrySet()) {
                select.setInt(1, receipt.getKey());
                boolean exists;
                try (ResultSet row = select.executeQuery()) {
                    exists = row.next();
                    if (exists) {
                        requireExact(row, receipt);
                    }
                }
                if (!exists) {
                    insert.setInt(1, receipt.getKey());
                    insert.setString(2, receipt.getValue());
                    if (insert.executeUpdate() != 1) {
                        throw new SQLException("Networks drawer item-template insert failed for " + receipt.getKey());
                    }
                    inserted = true;
                }
            }
        }
        return inserted;
    }

    private static void verify(Connection connection, Map<Integer, String> receipts) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                 "SELECT Item, typeof(Item) FROM main." + DataTables.ITEM_STACK + " WHERE ItemID = ?;")) {
            for (Map.Entry<Integer, String> receipt : receipts.entrySet()) {
                select.setInt(1, receipt.getKey());
                try (ResultSet row = select.executeQuery()) {
                    if (!row.next()) {
                        throw new SQLException("Missing Networks drawer item identity " + receipt.getKey());
                    }
                    requireExact(row, receipt);
                }
            }
        }
    }

    private static void requireExact(ResultSet row, Map.Entry<Integer, String> receipt) throws SQLException {
        if (!receipt.getValue().equals(row.getString(1)) || !"text".equals(row.getString(2)) || row.next()) {
            throw new SQLException("Conflicting Networks drawer item identity " + receipt.getKey()
                + "; original receipt retained");
        }
    }

    private static void begin(Connection connection, Consumer<Throwable> quarantine) throws SQLException {
        try {
            connection.setAutoCommit(false);
        } catch (SQLException | RuntimeException | Error failure) {
            closeUncertain(connection, failure, quarantine);
            throw failure;
        }
    }

    private static void end(Connection connection, Consumer<Throwable> quarantine) throws SQLException {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException | RuntimeException | Error failure) {
            closeUncertain(connection, failure, quarantine);
            throw failure;
        }
    }

    private static void rollback(Connection connection, Throwable primary, Consumer<Throwable> quarantine) {
        try {
            connection.rollback();
        } catch (SQLException | RuntimeException | Error failure) {
            if (failure != primary) primary.addSuppressed(failure);
            // Setting auto-commit after a failed rollback can commit the very changes
            // that failed validation. Close the uncertain connection instead.
            closeUncertain(connection, primary, quarantine);
            return;
        }
        try {
            end(connection, quarantine);
        } catch (SQLException | RuntimeException | Error failure) {
            if (failure != primary) primary.addSuppressed(failure);
        }
    }

    private static void closeUncertain(Connection connection, Throwable primary, Consumer<Throwable> quarantine) {
        quarantine.accept(primary);
        try {
            connection.close();
        } catch (SQLException | RuntimeException | Error failure) {
            if (failure != primary) primary.addSuppressed(failure);
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.List;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * SQL-only compare-and-swap for an already authorized, journaled, quiescent
 * drawer texture migration. The caller owns the transaction and final commit.
 * No runtime caller until the owner, durable receipt and identity guards exist.
 */
final class DrawerTextureRowUpdate {
    private static final int MAX_BATCH = 128;
    private static final String READ = "SELECT Item, typeof(Item), typeof(ItemID) FROM ItemStack WHERE ItemID COLLATE BINARY = ?";
    private static final String UPDATE = "UPDATE ItemStack SET Item = ? WHERE ItemID COLLATE BINARY = ? AND Item COLLATE BINARY = ? AND typeof(Item) = 'text' AND typeof(ItemID) = 'text'";

    record Change(String id, String before, String after) {
        Change {
            Objects.requireNonNull(id);
            Objects.requireNonNull(before);
            Objects.requireNonNull(after);
            int parsed = Integer.parseInt(id);
            if (parsed < 0 || !Integer.toString(parsed).equals(id) || before.isEmpty() || after.isEmpty()
                || before.equals(after)) {
                throw new IllegalArgumentException("Invalid exact drawer texture row change");
            }
        }
    }

    private DrawerTextureRowUpdate() {
    }

    static void applyInTransaction(Connection connection, List<Change> proposed) throws SQLException {
        List<Change> changes = List.copyOf(proposed);
        if (changes.isEmpty() || changes.size() > MAX_BATCH || connection.getAutoCommit()) {
            throw new SQLException("Drawer texture update requires a bounded caller-owned transaction");
        }
        Set<String> ids = new HashSet<>();
        for (Change change : changes) {
            if (!ids.add(change.id())) {
                throw new SQLException("Duplicate drawer texture row ID");
            }
        }
        Savepoint savepoint = connection.setSavepoint();
        try {
            // Unknown triggers could mutate stock or owner rows during a template-only UPDATE.
            try (var statement = connection.createStatement(); var result = statement.executeQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'trigger' UNION ALL "
                    + "SELECT 1 FROM sqlite_temp_master WHERE type = 'trigger' LIMIT 1")) {
                if (result.next()) throw new SQLException("Drawer texture update refused an unexpected trigger");
            }
            try (PreparedStatement read = connection.prepareStatement(READ);
                 PreparedStatement update = connection.prepareStatement(UPDATE)) {
                for (Change change : changes) requireRow(read, change.id(), change.before());
                for (Change change : changes) {
                    update.setString(1, change.after());
                    update.setString(2, change.id());
                    update.setString(3, change.before());
                    if (update.executeUpdate() != 1) throw new SQLException("Drawer texture row changed before write");
                }
                for (Change change : changes) requireRow(read, change.id(), change.after());
            }
            connection.releaseSavepoint(savepoint);
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
            } catch (SQLException rollback) {
                // Caller must abort, retain the original receipt and never commit on this path.
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    private static void requireRow(PreparedStatement read, String id, String expected) throws SQLException {
        read.setString(1, id);
        try (ResultSet result = read.executeQuery()) {
            if (!result.next() || !expected.equals(result.getString(1)) || !"text".equals(result.getString(2))
                || !"text".equals(result.getString(3)) || result.next()) {
                throw new SQLException("Drawer texture row missing, changed or has an unsupported representation: " + id);
            }
        }
    }
}

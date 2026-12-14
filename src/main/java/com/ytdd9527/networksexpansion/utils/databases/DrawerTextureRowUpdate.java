package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * SQL-only compare-and-swap for an already authorized, journaled, quiescent
 * drawer texture migration. The caller owns the transaction and final commit.
 * No runtime caller until the owner, durable receipt and identity guards exist.
 */
final class DrawerTextureRowUpdate {
    private static final int MAX_BATCH = 128;
    private static final String READ = "SELECT Item, typeof(Item), typeof(ItemID) FROM main.ItemStack WHERE ItemID COLLATE BINARY = ?";
    private static final String UPDATE = "UPDATE main.ItemStack SET Item = ? WHERE ItemID COLLATE BINARY = ? AND Item COLLATE BINARY = ? AND typeof(Item) = 'text' AND typeof(ItemID) = 'text'";

    enum ReceiptState { ALL_BEFORE, ALL_AFTER, CONFLICT }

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

    private static List<Change> checkedChanges(Connection connection, List<Change> proposed) throws SQLException {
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
        return changes;
    }

    /** Read-only classification, not permission to replay or discard a receipt. */
    static ReceiptState inspectInTransaction(Connection connection, List<Change> proposed) throws SQLException {
        return inspectInTransaction(connection, proposed, false);
    }

    static ReceiptState inspectInTransaction(Connection connection, List<Change> proposed, boolean sqlReceipts)
            throws SQLException {
        List<Change> changes = checkedChanges(connection, proposed);
        DrawerTextureSchemaGuard.requireSupported(connection, sqlReceipts);
        boolean sawBefore = false;
        boolean sawAfter = false;
        try (PreparedStatement read = connection.prepareStatement(READ)) {
            for (Change change : changes) {
                String observed = readExactText(read, change.id());
                if (change.before().equals(observed)) sawBefore = true;
                else if (change.after().equals(observed)) sawAfter = true;
                else return ReceiptState.CONFLICT;
                if (sawBefore && sawAfter) return ReceiptState.CONFLICT;
            }
        }
        return sawBefore ? ReceiptState.ALL_BEFORE : ReceiptState.ALL_AFTER;
    }

    static void applyInTransaction(Connection connection, List<Change> proposed) throws SQLException {
        applyInTransaction(connection, proposed, false);
    }

    static void applyInTransaction(Connection connection, List<Change> proposed, boolean sqlReceipts)
            throws SQLException {
        List<Change> changes = checkedChanges(connection, proposed);
        Savepoint savepoint = connection.setSavepoint();
        boolean attemptedWrite = false;
        try {
            DrawerTextureSchemaGuard.requireSupported(connection, sqlReceipts);
            try (PreparedStatement read = connection.prepareStatement(READ);
                 PreparedStatement update = connection.prepareStatement(UPDATE)) {
                for (Change change : changes) requireRow(read, change.id(), change.before());
                for (Change change : changes) {
                    update.setString(1, change.after());
                    update.setString(2, change.id());
                    update.setString(3, change.before());
                    attemptedWrite = true;
                    if (update.executeUpdate() != 1) throw new SQLException("Drawer texture row changed before write");
                }
                for (Change change : changes) requireRow(read, change.id(), change.after());
            }
            connection.releaseSavepoint(savepoint);
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.rollback(savepoint);
                // A JDBC rollback return is not proof. If a write might have happened,
                // require every original row before reporting a verified savepoint rollback.
                if (attemptedWrite) {
                    try (PreparedStatement read = connection.prepareStatement(READ)) {
                        for (Change change : changes) requireRow(read, change.id(), change.before());
                    }
                }
                connection.releaseSavepoint(savepoint);
            } catch (SQLException | RuntimeException rollback) {
                // Caller must abort, retain the original receipt and never commit on this path.
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    private static String readExactText(PreparedStatement read, String id) throws SQLException {
        read.setString(1, id);
        try (ResultSet result = read.executeQuery()) {
            if (!result.next() || !"text".equals(result.getString(2)) || !"text".equals(result.getString(3))) {
                return null;
            }
            String observed = result.getString(1);
            return result.next() ? null : observed;
        }
    }

    private static void requireRow(PreparedStatement read, String id, String expected) throws SQLException {
        if (!expected.equals(readExactText(read, id))) {
            throw new SQLException("Drawer texture row missing, changed or has an unsupported representation: " + id);
        }
    }
}

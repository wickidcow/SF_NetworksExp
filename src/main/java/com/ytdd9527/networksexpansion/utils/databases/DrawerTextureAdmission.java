package com.ytdd9527.networksexpansion.utils.databases;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/**
 * Read-only pre-admission for a quiescent, caller-owned drawer migration.
 * SQL keys must map injectively to the int keys used by runtime hydration.
 * This does not acquire the owner lock or validate item serialization/semantic identity.
 */
final class DrawerTextureAdmission {
    static final int MAX_TEMPLATES = 16_384;
    static final long MAX_TEMPLATE_BYTES = 32L * 1024 * 1024;

    static final int MAX_LEDGER_ROWS = 262_144;
    static final long MAX_LEDGER_BYTES = 32L * 1024 * 1024;
    static final long MAX_LEDGER_FIELD_BYTES = 1024L * 1024;

    private DrawerTextureAdmission() { }

    static void requireSupported(Connection connection, Path amountJournal, Path templateJournal) throws SQLException {
        requireSupported(connection, amountJournal, templateJournal, false);
    }

    static void requireSupported(Connection connection, Path amountJournal, Path templateJournal, boolean sqlReceipts)
            throws SQLException {
        requireAbsent(amountJournal);
        requireAbsent(templateJournal);
        DrawerTextureSchemaGuard.requireSupported(connection, sqlReceipts);
        requireTemplateBudget(connection, 0);
        requireLedgerBudget(connection);
        requireNoRow(connection, "SELECT 1 FROM main.ItemStack WHERE " + invalidInt("ItemID")
            + " OR typeof(Item) <> 'text' OR length(Item) = 0 OR instr(Item, char(0)) > 0 LIMIT 1", "item template");
        requireNoRow(connection, "SELECT 1 FROM main.Container WHERE " + invalidInt("ContainerID")
            + " LIMIT 1", "container identity");
        // Match the SQL types and domains required by ordinary header hydration.
        // REAL is rejected too (SQLite's decimal conversion is lossy).
        int tierCount = com.balugaq.netex.api.enums.StorageUnitType.values().length;
        requireNoRow(connection, "SELECT 1 FROM main.Container WHERE typeof(PlayerUUID) <> 'text'"
            + " OR typeof(LastLocation) <> 'text' OR typeof(SizeType) <> 'integer'"
            + " OR SizeType NOT BETWEEN 0 AND " + (tierCount - 1)
            + " OR typeof(IsPlaced) <> 'integer' OR IsPlaced NOT IN (0,1) LIMIT 1", "invalid container header domain");
        requireNoRow(connection, "SELECT 1 FROM main.Container WHERE IsPlaced = 1"
            + " GROUP BY LastLocation COLLATE BINARY HAVING count(*) > 1 LIMIT 1", "ambiguous placed container location");
        // One bounded cursor, not one query per drawer. This is syntax-only:
        // actual world availability belongs to the primary-thread runtime.
        try (var sql = connection.createStatement(); var rows = sql.executeQuery(
            "SELECT PlayerUUID, IsPlaced, LastLocation FROM main.Container")) {
            while (rows.next()) {
                if (!DrawerHeaderIdentity.canonicalOwner(rows.getString(1))
                    || (rows.getInt(2) == 1 && !DrawerHeaderIdentity.canonicalPlacedLocation(rows.getString(3)))) {
                    throw new SQLException("Drawer texture admission deferred: invalid owner or placed location");
                }
            }
        }
        requireNoRow(connection, "SELECT 1 FROM main.ItemStored WHERE " + invalidInt("ContainerID")
            + " OR " + invalidInt("ItemID") + " OR " + invalidInt("Amount") + " LIMIT 1", "stock identity or amount");
        requireNoRow(connection, "SELECT 1 FROM main.ItemStored s WHERE NOT EXISTS "
            + "(SELECT 1 FROM main.ItemStack i WHERE i.ItemID = s.ItemID COLLATE BINARY) OR NOT EXISTS "
            + "(SELECT 1 FROM main.Container c WHERE c.ContainerID = s.ContainerID COLLATE BINARY) LIMIT 1",
            "orphan stock");
        // Caller must keep admission and transaction under the same exclusive owner boundary.
        requireAbsent(amountJournal);
        requireAbsent(templateJournal);
    }

    /** Count persisted bytes before JDBC materializes a template or a receipt hashes its payload. */
    static void requireTemplateBudget(Connection connection, long reservedBytes) throws SQLException {
        if (reservedBytes < 0 || reservedBytes > MAX_TEMPLATE_BYTES) {
            throw new SQLException("Drawer texture payload budget exhausted");
        }
        try (var statement = connection.createStatement();
             var size = statement.executeQuery(
                 "SELECT count(*), coalesce(sum(length(CAST(Item AS BLOB))), 0) FROM main.ItemStack")) {
            if (!size.next() || size.getLong(1) < 0 || size.getLong(1) > MAX_TEMPLATES
                || size.getLong(2) < 0 || size.getLong(2) > MAX_TEMPLATE_BYTES - reservedBytes) {
                throw new SQLException("Drawer texture snapshot budget exhausted");
            }
        }
    }

    /**
     * Bound non-template rows before receipt snapshot ORDER BY/hex materialization.
     * SQLite CHAR/VARCHAR declarations do not constrain persisted lengths. Count
     * actual bytes across all three tables; never truncate or skip oversized rows.
     */
    static void requireLedgerBudget(Connection connection) throws SQLException {
        long remainingRows = MAX_LEDGER_ROWS;
        long remainingBytes = MAX_LEDGER_BYTES;
        for (List<String> table : List.of(
                List.of("Container", "ContainerID", "PlayerUUID", "SizeType", "IsPlaced", "LastLocation"),
                List.of("ItemStored", "ContainerID", "ItemID", "Amount"),
                List.of("Environment", "VarName", "VarValue"))) {
            List<String> lengths = table.subList(1, table.size()).stream()
                .map(column -> "length(CAST(" + column + " AS BLOB))").toList();
            // All identifiers come exclusively from the fixed schema above.
            String query = "SELECT count(*), coalesce(sum(" + String.join(" + ", lengths)
                + "), 0), coalesce(max(max(" + String.join(", ", lengths) + ")), 0) FROM main." + table.getFirst();
            try (var statement = connection.createStatement(); var size = statement.executeQuery(query)) {
                if (!size.next()) throw new SQLException("Missing drawer ledger size");
                long count = size.getLong(1);
                long bytes = size.getLong(2);
                long field = size.getLong(3);
                if (count < 0 || count > remainingRows || bytes < 0 || bytes > remainingBytes
                    || field < 0 || field > MAX_LEDGER_FIELD_BYTES) {
                    throw new SQLException("Drawer texture ledger snapshot budget exhausted: " + table.getFirst());
                }
                remainingRows -= count;
                remainingBytes -= bytes;
            }
        }
    }

    private static String invalidInt(String column) {
        // SQLite CHAR affinity keeps canonical int writes as TEXT. JDBC getInt would otherwise
        // collapse distinct keys (e.g. 10 and 010) into a single Java cache identity.
        return "typeof(" + column + ") <> 'text' OR " + column + " COLLATE BINARY <> CAST(CAST("
            + column + " AS INTEGER) AS TEXT) OR CAST(" + column + " AS INTEGER) NOT BETWEEN 0 AND 2147483647";
    }

    private static void requireNoRow(Connection connection, String query, String reason) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(query)) {
            if (result.next()) throw new SQLException("Drawer texture admission deferred: " + reason);
        }
    }

    private static void requireAbsent(Path journal) throws SQLException {
        if (!Files.notExists(journal, LinkOption.NOFOLLOW_LINKS)
            || !Files.notExists(journal.resolveSibling(journal.getFileName() + ".tmp"), LinkOption.NOFOLLOW_LINKS)) {
            throw new SQLException("Drawer texture admission deferred: unresolved or inaccessible journal");
        }
    }
}

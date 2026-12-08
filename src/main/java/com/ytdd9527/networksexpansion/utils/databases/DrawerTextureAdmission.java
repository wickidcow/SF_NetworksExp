package com.ytdd9527.networksexpansion.utils.databases;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Read-only pre-admission for a quiescent, caller-owned drawer migration.
 * SQL keys must map injectively to the int keys used by runtime hydration.
 * This does not acquire the owner lock or validate item serialization/semantic identity.
 */
final class DrawerTextureAdmission {
    static final int MAX_TEMPLATES = 16_384;
    static final long MAX_TEMPLATE_BYTES = 32L * 1024 * 1024;

    private DrawerTextureAdmission() { }

    static void requireSupported(Connection connection, Path amountJournal, Path templateJournal) throws SQLException {
        requireAbsent(amountJournal);
        requireAbsent(templateJournal);
        DrawerTextureSchemaGuard.requireSupported(connection);
        requireTemplateBudget(connection, 0);
        requireNoRow(connection, "SELECT 1 FROM main.ItemStack WHERE " + invalidInt("ItemID")
            + " OR typeof(Item) <> 'text' OR length(Item) = 0 OR instr(Item, char(0)) > 0 LIMIT 1", "item template");
        requireNoRow(connection, "SELECT 1 FROM main.Container WHERE " + invalidInt("ContainerID")
            + " LIMIT 1", "container identity");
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

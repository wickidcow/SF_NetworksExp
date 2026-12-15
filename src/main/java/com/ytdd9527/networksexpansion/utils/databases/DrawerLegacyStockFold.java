package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;

/** Only fold legacy stock in its known schema, with exact grouped-stock readback. */
final class DrawerLegacyStockFold {
    private DrawerLegacyStockFold() { }

    static void requireKnownSchema(Connection connection) throws SQLException {
        if (connection.getAutoCommit()) throw new SQLException("Networks stock schema admission requires a transaction");
        try (var sql = connection.createStatement()) {
            try (var rows = sql.executeQuery("SELECT type, sql FROM main.sqlite_master WHERE name = 'ItemStored' COLLATE NOCASE")) {
                if (!rows.next() || !"table".equals(rows.getString(1))
                    || !normalize(DataTables.ITEM_STORED_CREATION).equals(normalize(rows.getString(2))) || rows.next()) {
                    throw new SQLException("Unsupported legacy Networks stock table; original rows retained");
                }
            }
            // DELETE/INSERT can fire external triggers or cascade into other tables even
            // when the stock balance itself is unchanged. Do not alter those schemas.
            try (var rows = sql.executeQuery("SELECT 1 FROM main.sqlite_master WHERE type = 'trigger'"
                + " AND tbl_name = 'ItemStored' COLLATE NOCASE UNION ALL SELECT 1 FROM sqlite_temp_master"
                + " WHERE type = 'trigger' AND tbl_name = 'ItemStored' COLLATE NOCASE LIMIT 1")) {
                if (rows.next()) throw new SQLException("Legacy Networks stock triggers are unsupported; original rows retained");
            }
            try (var rows = sql.executeQuery("SELECT 1 FROM main.sqlite_master m, pragma_foreign_key_list(m.name,'main') f"
                + " WHERE m.type = 'table' AND f.[table] = 'ItemStored' COLLATE NOCASE LIMIT 1")) {
                if (rows.next()) throw new SQLException("Legacy Networks stock foreign references are unsupported; original rows retained");
            }
        }
    }

    static void fold(Connection connection) throws SQLException {
        requireKnownSchema(connection);
        try (var sql = connection.createStatement()) {
            // This is a fresh runtime connection. An unexpected temporary table is a conflict,
            // not a license to drop another owner's data. All stock operations target main.
            sql.execute("CREATE TEMP TABLE Networks_ItemStored_Merged AS "
                + "SELECT ContainerID, ItemID, SUM(CAST(Amount AS INTEGER)) AS Amount "
                + "FROM main.ItemStored GROUP BY ContainerID, ItemID");
            try (var rows = sql.executeQuery("SELECT 1 FROM temp.Networks_ItemStored_Merged WHERE typeof(Amount) <> 'integer'"
                + " OR Amount NOT BETWEEN 0 AND 2147483647 LIMIT 1")) {
                if (rows.next()) throw new SQLException("Legacy Networks stock total exceeds runtime range; original rows retained");
            }
            sql.execute("DELETE FROM main.ItemStored");
            sql.execute("INSERT INTO main.ItemStored (ContainerID, ItemID, Amount)"
                + " SELECT ContainerID, ItemID, Amount FROM temp.Networks_ItemStored_Merged");
            // Require the exact per-owner/per-item after-image, not just a conserved grand total.
            String actual = "SELECT ContainerID, ItemID, Amount FROM main.ItemStored";
            String expected = "SELECT ContainerID, ItemID, CAST(Amount AS TEXT) FROM temp.Networks_ItemStored_Merged";
            try (var rows = sql.executeQuery("SELECT 1 WHERE (SELECT count(*) FROM main.ItemStored)"
                + " <> (SELECT count(*) FROM temp.Networks_ItemStored_Merged)"
                + " OR EXISTS (" + actual + " EXCEPT " + expected + ")"
                + " OR EXISTS (" + expected + " EXCEPT " + actual + ")")) {
                if (rows.next()) throw new SQLException("Legacy Networks stock fold readback mismatch; original rows retained");
            }
            sql.execute("DROP TABLE temp.Networks_ItemStored_Merged");
        }
    }

    private static String normalize(String ddl) {
        return ddl == null ? "" : ddl.toLowerCase(Locale.ROOT).replaceAll("\\s+", "")
            .replaceFirst("^createtableifnotexists", "createtable").replaceFirst(";$", "");
    }
}

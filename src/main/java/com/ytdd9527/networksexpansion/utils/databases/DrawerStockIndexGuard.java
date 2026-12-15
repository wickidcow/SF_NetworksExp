package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.SQLException;

/** Proves the named stock index actually enforces the runtime upsert key. */
final class DrawerStockIndexGuard {
    private DrawerStockIndexGuard() { }

    static boolean exists(Connection connection) throws SQLException {
        String index = DataTables.ITEM_STORED_UNIQUE_INDEX;
        try (var statement = connection.prepareStatement(
            "SELECT type, tbl_name FROM main.sqlite_master WHERE name = ? COLLATE NOCASE")) {
            statement.setString(1, index);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return false;
                if (!"index".equals(rows.getString(1)) || !DataTables.ITEM_STORED.equalsIgnoreCase(rows.getString(2))
                    || rows.next()) throw invalid();
            }
        }
        try (var statement = connection.prepareStatement(
            "SELECT [unique], partial FROM pragma_index_list('ItemStored','main') WHERE name = ? COLLATE NOCASE")) {
            statement.setString(1, index);
            try (var rows = statement.executeQuery()) {
                if (!rows.next() || rows.getInt(1) != 1 || rows.getInt(2) != 0 || rows.next()) throw invalid();
            }
        }
        try (var statement = connection.prepareStatement(
            "SELECT seqno,name,coll,desc FROM pragma_index_xinfo(?,'main') WHERE key=1 ORDER BY seqno")) {
            statement.setString(1, index);
            try (var rows = statement.executeQuery()) {
                int position = 0;
                String[] columns = {"ContainerID", "ItemID"};
                while (rows.next()) {
                    if (position >= columns.length || rows.getInt(1) != position
                        || !columns[position].equalsIgnoreCase(rows.getString(2))
                        || !"BINARY".equalsIgnoreCase(rows.getString(3)) || rows.getInt(4) != 0) throw invalid();
                    position++;
                }
                if (position != columns.length) throw invalid();
            }
        }
        return true;
    }

    private static SQLException invalid() {
        return new SQLException("Invalid Networks stock uniqueness index; original rows retained");
    }
}

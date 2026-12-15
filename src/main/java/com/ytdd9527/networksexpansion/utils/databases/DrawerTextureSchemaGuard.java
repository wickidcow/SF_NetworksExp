package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Read-only admission check for the detached drawer texture transaction. Unknown schemas defer. */
final class DrawerTextureSchemaGuard {
    private record ObjectSpec(String type, String table, String sql) { }

    private static final Map<String, ObjectSpec> EXPECTED = Map.ofEntries(
        Map.entry(DataTables.CONTAINER, new ObjectSpec("table", DataTables.CONTAINER, DataTables.CONTAINER_CREATION)),
        Map.entry(DataTables.ITEM_STACK, new ObjectSpec("table", DataTables.ITEM_STACK, DataTables.ITEM_STACK_CREATION)),
        Map.entry(DataTables.ITEM_STORED, new ObjectSpec("table", DataTables.ITEM_STORED, DataTables.ITEM_STORED_CREATION)),
        Map.entry(DataTables.ENVIRONMENT, new ObjectSpec("table", DataTables.ENVIRONMENT, DataTables.ENVIRONMENT_CREATION)),
        Map.entry("sqlite_autoindex_Container_1", new ObjectSpec("index", DataTables.CONTAINER, null)),
        Map.entry("sqlite_autoindex_ItemStack_1", new ObjectSpec("index", DataTables.ITEM_STACK, null)),
        Map.entry("sqlite_autoindex_Environment_1", new ObjectSpec("index", DataTables.ENVIRONMENT, null)),
        Map.entry(DataTables.ITEM_STORED_UNIQUE_INDEX, new ObjectSpec("index", DataTables.ITEM_STORED,
            "CREATE UNIQUE INDEX " + DataTables.ITEM_STORED_UNIQUE_INDEX + " ON ItemStored (ContainerID, ItemID)")),
        Map.entry(DataTables.CONTAINER_LOCATION_INDEX, new ObjectSpec("index", DataTables.CONTAINER,
            "CREATE INDEX " + DataTables.CONTAINER_LOCATION_INDEX + " ON Container (IsPlaced, LastLocation)"))
    );

    private DrawerTextureSchemaGuard() { }

    static void requireSupported(Connection connection) throws SQLException {
        requireSupported(connection, false);
    }

    /** Explicit opt-in schema mode; the original file receipt schema remains exact. */
    static void requireSupported(Connection connection, boolean sqlReceipts) throws SQLException {
        Map<String, ObjectSpec> expectedObjects = EXPECTED;
        if (sqlReceipts) {
            expectedObjects = new java.util.HashMap<>(EXPECTED);
            expectedObjects.put(DrawerSqlReceiptStore.PASS_TABLE, new ObjectSpec("table",
                DrawerSqlReceiptStore.PASS_TABLE, DrawerSqlReceiptStore.PASS_DDL));
            expectedObjects.put(DrawerSqlReceiptStore.BATCH_TABLE, new ObjectSpec("table",
                DrawerSqlReceiptStore.BATCH_TABLE, DrawerSqlReceiptStore.BATCH_DDL));
        }
        if (connection.getAutoCommit()) {
            throw new SQLException("Drawer schema verification requires the caller transaction");
        }
        try (var statement = connection.createStatement()) {
            boolean main = false;
            try (var databases = statement.executeQuery("PRAGMA database_list")) {
                while (databases.next()) {
                    String name = databases.getString("name");
                    if ("main".equals(name)) {
                        String file = databases.getString("file");
                        if (file == null || file.isBlank()) throw new SQLException("Drawer main database must be file-backed");
                        main = true;
                    } else if (!"temp".equals(name)) throw new SQLException("Attached drawer database is unsupported");
                }
            }
            if (!main) throw new SQLException("Missing main drawer database");
            try (var temporary = statement.executeQuery("SELECT 1 FROM sqlite_temp_master LIMIT 1")) {
                if (temporary.next()) throw new SQLException("Temporary drawer schema objects are unsupported");
            }
            // The production DataSource requests WAL. FULL synchronous by itself does not
            // guarantee savepoint rollback or crash atomicity when the journal is OFF or MEMORY.
            try (var journal = statement.executeQuery("PRAGMA main.journal_mode")) {
                if (!journal.next() || !"wal".equalsIgnoreCase(journal.getString(1))) {
                    throw new SQLException("Drawer texture migration requires the production WAL journal mode");
                }
            }
            try (var durability = statement.executeQuery("PRAGMA main.synchronous")) {
                if (!durability.next() || durability.getInt(1) < 2) {
                    throw new SQLException("Drawer texture migration requires FULL or EXTRA SQLite durability");
                }
            }
            Set<String> seen = new HashSet<>();
            try (var schema = statement.executeQuery("SELECT type, name, tbl_name, sql FROM main.sqlite_master")) {
                while (schema.next()) {
                    String name = schema.getString("name");
                    ObjectSpec expected = expectedObjects.get(name);
                    if (expected == null || !seen.add(name) || !expected.type().equals(schema.getString("type"))
                        || !expected.table().equals(schema.getString("tbl_name"))
                        || !java.util.Objects.equals(normalize(expected.sql()), normalize(schema.getString("sql")))) {
                        throw new SQLException("Unsupported drawer schema object: " + name);
                    }
                }
            }
            if (!seen.equals(expectedObjects.keySet())) throw new SQLException("Incomplete drawer schema");
        }
    }

    // Compare only against known DDL, not a guessed schema inferred from returned rows.
    private static String normalize(String sql) {
        if (sql == null) return null;
        return sql.toLowerCase(Locale.ROOT).replaceAll("\\s+", "")
            .replaceFirst("^createtableifnotexists", "createtable").replaceFirst(";$", "");
    }
}

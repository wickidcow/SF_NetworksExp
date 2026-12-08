package com.ytdd9527.networksexpansion.utils.databases;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureRowUpdateTest {
    @TempDir Path directory;

    private static Connection seed(String url, boolean constrained) throws SQLException {
        Connection connection = DriverManager.getConnection(url);
        try (var sql = connection.createStatement()) {
            sql.execute(DataTables.CONTAINER_CREATION);
            sql.execute(constrained
                ? "CREATE TABLE ItemStack (ItemID CHAR(8) PRIMARY KEY NOT NULL, Item TEXT NOT NULL CHECK(Item <> 'forbidden'))"
                : DataTables.ITEM_STACK_CREATION);
            sql.execute(DataTables.ITEM_STORED_CREATION);
            sql.execute(DataTables.ENVIRONMENT_CREATION);
            sql.execute("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID, ItemID)");
            sql.execute("INSERT INTO Container VALUES (1,'owner-a',1,1,'placed'), (2,'owner-b',1,0,'offline')");
            sql.execute("INSERT INTO ItemStack VALUES (10,'old-a'), (11,'old-b'), (12,'foreign')");
            sql.execute("INSERT INTO ItemStored VALUES (1,10,2147483647), (2,10,19), (2,11,0), (1,12,7)");
            sql.execute("INSERT INTO Environment VALUES ('NEXT_ITEM_ID',13)");
        }
        return connection;
    }

    private static List<List<String>> rows(Connection connection, String table) throws SQLException {
        List<List<String>> rows = new ArrayList<>();
        try (var sql = connection.createStatement(); var result = sql.executeQuery("SELECT * FROM " + table + " ORDER BY 1,2")) {
            while (result.next()) {
                List<String> row = new ArrayList<>();
                for (int i = 1; i <= result.getMetaData().getColumnCount(); i++) row.add(result.getString(i));
                rows.add(row);
            }
        }
        return rows;
    }

    private static List<List<List<String>>> ownership(Connection connection) throws SQLException {
        return List.of(rows(connection, DataTables.CONTAINER), rows(connection, DataTables.ITEM_STORED),
            rows(connection, DataTables.ENVIRONMENT));
    }

    private static DrawerTextureRowUpdate.Change change(String id, String before, String after) {
        return new DrawerTextureRowUpdate.Change(id, before, after);
    }

    private static void rejectUnchanged(Connection connection, List<DrawerTextureRowUpdate.Change> changes) throws SQLException {
        var before = rows(connection, DataTables.ITEM_STACK);
        var owners = ownership(connection);
        connection.setAutoCommit(false);
        assertThrows(SQLException.class, () -> DrawerTextureRowUpdate.applyInTransaction(connection, changes));
        assertEquals(before, rows(connection, DataTables.ITEM_STACK));
        assertEquals(owners, ownership(connection));
        connection.rollback();
    }

    @Test
    void sharedRowUpdatePreservesAllOwnerStockAndCounterRowsAfterReopen() throws Exception {
        String url = "jdbc:sqlite:" + directory.resolve("drawer.db");
        List<List<List<String>>> owners;
        try (var connection = seed(url, false)) {
            owners = ownership(connection);
            connection.setAutoCommit(false);
            DrawerTextureRowUpdate.applyInTransaction(connection,
                List.of(change("10", "old-a", "new-a"), change("11", "old-b", "new-b")));
            assertEquals(owners, ownership(connection));
            connection.commit();
        }
        try (var connection = DriverManager.getConnection(url)) {
            assertEquals(owners, ownership(connection));
            assertEquals(List.of(List.of("10", "new-a"), List.of("11", "new-b"), List.of("12", "foreign")),
                rows(connection, DataTables.ITEM_STACK));
        }
    }

    @Test
    void staleOrMissingSecondRowCannotPublishFirst() throws Exception {
        try (var connection = seed("jdbc:sqlite::memory:", false)) {
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a"), change("11", "stale", "new-b")));
            connection.setAutoCommit(true);
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a"), change("99", "absent", "new-b")));
        }
    }

    @Test
    void secondSqlWriteFailureRollsBackFirst() throws Exception {
        try (var connection = seed("jdbc:sqlite::memory:", true)) {
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a"), change("11", "old-b", "forbidden")));
        }
    }

    @Test
    void unexpectedPersistentAndTemporaryTriggersCannotChangeStock() throws Exception {
        for (String prefix : List.of("CREATE TRIGGER", "CREATE TEMP TRIGGER")) {
            try (var connection = seed("jdbc:sqlite::memory:", false); var sql = connection.createStatement()) {
                sql.execute(prefix + " foreign_amount AFTER UPDATE ON ItemStack BEGIN UPDATE ItemStored SET Amount = '0'; END");
                rejectUnchanged(connection, List.of(change("10", "old-a", "new-a")));
            }
        }
    }

    @Test
    void callerOwnsCommitAndUnsupportedRowsAreRefused() throws Exception {
        try (var connection = seed("jdbc:sqlite::memory:", false)) {
            var changes = List.of(change("10", "old-a", "new-a"));
            assertThrows(SQLException.class, () -> DrawerTextureRowUpdate.applyInTransaction(connection, changes));
            assertThrows(IllegalArgumentException.class, () -> change("010", "old-a", "new-a"));
            var before = rows(connection, DataTables.ITEM_STACK);
            connection.setAutoCommit(false);
            assertThrows(SQLException.class, () -> DrawerTextureRowUpdate.applyInTransaction(connection,
                List.of(changes.getFirst(), changes.getFirst())));
            DrawerTextureRowUpdate.applyInTransaction(connection, changes);
            connection.rollback();
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
            connection.setAutoCommit(true);
            try (var sql = connection.createStatement()) {
                sql.execute("UPDATE ItemStack SET Item = CAST('old-a' AS BLOB) WHERE ItemID = '10'");
            }
            rejectUnchanged(connection, changes);
        }
    }
}

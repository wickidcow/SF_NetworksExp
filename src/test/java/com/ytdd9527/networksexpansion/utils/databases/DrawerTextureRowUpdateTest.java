package com.ytdd9527.networksexpansion.utils.databases;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.PreparedStatement;
import java.util.concurrent.atomic.AtomicInteger;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureRowUpdateTest {
    @TempDir Path directory;

    private static Connection seed(String url, boolean constrained) throws SQLException {
        Connection connection = DriverManager.getConnection(url);
        try (var sql = connection.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("PRAGMA synchronous=FULL");
            sql.execute(DataTables.CONTAINER_CREATION);
            sql.execute(constrained
                ? "CREATE TABLE ItemStack (ItemID CHAR(8) PRIMARY KEY NOT NULL, Item TEXT NOT NULL CHECK(Item <> 'forbidden'))"
                : DataTables.ITEM_STACK_CREATION);
            sql.execute(DataTables.ITEM_STORED_CREATION);
            sql.execute(DataTables.ENVIRONMENT_CREATION);
            sql.execute("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID, ItemID)");
            sql.execute("CREATE INDEX idx_networks_container_location ON Container(IsPlaced, LastLocation)");
            sql.execute("INSERT INTO Container VALUES (1,'11111111-1111-1111-1111-111111111111',1,1,'abcdef01-2345-6789-abcd-ef0123456789;1;2;3'), (2,'22222222-2222-2222-2222-222222222222',1,0,'offline')");
            sql.execute("INSERT INTO ItemStack VALUES (10,'old-a'), (11,'old-b'), (12,'foreign')");
            sql.execute("INSERT INTO ItemStored VALUES (1,10,2147483647), (2,10,19), (2,11,0), (1,12,7)");
            sql.execute("INSERT INTO Environment VALUES ('NEXT_ITEM_ID',13)");
        }
        return connection;
    }

    private Connection seedTemporary(boolean constrained) throws Exception {
        return seed("jdbc:sqlite:" + Files.createTempFile(directory, "drawer-", ".db"), constrained);
    }

    private static List<List<String>> rows(Connection connection, String table) throws SQLException {
        List<List<String>> rows = new ArrayList<>();
        try (var sql = connection.createStatement(); var result = sql.executeQuery("SELECT * FROM main." + table + " ORDER BY 1,2")) {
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

    private static final String AUTHORIZATION = "a".repeat(64);

    @Test
    void durableTextureReceiptBindsExactRowsAndAllLedgerStateAcrossReopen() throws Exception {
        Path database = directory.resolve("CargoStorageUnits.db");
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path amount = directory.resolve("amount.tsv");
        Path templates = directory.resolve("templates.tsv");
        var changes = List.of(change("10", "b2xkLWE=", "bmV3LWE="), change("11", "b2xkLWI=", "bmV3LWI="));
        try (var connection = seed("jdbc:sqlite:" + database, false); var sql = connection.createStatement()) {
            sql.execute("UPDATE ItemStack SET Item='b2xkLWE=' WHERE ItemID='10'");
            sql.execute("UPDATE ItemStack SET Item='b2xkLWI=' WHERE ItemID='11'");
            connection.setAutoCommit(false);
            var owners = ownership(connection);
            DrawerTextureReceipt.prepare(connection, database, receipt, amount, templates, AUTHORIZATION, changes);
            assertTrue(Files.isRegularFile(receipt));
            assertTrue(Files.readString(receipt).startsWith("# Networks drawer numeric texture receipt v1\n"));
            byte[] before = Files.readAllBytes(receipt);
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.prepare(
                connection, database, receipt, amount, templates, AUTHORIZATION, changes));
            assertArrayEquals(before, Files.readAllBytes(receipt));
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.applyPreparedInTransaction(
                connection, database, receipt, amount, templates, AUTHORIZATION,
                List.of(change("10", "b2xkLWE=", "bmV3LWI="))));
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            DrawerTextureReceipt.applyPreparedInTransaction(
                connection, database, receipt, amount, templates, AUTHORIZATION, changes);
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_AFTER, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            assertEquals(owners, ownership(connection));
            connection.commit();
        }
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             var sql = connection.createStatement()) {
            sql.execute("PRAGMA synchronous=FULL");
            connection.setAutoCommit(false);
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_AFTER, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, "b".repeat(64)));
            sql.execute("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
            assertEquals(DrawerTextureRowUpdate.ReceiptState.CONFLICT, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            connection.rollback();
            sql.execute("UPDATE ItemStack SET Item='different' WHERE ItemID='12'");
            assertEquals(DrawerTextureRowUpdate.ReceiptState.CONFLICT, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            connection.rollback();
            Files.writeString(receipt.resolveSibling(DrawerTextureReceipt.FILE_NAME + ".tmp"), "interrupted");
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            Files.delete(receipt.resolveSibling(DrawerTextureReceipt.FILE_NAME + ".tmp"));
            Files.writeString(receipt, "corrupt");
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            assertTrue(Files.exists(receipt));
        }
    }

    @Test
    void foldedHistoricalReceiptRetainsExactBeforeBytesThroughRollbackAndCommit() throws Exception {
        Path database = directory.resolve("CargoStorageUnits.db");
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path amount = directory.resolve("amount.tsv");
        Path templates = directory.resolve("templates.tsv");
        String folded = "b2xk\r\nLWE=";
        var changes = List.of(change("10", folded, "bmV3LWE="), change("11", "b2xkLWI=", "bmV3LWI="));
        List<List<List<String>>> owners;
        try (var connection = seed("jdbc:sqlite:" + database, false)) {
            try (var update = connection.prepareStatement("UPDATE ItemStack SET Item=? WHERE ItemID=?")) {
                update.setString(1, folded);
                update.setString(2, "10");
                assertEquals(1, update.executeUpdate());
                update.setString(1, "b2xkLWI=");
                update.setString(2, "11");
                assertEquals(1, update.executeUpdate());
            }
            owners = ownership(connection);
            var before = rows(connection, DataTables.ITEM_STACK);
            connection.setAutoCommit(false);
            DrawerTextureReceipt.prepare(connection, database, receipt, amount, templates, AUTHORIZATION, changes);
            assertTrue(Files.readString(receipt).startsWith("# Networks drawer numeric texture receipt v2\n"));
            DrawerTextureReceipt.applyPreparedInTransaction(
                connection, database, receipt, amount, templates, AUTHORIZATION, changes);
            connection.rollback();
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
            assertEquals(owners, ownership(connection));
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            DrawerTextureReceipt.applyPreparedInTransaction(
                connection, database, receipt, amount, templates, AUTHORIZATION, changes);
            connection.commit();
        }
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             var sql = connection.createStatement()) {
            sql.execute("PRAGMA synchronous=FULL");
            connection.setAutoCommit(false);
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_AFTER, DrawerTextureReceipt.inspect(
                connection, database, receipt, amount, templates, AUTHORIZATION));
            assertEquals(owners, ownership(connection));
            assertEquals(List.of(List.of("10", "bmV3LWE="), List.of("11", "bmV3LWI="), List.of("12", "foreign")),
                rows(connection, DataTables.ITEM_STACK));
        }
    }

    @Test
    void receiptRefusesDifferentDatabaseAndNoncanonicalPayloadBeforeWriting() throws Exception {
        Path database = directory.resolve("CargoStorageUnits.db");
        Path other = Files.createDirectory(directory.resolve("foreign")).resolve("CargoStorageUnits.db");
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path amount = directory.resolve("amount.tsv");
        Path templates = directory.resolve("templates.tsv");
        try (var first = seed("jdbc:sqlite:" + database, false);
             var second = seed("jdbc:sqlite:" + other, false);
             var sql = first.createStatement()) {
            sql.execute("UPDATE ItemStack SET Item='b2xkLWE=' WHERE ItemID='10'");
            first.setAutoCommit(false);
            second.setAutoCommit(false);
            var changes = List.of(change("10", "b2xkLWE=", "bmV3LWE="));
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.prepare(
                first, other, receipt, amount, templates, AUTHORIZATION, changes));
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.prepare(
                first, database, receipt, amount, templates, AUTHORIZATION,
                List.of(change("10", "b2xkLWE", "bmV3LWE="))));
            assertFalse(Files.exists(receipt));
            DrawerTextureReceipt.prepare(first, database, receipt, amount, templates, AUTHORIZATION, changes);
            assertThrows(java.io.IOException.class, () -> DrawerTextureReceipt.inspect(
                second, other, receipt, amount, templates, AUTHORIZATION));
            assertTrue(Files.exists(receipt));
        }
    }

    @Test
    void templateBudgetCountsPersistedBytesAndReservesReplacementSpace() throws Exception {
        try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
            // Existing rows: two five-byte templates and one seven-byte template.
            long max = DrawerTextureAdmission.MAX_TEMPLATE_BYTES;
            DrawerTextureAdmission.requireTemplateBudget(connection, max - 17);
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireTemplateBudget(connection, max - 16));
            sql.execute("UPDATE ItemStack SET Item=char(233) WHERE ItemID='12'");
            var before = rows(connection, DataTables.ITEM_STACK);
            var owners = ownership(connection);
            DrawerTextureAdmission.requireTemplateBudget(connection, max - 12);
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireTemplateBudget(connection, max - 11));
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireTemplateBudget(connection, -1));
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
            assertEquals(owners, ownership(connection));
        }
    }

    @Test
    void embeddedNulAndOversizedHistoricalTemplateDeferWithoutMaterialization() throws Exception {
        try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
            var owners = ownership(connection);
            var amount = directory.resolve("amount.tsv");
            var templates = directory.resolve("templates.tsv");
            sql.execute("UPDATE ItemStack SET Item='YQ==' || char(0) || 'suffix' WHERE ItemID='12'");
            var before = rows(connection, DataTables.ITEM_STACK);
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amount, templates));
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
            sql.execute("UPDATE ItemStack SET Item='YQ==' || char(0) || printf('%.*c', 33*1024*1024, 'A') WHERE ItemID='12'");
            try (var result = sql.executeQuery("SELECT length(Item), length(CAST(Item AS BLOB)) FROM ItemStack WHERE ItemID='12'")) {
                assertTrue(result.next());
                assertEquals(4, result.getLong(1));
                assertEquals(33L*1024*1024+5, result.getLong(2));
            }
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireTemplateBudget(connection, 0));
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amount, templates));
            try (var result = sql.executeQuery("SELECT length(CAST(Item AS BLOB)) FROM ItemStack WHERE ItemID='12'")) {
                assertTrue(result.next());
                assertEquals(33L*1024*1024+5, result.getLong(1));
            }
            assertEquals(owners, ownership(connection));
        }
    }

    @Test
    void ledgerBudgetRejectsOversizedFieldsAndUsesRawBytesWithoutMutation() throws Exception {
        try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
            DrawerTextureAdmission.requireLedgerBudget(connection);
            sql.execute("UPDATE Container SET LastLocation=printf('%.*c', 33*1024*1024, 'x') WHERE ContainerID='1'");
            var amount = directory.resolve("amount.tsv");
            var templates = directory.resolve("templates.tsv");
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireLedgerBudget(connection));
            connection.setAutoCommit(false);
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amount, templates));
            try (var result = sql.executeQuery("SELECT length(LastLocation) FROM Container WHERE ContainerID='1'")) {
                assertTrue(result.next());
                assertEquals(33L*1024*1024, result.getLong(1));
            }
            connection.rollback();
            connection.setAutoCommit(true);
            sql.execute("UPDATE Container SET LastLocation='abcdef01-2345-6789-abcd-ef0123456789;1;2;3' WHERE ContainerID='1'");
            sql.execute("UPDATE Environment SET VarValue=zeroblob(1048576)");
            DrawerTextureAdmission.requireLedgerBudget(connection);
            sql.execute("UPDATE Environment SET VarValue=zeroblob(1048577)");
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireLedgerBudget(connection));
            sql.execute("UPDATE Environment SET VarValue='13'");
            sql.execute("UPDATE Container SET LastLocation='x' || char(0) || printf('%.*c', 1048575, 'x') WHERE ContainerID='1'");
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireLedgerBudget(connection));
            try (var result = sql.executeQuery("SELECT length(LastLocation), length(CAST(LastLocation AS BLOB)) FROM Container WHERE ContainerID='1'")) {
                assertTrue(result.next());
                assertEquals(1, result.getLong(1));
                assertEquals(1048577L, result.getLong(2));
            }
            assertEquals("2147483647", rows(connection, DataTables.ITEM_STORED).getFirst().get(2));
        }
    }

    @Test
    void ledgerRowAndByteBudgetsAreSharedAcrossTables() throws Exception {
        try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
            int extra = DrawerTextureAdmission.MAX_LEDGER_ROWS - 7;
            sql.execute("WITH RECURSIVE x(i) AS (VALUES(100) UNION ALL SELECT i+1 FROM x WHERE i<"
                + (99 + extra) + ") INSERT INTO ItemStored SELECT '1', CAST(i AS TEXT), '1' FROM x");
            DrawerTextureAdmission.requireLedgerBudget(connection);
            sql.execute("INSERT INTO Environment VALUES ('extra','1')");
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireLedgerBudget(connection));
            sql.execute("DELETE FROM Environment WHERE VarName='extra'");
            sql.execute("DELETE FROM ItemStored WHERE CAST(ItemID AS INTEGER)>=100");
            sql.execute("WITH RECURSIVE x(i) AS (VALUES(100) UNION ALL SELECT i+1 FROM x WHERE i<132)"
                + " INSERT INTO Container SELECT CAST(i AS TEXT), '11111111-1111-1111-1111-111111111111', 1, 0, zeroblob(1048576) FROM x");
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireLedgerBudget(connection));
            try (var count = sql.executeQuery("SELECT count(*) FROM Container")) {
                assertTrue(count.next());
                assertEquals(35, count.getLong(1));
            }
        }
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
        try (var connection = seedTemporary(false)) {
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a"), change("11", "stale", "new-b")));
            connection.setAutoCommit(true);
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a"), change("99", "absent", "new-b")));
        }
    }

    @Test
    void unrecognizedConstraintDefersBeforeAnyWrite() throws Exception {
        try (var connection = seedTemporary(true)) {
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a"), change("11", "old-b", "forbidden")));
        }
    }

    @Test
    void unexpectedPersistentAndTemporaryTriggersCannotChangeStock() throws Exception {
        for (String prefix : List.of("CREATE TRIGGER", "CREATE TEMP TRIGGER")) {
            try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
                sql.execute(prefix + " foreign_amount AFTER UPDATE ON ItemStack BEGIN UPDATE ItemStored SET Amount = '0'; END");
                rejectUnchanged(connection, List.of(change("10", "old-a", "new-a")));
            }
        }
    }

    @Test
    void callerOwnsCommitAndUnsupportedRowsAreRefused() throws Exception {
        try (var connection = seedTemporary(false)) {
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

    @Test
    void shadowTableCannotReceiveAnUpdateInsteadOfRealDrawer() throws Exception {
        try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
            sql.execute("CREATE TEMP TABLE ItemStack (ItemID CHAR(8) PRIMARY KEY NOT NULL, Item TEXT NOT NULL)");
            sql.execute("INSERT INTO temp.ItemStack VALUES ('10','old-a')");
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a")));
            try (var row = sql.executeQuery("SELECT Item FROM temp.ItemStack WHERE ItemID='10'")) {
                assertTrue(row.next());
                assertEquals("old-a", row.getString(1));
            }
        }
    }

    @Test
    void unexpectedForeignKeySchemaAndOtherObjectsAreRefused() throws Exception {
        for (String ddl : List.of(
            "CREATE TABLE ForeignStock (Amount TEXT REFERENCES ItemStack(Item) ON UPDATE CASCADE)",
            "CREATE INDEX extra_item_index ON ItemStack(Item)",
            "CREATE VIEW extra_view AS SELECT * FROM ItemStack",
            "DROP INDEX idx_networks_container_location",
            "ATTACH DATABASE ':memory:' AS extra",
            "PRAGMA synchronous=NORMAL")) {
            try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
                sql.execute(ddl);
                rejectUnchanged(connection, List.of(change("10", "old-a", "new-a")));
            }
        }
    }

    private static Connection failSecondUpdate(Connection connection, AtomicInteger updates, boolean skipSavepointRollback) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
            new Class<?>[] {Connection.class}, (proxy, method, arguments) -> {
                try {
                    if (skipSavepointRollback && method.getName().equals("rollback")
                        && arguments != null && arguments.length == 1 && arguments[0] instanceof Savepoint) {
                        // Simulate a driver that returns without restoring the original row.
                        return null;
                    }
                    Object result = method.invoke(connection, arguments);
                    if (method.getName().equals("prepareStatement") && arguments[0] instanceof String statement
                        && statement.startsWith("UPDATE main.ItemStack")) {
                        PreparedStatement delegate = (PreparedStatement) result;
                        return Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                            new Class<?>[] {PreparedStatement.class}, (p, m, a) -> {
                                if (m.getName().equals("executeUpdate") && updates.incrementAndGet() == 2) {
                                    throw new SQLException("Injected second SQL write failure");
                                }
                                try {
                                    return m.invoke(delegate, a);
                                } catch (InvocationTargetException failure) {
                                    throw failure.getCause();
                                }
                            });
                    }
                    return result;
                } catch (InvocationTargetException failure) {
                    throw failure.getCause();
                }
            });
    }

    @Test
    void secondSqlWriteFailureRollsBackFirstOnSupportedSchema() throws Exception {
        try (var connection = seedTemporary(false)) {
            var before = rows(connection, DataTables.ITEM_STACK);
            var owners = ownership(connection);
            connection.setAutoCommit(false);
            AtomicInteger updates = new AtomicInteger();
            Connection failing = failSecondUpdate(connection, updates, false);
            assertThrows(SQLException.class, () -> DrawerTextureRowUpdate.applyInTransaction(failing,
                List.of(change("10", "old-a", "new-a"), change("11", "old-b", "new-b"))));
            assertEquals(2, updates.get());
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
            assertEquals(owners, ownership(connection));
            connection.rollback();
        }
    }

    @Test
    void rollbackReturningWithoutRestoringIsReportedAsUnverified() throws Exception {
        try (var connection = seedTemporary(false)) {
            var before = rows(connection, DataTables.ITEM_STACK);
            var owners = ownership(connection);
            connection.setAutoCommit(false);
            AtomicInteger updates = new AtomicInteger();
            SQLException failure = assertThrows(SQLException.class, () -> DrawerTextureRowUpdate.applyInTransaction(
                failSecondUpdate(connection, updates, true),
                List.of(change("10", "old-a", "new-a"), change("11", "old-b", "new-b"))));
            assertEquals(2, updates.get());
            assertEquals(1, failure.getSuppressed().length);
            assertTrue(failure.getSuppressed()[0].getMessage().contains("row missing, changed"));
            assertNotEquals(before, rows(connection, DataTables.ITEM_STACK));
            assertEquals(owners, ownership(connection));
            // The caller must abort the outer transaction, not commit.
            connection.rollback();
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
        }
    }

    @Test
    void unsafeJournalModesAndNonFileDatabaseDeferEvenWithFullSynchronous() throws Exception {
        for (String mode : List.of("OFF", "MEMORY", "DELETE", "TRUNCATE", "PERSIST")) {
            try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
                sql.execute("PRAGMA journal_mode=" + mode);
                sql.execute("PRAGMA synchronous=FULL");
                try (var actual = sql.executeQuery("PRAGMA main.journal_mode")) {
                    assertTrue(actual.next());
                    assertEquals(mode.toLowerCase(java.util.Locale.ROOT), actual.getString(1));
                }
                rejectUnchanged(connection, List.of(change("10", "old-a", "new-a")));
            }
        }
        try (var connection = seed("jdbc:sqlite::memory:", false)) {
            rejectUnchanged(connection, List.of(change("10", "old-a", "new-a")));
        }
    }

    @Test
    void receiptInspectionClassifiesAllBeforeAndCommittedAfterWithoutWrites() throws Exception {
        String url = "jdbc:sqlite:" + directory.resolve("receipt.db");
        var changes = List.of(change("10", "old-a", "new-a"), change("11", "old-b", "new-b"));
        List<List<List<String>>> owners;
        try (var connection = seed(url, false)) {
            owners = ownership(connection);
            var before = rows(connection, DataTables.ITEM_STACK);
            assertThrows(SQLException.class, () -> DrawerTextureRowUpdate.inspectInTransaction(connection, changes));
            connection.setAutoCommit(false);
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE,
                DrawerTextureRowUpdate.inspectInTransaction(connection, changes));
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
            DrawerTextureRowUpdate.applyInTransaction(connection, changes);
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_AFTER,
                DrawerTextureRowUpdate.inspectInTransaction(connection, changes));
            connection.commit();
        }
        try (var connection = DriverManager.getConnection(url); var sql = connection.createStatement()) {
            sql.execute("PRAGMA synchronous=FULL");
            connection.setAutoCommit(false);
            var after = rows(connection, DataTables.ITEM_STACK);
            assertEquals(DrawerTextureRowUpdate.ReceiptState.ALL_AFTER,
                DrawerTextureRowUpdate.inspectInTransaction(connection, changes));
            assertEquals(after, rows(connection, DataTables.ITEM_STACK));
            assertEquals(owners, ownership(connection));
            connection.rollback();
        }
    }

    @Test
    void receiptInspectionDoesNotRepairMixedForeignMissingOrBinaryRows() throws Exception {
        var changes = List.of(change("10", "old-a", "new-a"), change("11", "old-b", "new-b"));
        for (String mutation : List.of(
            "UPDATE ItemStack SET Item='new-a' WHERE ItemID='10'",
            "UPDATE ItemStack SET Item='foreign-b' WHERE ItemID='11'",
            "DELETE FROM ItemStack WHERE ItemID='11'",
            "UPDATE ItemStack SET Item=CAST('old-b' AS BLOB) WHERE ItemID='11'")) {
            try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
                sql.execute(mutation);
                var before = rows(connection, DataTables.ITEM_STACK);
                var owners = ownership(connection);
                connection.setAutoCommit(false);
                assertEquals(DrawerTextureRowUpdate.ReceiptState.CONFLICT,
                    DrawerTextureRowUpdate.inspectInTransaction(connection, changes));
                assertEquals(before, rows(connection, DataTables.ITEM_STACK));
                assertEquals(owners, ownership(connection));
                connection.rollback();
            }
        }
    }

    @Test
    void preAdmissionPreservesSharedOfflineAndZeroStockAndDefersAmbiguousRuntimeKeys() throws Exception {
        Path amount = directory.resolve("CargoStorageUnits.recovery.tsv");
        Path template = directory.resolve("CargoStorageUnits.templates.tsv");
        try (var connection = seedTemporary(false)) {
            var before = rows(connection, DataTables.ITEM_STACK);
            var owners = ownership(connection);
            connection.setAutoCommit(false);
            DrawerTextureAdmission.requireSupported(connection, amount, template);
            assertEquals(before, rows(connection, DataTables.ITEM_STACK));
            assertEquals(owners, ownership(connection));
            connection.rollback();
        }
        for (String mutation : List.of(
            "INSERT INTO ItemStack VALUES ('010','other')",
            "INSERT INTO ItemStack VALUES ('+10','other')",
            "INSERT INTO ItemStack VALUES ('10x','other')",
            "INSERT INTO ItemStack VALUES ('2147483648','other')",
            "INSERT INTO ItemStack VALUES (CAST('10' AS BLOB),'other')",
            "INSERT INTO Container VALUES ('01','33333333-3333-3333-3333-333333333333',1,0,'offline')",
            "UPDATE ItemStored SET ItemID='010' WHERE ContainerID='1' AND ItemID='10'",
            "UPDATE ItemStored SET Amount='0001' WHERE ContainerID='1' AND ItemID='10'",
            "UPDATE ItemStored SET Amount='2147483648' WHERE ContainerID='1' AND ItemID='10'",
            "UPDATE ItemStored SET Amount='-1' WHERE ContainerID='1' AND ItemID='10'",
            "DELETE FROM ItemStack WHERE ItemID='10'",
            "DELETE FROM Container WHERE ContainerID='2'",
            "UPDATE ItemStack SET Item=CAST('old-a' AS BLOB) WHERE ItemID='10'",
            "UPDATE ItemStack SET Item='' WHERE ItemID='10'")) {
            try (var connection = seedTemporary(false); var sql = connection.createStatement()) {
                sql.execute(mutation);
                var before = rows(connection, DataTables.ITEM_STACK);
                var owners = ownership(connection);
                connection.setAutoCommit(false);
                assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amount, template));
                assertEquals(before, rows(connection, DataTables.ITEM_STACK));
                assertEquals(owners, ownership(connection));
                connection.rollback();
            }
        }
    }

    @Test
    void preAdmissionRefusesOriginalAndTemporaryRecoveryJournalsWithoutTouchingThem() throws Exception {
        Path amount = directory.resolve("CargoStorageUnits.recovery.tsv");
        Path template = directory.resolve("CargoStorageUnits.templates.tsv");
        for (Path pending : List.of(amount, template,
            amount.resolveSibling(amount.getFileName() + ".tmp"),
            template.resolveSibling(template.getFileName() + ".tmp"))) {
            Files.writeString(pending, "unresolved receipt");
            try (var connection = seedTemporary(false)) {
                var before = rows(connection, DataTables.ITEM_STACK);
                var owners = ownership(connection);
                connection.setAutoCommit(false);
                assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amount, template));
                assertEquals(before, rows(connection, DataTables.ITEM_STACK));
                assertEquals(owners, ownership(connection));
                assertEquals("unresolved receipt", Files.readString(pending));
                connection.rollback();
            } finally {
                Files.delete(pending);
            }
        }
    }
}

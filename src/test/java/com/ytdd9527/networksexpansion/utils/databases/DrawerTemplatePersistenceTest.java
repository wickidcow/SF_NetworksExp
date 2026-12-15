package com.ytdd9527.networksexpansion.utils.databases;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTemplatePersistenceTest {
    @TempDir
    Path directory;

    private Connection open() throws SQLException {
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("drawer.db"));
        try (var sql = connection.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("PRAGMA synchronous=NORMAL");
            sql.execute(DataTables.ITEM_STACK_CREATION);
            sql.execute(DataTables.ITEM_STORED_CREATION);
        }
        return connection;
    }

    private static String value(Connection connection, String query) throws SQLException {
        try (var sql = connection.createStatement(); var rows = sql.executeQuery(query)) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    @Test
    void laterInsertCannotChangeEarlierTemplateOrUnrelatedStock() throws Exception {
        try (Connection connection = open(); var sql = connection.createStatement()) {
            sql.execute("INSERT INTO ItemStack VALUES ('99','original')");
            sql.execute("INSERT INTO ItemStored VALUES ('3','99','700')");
            sql.execute("CREATE TRIGGER corrupt AFTER INSERT ON ItemStack WHEN NEW.ItemID='2' BEGIN "
                + "UPDATE ItemStack SET Item='wrong' WHERE ItemID='1'; UPDATE ItemStored SET Amount='0'; END");
            Map<Integer, String> receipts = new LinkedHashMap<>();
            receipts.put(1, "one");
            receipts.put(2, "two");
            assertThrows(SQLException.class, () -> DrawerTemplatePersistence.persist(connection, receipts, true));
            assertEquals("1", value(connection, "SELECT count(*) FROM ItemStack"));
            assertEquals("700", value(connection, "SELECT Amount FROM ItemStored"));
            assertTrue(connection.getAutoCommit());
            sql.execute("DROP TRIGGER corrupt");
            DrawerTemplatePersistence.persist(connection, receipts, true);
            DrawerTemplatePersistence.persist(connection, receipts, true);
        }
        try (Connection connection = open()) {
            assertEquals("one", value(connection, "SELECT Item FROM ItemStack WHERE ItemID='1'"));
            assertEquals("two", value(connection, "SELECT Item FROM ItemStack WHERE ItemID='2'"));
            assertEquals("original", value(connection, "SELECT Item FROM ItemStack WHERE ItemID='99'"));
            assertEquals("700", value(connection, "SELECT Amount FROM ItemStored"));
            assertEquals("3", value(connection, "SELECT count(*) FROM ItemStack"));
        }
    }

    @Test
    void existingConflictRollsBackEarlierInsertionAndRestoresDurabilityMode() throws Exception {
        try (Connection connection = open(); var sql = connection.createStatement()) {
            sql.execute("INSERT INTO ItemStack VALUES ('2','original')");
            Map<Integer, String> receipts = new LinkedHashMap<>();
            receipts.put(1, "one");
            receipts.put(2, "replacement");
            assertThrows(SQLException.class, () -> DrawerTemplatePersistence.persist(connection, receipts, false));
            assertTrue(connection.getAutoCommit());
            assertEquals("1", value(connection, "PRAGMA synchronous"));
            assertEquals("1", value(connection, "SELECT count(*) FROM ItemStack"));
            assertEquals("original", value(connection, "SELECT Item FROM ItemStack WHERE ItemID='2'"));
        }
    }

    @Test
    void uncertainTemplateRollbackAndFailedCloseCannotAuthorizeLaterSql() throws Exception {
        try (Connection real = open(); var sql = real.createStatement()) {
            sql.execute("INSERT INTO ItemStack VALUES ('2','original')");
            DrawerRuntimeTransaction gate = new DrawerRuntimeTransaction();
            List<String> calls = new ArrayList<>();
            Connection fault = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                    calls.add(method.getName());
                    if (method.getName().equals("rollback") || method.getName().equals("close")) {
                        throw new SQLException("Injected " + method.getName() + " failure");
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
            Map<Integer, String> receipts = new LinkedHashMap<>();
            receipts.put(1, "one");
            receipts.put(2, "conflict");
            assertThrows(SQLException.class, () -> DrawerTemplatePersistence.persist(
                gate.requireIdle(fault), receipts, false, gate::quarantine));
            assertTrue(gate.isQuarantined());
            assertFalse(real.getAutoCommit());
            assertEquals(1, calls.stream().filter("setAutoCommit"::equals).count());
            int count = calls.size();
            assertThrows(SQLException.class, () -> gate.requireIdle(fault));
            assertEquals(count, calls.size());
        }
        try (Connection reopened = open()) {
            assertEquals("1", value(reopened, "SELECT count(*) FROM ItemStack"));
            assertEquals("original", value(reopened, "SELECT Item FROM ItemStack WHERE ItemID='2'"));
        }
    }

    @Test
    void equalLookingBlobIsNotAcceptedAsHistoricalText() throws Exception {
        try (Connection connection = open(); var sql = connection.createStatement()) {
            sql.execute("INSERT INTO ItemStack VALUES ('1',x'6f6e65')");
            assertThrows(SQLException.class,
                () -> DrawerTemplatePersistence.persist(connection, Map.of(1, "one"), true));
            assertEquals("blob", value(connection, "SELECT typeof(Item) FROM ItemStack"));
        }
    }
}

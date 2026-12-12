package com.ytdd9527.networksexpansion.utils.databases;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DrawerStartupTransactionTest {
    @TempDir
    Path directory;

    private Connection open() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("drawer.db"));
    }

    private void seed() throws SQLException {
        try (var connection = open(); var sql = connection.createStatement()) {
            sql.execute(DataTables.ITEM_STORED_CREATION);
            sql.execute("INSERT INTO ItemStored VALUES ('3','8','12'),('3','8','17'),('4','8','700')");
        }
    }

    private List<String> stock() throws SQLException {
        try (var connection = open(); var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT ContainerID,ItemID,Amount FROM ItemStored ORDER BY ContainerID,ItemID,Amount")) {
            var result = new ArrayList<String>();
            while (rows.next()) result.add(rows.getString(1) + ":" + rows.getString(2) + ":" + rows.getString(3));
            return result;
        }
    }

    @Test
    void failedRollbackDoesNotImplicitlyCommitPartialHistoricalFold() throws Exception {
        seed();
        List<String> original = stock();
        List<String> calls = new ArrayList<>();
        try (Connection real = open()) {
            Connection fault = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                    calls.add(method.getName());
                    if (method.getName().equals("rollback")) throw new SQLException("Injected rollback failure");
                    try {
                        return method.invoke(real, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
            SQLException failure = assertThrows(SQLException.class, () -> DrawerStartupTransaction.execute(fault, () -> {
                try (var sql = real.createStatement()) {
                    sql.execute("DELETE FROM ItemStored WHERE ContainerID='3'");
                }
                throw new SQLException("Injected partial fold failure");
            }));
            assertEquals("Injected partial fold failure", failure.getMessage());
            assertEquals(1, failure.getSuppressed().length);
            assertEquals(List.of("getAutoCommit", "setAutoCommit", "rollback"), calls);
            assertFalse(real.getAutoCommit());
        }
        assertEquals(original, stock());
    }

    @Test
    void validFoldCommitsOnceAndReturnsIdleConnection() throws Exception {
        seed();
        try (var connection = open()) {
            DrawerStartupTransaction.execute(connection, () -> DrawerLegacyStockFold.fold(connection));
            assertTrue(connection.getAutoCommit());
        }
        assertEquals(List.of("3:8:29", "4:8:700"), stock());
    }

    @Test
    void activeCallerTransactionIsNeverCommittedOrRolledBack() throws Exception {
        seed();
        List<String> original = stock();
        try (var connection = open(); var sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            sql.execute("DELETE FROM ItemStored");
            assertThrows(SQLException.class, () -> DrawerStartupTransaction.execute(connection, () -> fail("work ran")));
            assertFalse(connection.getAutoCommit());
            try (var rows = sql.executeQuery("SELECT count(*) FROM ItemStored")) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
            connection.rollback();
        }
        assertEquals(original, stock());
    }
}

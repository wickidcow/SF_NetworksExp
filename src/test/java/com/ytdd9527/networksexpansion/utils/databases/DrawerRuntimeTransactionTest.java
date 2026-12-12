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

class DrawerRuntimeTransactionTest {
    @TempDir
    Path directory;

    private Connection open() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("drawer.db"));
    }

    private void seed() throws SQLException {
        try (var connection = open(); var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE stock (id INTEGER PRIMARY KEY, amount INTEGER NOT NULL)");
            sql.execute("INSERT INTO stock VALUES (1,17),(2,700)");
        }
    }

    private List<Integer> stock() throws SQLException {
        try (var connection = open(); var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT amount FROM stock ORDER BY id")) {
            var result = new ArrayList<Integer>();
            while (rows.next()) result.add(rows.getInt(1));
            return result;
        }
    }

    private static Connection fault(Connection real, String methodName, List<String> calls) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
            new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                calls.add(method.getName());
                if (method.getName().equals(methodName)
                    && (!methodName.equals("setAutoCommit") || Boolean.TRUE.equals(args[0]))) {
                    throw new SQLException("Injected " + methodName + " failure");
                }
                try {
                    return method.invoke(real, args);
                } catch (InvocationTargetException exception) {
                    throw exception.getCause();
                }
            });
    }

    @Test
    void failedRollbackQuarantinesAllLaterSqlWithoutImplicitCommit() throws Exception {
        seed();
        DrawerRuntimeTransaction gate = new DrawerRuntimeTransaction();
        List<String> calls = new ArrayList<>();
        try (Connection real = open()) {
            Connection fault = fault(real, "rollback", calls);
            SQLException failure = assertThrows(SQLException.class, () -> gate.execute(fault, () -> {
                try (var sql = real.createStatement()) {
                    sql.execute("UPDATE stock SET amount=0 WHERE id=1");
                }
                throw new SQLException("Partial write");
            }));
            assertEquals("Partial write", failure.getMessage());
            assertEquals(1, failure.getSuppressed().length);
            assertTrue(gate.isQuarantined());
            assertFalse(real.getAutoCommit());
            assertEquals(1, calls.stream().filter("setAutoCommit"::equals).count());
            int count = calls.size();
            assertThrows(SQLException.class, () -> gate.requireIdle(fault));
            assertThrows(SQLException.class, () -> gate.execute(fault, () -> fail("Later SQL ran")));
            assertEquals(count, calls.size());
        }
        assertEquals(List.of(17,700), stock());
    }

    @Test
    void successfulAmountTransactionsReturnIdleAndRemainReusable() throws Exception {
        seed();
        DrawerRuntimeTransaction gate = new DrawerRuntimeTransaction();
        try (Connection connection = open()) {
            for (int amount : List.of(20, 23)) {
                gate.execute(connection, () -> {
                    try (var sql = connection.prepareStatement("UPDATE stock SET amount=? WHERE id=1")) {
                        sql.setInt(1, amount);
                        assertEquals(1, sql.executeUpdate());
                    }
                });
                assertFalse(gate.isQuarantined());
                assertSame(connection, gate.requireIdle(connection));
            }
        }
        assertEquals(List.of(23,700), stock());
    }

    @Test
    void commitFollowedByRestoreFailureRetainsQuarantineEvenWhenStockWasCommitted() throws Exception {
        seed();
        DrawerRuntimeTransaction gate = new DrawerRuntimeTransaction();
        List<String> calls = new ArrayList<>();
        try (Connection real = open()) {
            Connection fault = fault(real, "setAutoCommit", calls);
            assertThrows(SQLException.class, () -> gate.execute(fault, () -> {
                try (var sql = real.createStatement()) {
                    sql.execute("UPDATE stock SET amount=23 WHERE id=1");
                }
            }));
            assertTrue(gate.isQuarantined());
            assertEquals(1, calls.stream().filter("commit"::equals).count());
            assertThrows(SQLException.class, () -> gate.requireIdle(fault));
        }
        assertEquals(List.of(23,700), stock());
    }

    @Test
    void verifiedWorkRollbackKeepsExistingRetryPolicy() throws Exception {
        seed();
        DrawerRuntimeTransaction gate = new DrawerRuntimeTransaction();
        try (Connection connection = open()) {
            assertThrows(SQLException.class, () -> gate.execute(connection, () -> {
                try (var sql = connection.createStatement()) {
                    sql.execute("UPDATE stock SET amount=0 WHERE id=1");
                }
                throw new SQLException("Partial write");
            }));
            assertFalse(gate.isQuarantined());
            assertSame(connection, gate.requireIdle(connection));
            gate.execute(connection, () -> {
                try (var sql = connection.createStatement()) {
                    sql.execute("UPDATE stock SET amount=23 WHERE id=1");
                }
            });
        }
        assertEquals(List.of(23,700), stock());
    }

    @Test
    void failedCommitCannotAuthorizeLaterSqlEvenIfRollbackSucceeds() throws Exception {
        seed();
        DrawerRuntimeTransaction gate = new DrawerRuntimeTransaction();
        List<String> calls = new ArrayList<>();
        try (Connection real = open()) {
            Connection fault = fault(real, "commit", calls);
            assertThrows(SQLException.class, () -> gate.execute(fault, () -> {
                try (var sql = real.createStatement()) {
                    sql.execute("UPDATE stock SET amount=99 WHERE id=1");
                }
            }));
            assertTrue(gate.isQuarantined());
            assertEquals(1, calls.stream().filter("rollback"::equals).count());
            assertEquals(1, calls.stream().filter("setAutoCommit"::equals).count());
            assertThrows(SQLException.class, () -> gate.requireIdle(fault));
        }
        assertEquals(List.of(17,700), stock());
    }

    @Test
    void preexistingTransactionIsNotOwnedAndIsNeverCommittedOrRolledBack() throws Exception {
        seed();
        DrawerRuntimeTransaction gate = new DrawerRuntimeTransaction();
        try (Connection real = open(); var sql = real.createStatement()) {
            real.setAutoCommit(false);
            sql.execute("UPDATE stock SET amount=99 WHERE id=1");
            List<String> calls = new ArrayList<>();
            Connection fault = fault(real, "unused", calls);
            assertThrows(SQLException.class, () -> gate.execute(fault, () -> fail("Work ran")));
            assertTrue(gate.isQuarantined());
            assertEquals(List.of("isClosed", "getAutoCommit"), calls);
            real.rollback();
        }
        assertEquals(List.of(17,700), stock());
    }
}

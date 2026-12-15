package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureTransactionTest {
    private static final class Fixture implements DrawerTextureTransaction.Work {
        final List<String> events = new ArrayList<>();
        final AtomicBoolean authorized = new AtomicBoolean(true);
        final AtomicInteger opens = new AtomicInteger();
        String failure = "";
        boolean rollbackFails;
        boolean withdrawBeforeCommit;
        boolean withdrawAfterCommit;
        boolean firstConnectionAlreadyActive;

        Connection open() {
            int id = opens.incrementAndGet();
            events.add("open" + id);
            AtomicBoolean autoCommit = new AtomicBoolean(!(id == 1 && firstConnectionAlreadyActive));
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> autoCommit.get();
                    case "createStatement" -> statement(id);
                    case "setAutoCommit" -> {
                        boolean enabled = (boolean) args[0];
                        events.add("autoCommit" + id + ":" + enabled);
                        if (enabled) throw new AssertionError("Implicit commit is forbidden");
                        autoCommit.set(enabled);
                        yield null;
                    }
                    case "commit" -> {
                        events.add("commit" + id);
                        if (id != 1) throw new AssertionError("Readback transaction must not commit");
                        if (withdrawAfterCommit) authorized.set(false);
                        if (failure.equals("commit")) throw new SQLException("Commit outcome unknown");
                        yield null;
                    }
                    case "rollback" -> {
                        events.add("rollback" + id);
                        if (rollbackFails) throw new SQLException("Rollback failed");
                        yield null;
                    }
                    case "close" -> {
                        events.add("close" + id);
                        if (failure.equals("close" + id)) throw new SQLException("Close failed");
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        }

        Statement statement(int id) {
            return (Statement) Proxy.newProxyInstance(Statement.class.getClassLoader(),
                new Class<?>[] {Statement.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "execute" -> {
                        assertEquals("PRAGMA main.synchronous = FULL", args[0]);
                        events.add("full" + id);
                        yield false;
                    }
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        }

        @Override public void prepare(Connection connection) throws SQLException {
            events.add("prepare");
            if (failure.equals("prepare")) throw new SQLException("Prepare failed");
        }
        @Override public void apply(Connection connection) throws IOException {
            events.add("apply");
            if (withdrawBeforeCommit) authorized.set(false);
            if (failure.equals("apply")) throw new IOException("Apply failed");
        }
        @Override public void verifyCommitted(Connection connection) throws SQLException {
            events.add("verify");
            if (failure.equals("verify")) throw new SQLException("Committed readback differed");
        }

        void run() throws SQLException, IOException {
            DrawerTextureTransaction.execute(this::open, authorized::get, this);
        }
    }

    @Test void successfulCommitRequiresASeparateReadbackConnection() throws Exception {
        Fixture fixture = new Fixture();
        fixture.run();
        assertEquals(List.of("open1", "full1", "autoCommit1:false", "prepare", "apply", "commit1", "close1",
            "open2", "full2", "autoCommit2:false", "verify", "rollback2", "close2"), fixture.events);
    }

    @Test void prepareAndApplyFailureRollbackWithoutCommit() {
        for (String stage : List.of("prepare", "apply")) {
            Fixture fixture = new Fixture();
            fixture.failure = stage;
            assertThrows(Exception.class, fixture::run);
            assertTrue(fixture.events.contains("rollback1"));
            assertTrue(fixture.events.contains("close1"));
            assertFalse(fixture.events.contains("commit1"));
            assertEquals(1, fixture.opens.get());
        }
    }

    @Test void failedRollbackCannotBecomeAnImplicitCommit() {
        Fixture fixture = new Fixture();
        fixture.failure = "apply";
        fixture.rollbackFails = true;
        IOException error = assertThrows(IOException.class, fixture::run);
        assertEquals(1, error.getSuppressed().length);
        assertTrue(fixture.events.contains("rollback1"));
        assertTrue(fixture.events.contains("close1"));
        assertFalse(fixture.events.contains("commit1"));
        assertEquals(1, fixture.opens.get());
    }

    @Test void ambiguousCommitIsNotRetriedOrAccepted() {
        Fixture fixture = new Fixture();
        fixture.failure = "commit";
        fixture.rollbackFails = true;
        SQLException error = assertThrows(SQLException.class, fixture::run);
        assertEquals(1, error.getSuppressed().length);
        assertEquals(1, fixture.events.stream().filter("commit1"::equals).count());
        assertFalse(fixture.events.contains("verify"));
        assertEquals(1, fixture.opens.get());
    }

    @Test void withdrawalBeforeCommitRollsBackButWithdrawalAfterCommitNeverReplays() {
        Fixture before = new Fixture();
        before.withdrawBeforeCommit = true;
        assertThrows(SQLException.class, before::run);
        assertTrue(before.events.contains("rollback1"));
        assertFalse(before.events.contains("commit1"));
        Fixture after = new Fixture();
        after.withdrawAfterCommit = true;
        assertThrows(SQLException.class, after::run);
        assertTrue(after.events.contains("commit1"));
        assertFalse(after.events.contains("rollback1"));
        assertFalse(after.events.contains("verify"));
        assertEquals(1, after.opens.get());
    }

    @Test void postCommitReadbackAndCloseFailuresNeverSignalSuccess() {
        for (String stage : List.of("verify", "close1", "close2")) {
            Fixture fixture = new Fixture();
            fixture.failure = stage;
            assertThrows(SQLException.class, fixture::run);
            assertEquals(1, fixture.events.stream().filter("commit1"::equals).count());
            assertFalse(fixture.events.contains("commit2"));
            assertFalse(fixture.events.contains("rollback1"));
            assertTrue(fixture.events.contains("close1"));
            assertEquals(stage.equals("close1") ? 1 : 2, fixture.opens.get());
        }
    }

    @Test void absentOwnershipOrActiveConnectionDefersBeforeWork() {
        Fixture denied = new Fixture();
        denied.authorized.set(false);
        assertThrows(SQLException.class, denied::run);
        assertTrue(denied.events.isEmpty());
        Fixture active = new Fixture();
        active.firstConnectionAlreadyActive = true;
        assertThrows(SQLException.class, active::run);
        assertEquals(List.of("open1", "close1"), active.events);
    }
}

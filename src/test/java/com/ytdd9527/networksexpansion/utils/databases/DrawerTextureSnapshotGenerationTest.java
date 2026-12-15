package com.ytdd9527.networksexpansion.utils.databases;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Real SQLite ownership controls for the maintenance-only startup generation.
 * The raw core grant is deliberately not wrapped: its object identity is part
 * of the detached review and callback contract.
 */
class DrawerTextureSnapshotGenerationTest {
    @TempDir Path directory;
    private static final String AUTHORIZATION = "b".repeat(64);

    private Path seed() throws SQLException {
        Path database = directory.resolve("CargoStorageUnits.db");
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             var statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=FULL");
            statement.execute(DataTables.CONTAINER_CREATION);
            statement.execute(DataTables.ITEM_STACK_CREATION);
            statement.execute(DataTables.ITEM_STORED_CREATION);
            statement.execute(DataTables.ENVIRONMENT_CREATION);
            statement.execute("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID, ItemID)");
            statement.execute("CREATE INDEX idx_networks_container_location ON Container(IsPlaced, LastLocation)");
            statement.execute("INSERT INTO Container VALUES (1,'11111111-1111-1111-1111-111111111111',1,1,'abcdef01-2345-6789-abcd-ef0123456789;1;2;3')");
            statement.execute("INSERT INTO ItemStored VALUES (1,10,19)");
            statement.execute("INSERT INTO Environment VALUES ('NEXT_ITEM_ID',11)");
            statement.execute("INSERT INTO ItemStack VALUES (10,'b2xkLXRlbXBsYXRl')");
        }
        return database;
    }

    private static DrawerTextureTransaction.ConnectionFactory factory(Path db) {
        return () -> DriverManager.getConnection("jdbc:sqlite:" + db);
    }

    private static String template(Path db) throws SQLException {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db);
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT Item FROM ItemStack WHERE ItemID=10")) {
            assertTrue(result.next());
            return result.getString(1);
        }
    }

    @Test
    void retiredGenerationRefusesCaptureBeforeOpeningAnySqlConnection() throws Exception {
        Path db = seed();
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            var lifecycle = new AtomicBoolean(false);
            var opened = new AtomicInteger();
            DrawerTextureTransaction.ConnectionFactory connectionFactory = () -> {
                opened.incrementAndGet();
                return DriverManager.getConnection("jdbc:sqlite:" + db);
            };
            assertThrows(SQLException.class, () -> DrawerTextureReviewSnapshot.capturePass(
                connectionFactory, lease, () -> true, lifecycle::get,
                db, AUTHORIZATION, null, List.of()));
            assertEquals(0, opened.get());
            assertTrue(lease.owns(directory));
        }
        assertEquals("b2xkLXRlbXBsYXRl", template(db));
        assertFalse(Files.exists(directory.resolve(DrawerTextureReceipt.FILE_NAME)));
    }

    @Test
    void generationLossWhileOpeningJdbcRefusesSnapshotBeforeReadingRows() throws Exception {
        Path db = seed();
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            var lifecycle = new AtomicBoolean(true);
            var opened = new AtomicInteger();
            DrawerTextureTransaction.ConnectionFactory connectionFactory = () -> {
                opened.incrementAndGet();
                lifecycle.set(false);
                return DriverManager.getConnection("jdbc:sqlite:" + db);
            };
            assertThrows(SQLException.class, () -> DrawerTextureReviewSnapshot.capturePass(
                connectionFactory, lease, () -> true, lifecycle::get,
                db, AUTHORIZATION, null, List.of()));
            assertEquals(1, opened.get());
            assertTrue(lease.owns(directory));
        }
        assertEquals("b2xkLXRlbXBsYXRl", template(db));
    }

    @Test
    void snapshotRetainsRawGrantIdentityButRevocationInvalidatesCallbacksAndSql() throws Exception {
        Path db = seed();
        var generation = new AtomicBoolean(true);
        var grant = new AtomicBoolean(true);
        BooleanSupplier rawGrant = grant::get;
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            var snapshot = DrawerTextureReviewSnapshot.capturePass(
                factory(db), lease, rawGrant, generation::get, db, AUTHORIZATION, null, List.of());
            var matching = mock(DrawerTextureCoreBridge.Grant.class);
            when(matching.supplier()).thenReturn(rawGrant);
            when(matching.authorization()).thenReturn(AUTHORIZATION);
            assertTrue(snapshot.matchesGrant(matching));
            assertTrue(snapshot.authorized());
            assertTrue(snapshot.owned());
            try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db)) {
                connection.setAutoCommit(false);
                snapshot.requireCurrent(connection);
                connection.rollback();
            }
            generation.set(false);
            assertTrue(grant.get(), "Core grant must remain true in this failure case");
            assertTrue(lease.owns(directory), "Lease must remain owned in this failure case");
            assertTrue(snapshot.matchesGrant(matching), "Exact raw grant identity must not be rewritten");
            assertFalse(snapshot.authorized());
            assertFalse(snapshot.owned());
            try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db)) {
                connection.setAutoCommit(false);
                assertThrows(SQLException.class, () -> snapshot.requireCurrent(connection));
                connection.rollback();
            }
        }
        assertEquals("b2xkLXRlbXBsYXRl", template(db));
    }

    @Test
    void retirementInsideSqlPreparationPreventsAnyApplyOrCommit() throws Exception {
        Path db = seed();
        var generation = new AtomicBoolean(true);
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            var snapshot = DrawerTextureReviewSnapshot.capturePass(
                factory(db), lease, () -> true, generation::get, db, AUTHORIZATION, null, List.of());
            var applied = new AtomicBoolean();
            assertThrows(SQLException.class, () -> DrawerTextureTransaction.execute(
                factory(db), snapshot::owned, new DrawerTextureTransaction.Work() {
                    @Override public void prepare(Connection connection) {
                        generation.set(false);
                    }
                    @Override public void apply(Connection connection) {
                        applied.set(true);
                    }
                    @Override public void verifyCommitted(Connection connection) {
                        fail("Readback must not occur after revoked precommit authorization");
                    }
                }));
            assertFalse(applied.get());
            assertFalse(snapshot.owned());
        }
        assertEquals("b2xkLXRlbXBsYXRl", template(db));
        assertFalse(Files.exists(directory.resolve(DrawerTextureReceipt.FILE_NAME)));
    }

    @Test
    void retirementDuringPostcommitReadbackStillRefusesAuthorization() throws Exception {
        Path db = seed();
        var generation = new AtomicBoolean(true);
        var opens = new AtomicInteger();
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            var snapshot = DrawerTextureReviewSnapshot.capturePass(
                factory(db), lease, () -> true, generation::get, db, AUTHORIZATION, null, List.of());
            DrawerTextureTransaction.ConnectionFactory readback = () -> {
                opens.incrementAndGet();
                return DriverManager.getConnection("jdbc:sqlite:" + db);
            };
            assertThrows(SQLException.class, () -> DrawerTextureTransaction.execute(
                readback, snapshot::owned, new DrawerTextureTransaction.Work() {
                    @Override public void prepare(Connection connection) {}
                    @Override public void apply(Connection connection) {}
                    @Override public void verifyCommitted(Connection connection) {
                        generation.set(false);
                    }
                }));
            assertEquals(2, opens.get(), "The second fresh connection must not bypass generation ownership");
            assertFalse(snapshot.owned());
        }
        assertEquals("b2xkLXRlbXBsYXRl", template(db));
    }
}

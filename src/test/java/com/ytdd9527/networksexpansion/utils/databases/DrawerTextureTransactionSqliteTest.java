package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Actual SQLite receipt/transaction proof, without claiming Bukkit serialization or a live owner. */
class DrawerTextureTransactionSqliteTest {
    @TempDir Path directory;
    private static final String AUTHORIZATION = "a".repeat(64);
    private static final List<DrawerTextureRowUpdate.Change> CHANGES = List.of(
        new DrawerTextureRowUpdate.Change("10", "b2xk\r\nLWE=", "bmV3LWE="));

    private Path seed() throws SQLException {
        Path database = directory.resolve("CargoStorageUnits.db");
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             var sql = connection.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("PRAGMA synchronous=FULL");
            sql.execute(DataTables.CONTAINER_CREATION);
            sql.execute(DataTables.ITEM_STACK_CREATION);
            sql.execute(DataTables.ITEM_STORED_CREATION);
            sql.execute(DataTables.ENVIRONMENT_CREATION);
            sql.execute("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID, ItemID)");
            sql.execute("CREATE INDEX idx_networks_container_location ON Container(IsPlaced, LastLocation)");
            sql.execute("INSERT INTO Container VALUES (1,'11111111-1111-1111-1111-111111111111',1,1,'abcdef01-2345-6789-abcd-ef0123456789;1;2;3'), (2,'22222222-2222-2222-2222-222222222222',1,0,'offline')");
            sql.execute("INSERT INTO ItemStored VALUES (1,10,2147483647), (2,10,19), (2,11,7)");
            sql.execute("INSERT INTO Environment VALUES ('NEXT_ITEM_ID',12)");
            try (var insert = connection.prepareStatement("INSERT INTO ItemStack VALUES (?,?)")) {
                insert.setString(1, "10"); insert.setString(2, CHANGES.getFirst().before()); insert.executeUpdate();
                insert.setString(1, "11"); insert.setString(2, "Zm9yZWlnbg=="); insert.executeUpdate();
            }
        }
        return database;
    }

    private DrawerTextureTransaction.Work work(Path db) {
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path amount = DrawerRecoveryJournal.pathFor(directory);
        Path templates = DrawerTemplateJournal.pathFor(directory);
        return new DrawerTextureTransaction.Work() {
            @Override public void prepare(Connection c) throws SQLException, IOException {
                DrawerTextureReceipt.prepare(c, db, receipt, amount, templates, AUTHORIZATION, CHANGES);
            }
            @Override public void apply(Connection c) throws SQLException, IOException {
                DrawerTextureReceipt.applyPreparedInTransaction(c, db, receipt, amount, templates, AUTHORIZATION, CHANGES);
            }
            @Override public void verifyCommitted(Connection c) throws SQLException, IOException {
                if (DrawerTextureReceipt.inspect(c, db, receipt, amount, templates, AUTHORIZATION)
                    != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) throw new SQLException("Persisted receipt conflict");
            }
        };
    }

    private String query(Path db, String sql) throws SQLException {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db);
             var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getString(1);
        }
    }

    @Test void commitsOnceAndChecksActualDatabaseOnFreshConnection() throws Exception {
        Path db = seed();
        AtomicInteger opens = new AtomicInteger();
        String balance = query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored");
        DrawerTextureTransaction.execute(() -> {
            opens.incrementAndGet();
            return DriverManager.getConnection("jdbc:sqlite:" + db);
        }, () -> true, work(db));
        assertEquals(2, opens.get());
        assertEquals(CHANGES.getFirst().after(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("Zm9yZWlnbg==", query(db, "SELECT Item FROM ItemStack WHERE ItemID='11'"));
        assertEquals(balance, query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored"));
        assertTrue(Files.isRegularFile(directory.resolve(DrawerTextureReceipt.FILE_NAME)));
    }

    private byte[] verifiedPayload(Path db, String grant, List<DrawerTextureRowUpdate.Change> expected)
        throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db)) {
            try (var sql = connection.createStatement()) {
                sql.execute("PRAGMA synchronous=FULL");
            }
            connection.setAutoCommit(false);
            try {
                return DrawerTextureReceipt.verifiedCommittedPayload(connection, db,
                    directory.resolve(DrawerTextureReceipt.FILE_NAME), DrawerRecoveryJournal.pathFor(directory),
                    DrawerTemplateJournal.pathFor(directory), grant, expected);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test void committedArchiveProofRejectsWrongGrantBatchOrLedger() throws Exception {
        Path db = seed();
        DrawerTextureTransaction.execute(() -> DriverManager.getConnection("jdbc:sqlite:" + db), () -> true, work(db));
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        byte[] original = Files.readAllBytes(receipt);
        assertArrayEquals(original, verifiedPayload(db, AUTHORIZATION, CHANGES));
        assertThrows(IOException.class, () -> verifiedPayload(db, "b".repeat(64), CHANGES));
        var other = List.of(new DrawerTextureRowUpdate.Change("10", CHANGES.getFirst().before(), "b3RoZXI="));
        assertThrows(SQLException.class, () -> verifiedPayload(db, AUTHORIZATION, other));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db);
             var sql = connection.createStatement()) {
            sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
        }
        assertThrows(SQLException.class, () -> verifiedPayload(db, AUTHORIZATION, CHANGES));
        assertArrayEquals(original, Files.readAllBytes(receipt));
        assertEquals("18", query(db, "SELECT Amount FROM ItemStored WHERE ContainerID='2' AND ItemID='10'"));
    }

    @Test void allBeforeReceiptCannotBeRetiredAsCommitted() throws Exception {
        Path db = seed();
        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db)) {
            try (var sql = connection.createStatement()) {
                sql.execute("PRAGMA synchronous=FULL");
            }
            connection.setAutoCommit(false);
            DrawerTextureReceipt.prepare(connection, db, receipt, DrawerRecoveryJournal.pathFor(directory),
                DrawerTemplateJournal.pathFor(directory), AUTHORIZATION, CHANGES);
            connection.rollback();
        }
        byte[] original = Files.readAllBytes(receipt);
        assertThrows(SQLException.class, () -> verifiedPayload(db, AUTHORIZATION, CHANGES));
        assertArrayEquals(original, Files.readAllBytes(receipt));
        assertEquals(CHANGES.getFirst().before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
    }

    @Test void migrationRejectsForeignFactoryConnectionBeforeAnySemanticWork() throws Exception {
        Path db = seed();
        Path foreign = Files.createDirectory(directory.resolve("foreign")).resolve("CargoStorageUnits.db");
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + foreign); var sql = c.createStatement()) {
            sql.execute("CREATE TABLE Sentinel (Value INTEGER)");
            sql.execute("INSERT INTO Sentinel VALUES (731)");
        }
        String before = query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'");
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            Connection misrouted = DriverManager.getConnection("jdbc:sqlite:" + foreign);
            try {
                assertThrows(SQLException.class, () -> DrawerTextureTransaction.migrate(
                    () -> misrouted, lease, () -> true, db, AUTHORIZATION, CHANGES));
                assertTrue(misrouted.isClosed());
            } finally {
                if (!misrouted.isClosed()) misrouted.close();
            }
            assertTrue(lease.owns(db.getParent()));
        }
        assertEquals(before, query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("731", query(foreign, "SELECT Value FROM Sentinel"));
        assertFalse(Files.exists(directory.resolve(DrawerTextureReceipt.FILE_NAME)));
    }

    @Test void detachedSnapshotRejectsUnrelatedOwnerStockOrTemplateChangesBeforeReceipt() throws Exception {
        Path db = seed();
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            var grant = new java.util.concurrent.atomic.AtomicBoolean(true);
            DrawerTextureTransaction.ConnectionFactory factory = () -> DriverManager.getConnection("jdbc:sqlite:" + db);
            var snapshot = DrawerTextureReviewSnapshot.capture(factory, lease, grant::get, db, AUTHORIZATION);
            assertEquals(CHANGES.getFirst().before(), snapshot.templates().get(10));
            assertThrows(UnsupportedOperationException.class, () -> snapshot.templates().put(12, "foreign"));
            try (var c = factory.open()) {
                c.setAutoCommit(false);
                snapshot.requireCurrent(c);
                c.rollback();
            }
            for (String mutation : List.of(
                "UPDATE Container SET PlayerUUID='33333333-3333-3333-3333-333333333333' WHERE ContainerID='2'",
                "UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'",
                "UPDATE ItemStack SET Item='Y2hhbmdlZA==' WHERE ItemID='11'",
                "UPDATE Environment SET VarValue='13' WHERE VarName='NEXT_ITEM_ID'")) {
                var prior = DrawerTextureReviewSnapshot.capture(factory, lease, grant::get, db, AUTHORIZATION);
                try (var c = factory.open(); var sql = c.createStatement()) {
                    sql.executeUpdate(mutation);
                }
                try (var c = factory.open()) {
                    c.setAutoCommit(false);
                    assertThrows(SQLException.class, () -> prior.requireCurrent(c));
                    c.rollback();
                }
            }
            grant.set(false);
            try (var c = factory.open()) {
                c.setAutoCommit(false);
                assertThrows(SQLException.class, () -> snapshot.requireCurrent(c));
                c.rollback();
            }
            assertFalse(Files.exists(directory.resolve(DrawerTextureReceipt.FILE_NAME)));
        }
        assertEquals(CHANGES.getFirst().before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("18", query(db, "SELECT Amount FROM ItemStored WHERE ContainerID='2' AND ItemID='10'"));
    }

    @Test void foreignLedgerChangeAfterCommitIsDetectedWithoutRewritingOrDiscardingReceipt() throws Exception {
        Path db = seed();
        AtomicInteger opens = new AtomicInteger();
        assertThrows(SQLException.class, () -> DrawerTextureTransaction.execute(() -> {
            var c = DriverManager.getConnection("jdbc:sqlite:" + db);
            if (opens.incrementAndGet() == 2) {
                try (var sql = c.createStatement()) {
                    sql.execute("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
                } catch (SQLException failure) {
                    c.close();
                    throw failure;
                }
            }
            return c;
        }, () -> true, work(db)));
        assertEquals(2, opens.get());
        assertEquals(CHANGES.getFirst().after(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("18", query(db, "SELECT Amount FROM ItemStored WHERE ContainerID='2' AND ItemID='10'"));
        assertTrue(Files.isRegularFile(directory.resolve(DrawerTextureReceipt.FILE_NAME)));
    }

    @Test void passSnapshotRequiresPriorExactAfterAndOriginalLedgerAcrossBatches() throws Exception {
        Path db = seed();
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            DrawerTextureTransaction.ConnectionFactory factory = () -> DriverManager.getConnection("jdbc:sqlite:" + db);
            var first = DrawerTextureReviewSnapshot.capturePass(factory, lease, () -> true, () -> true, db,
                AUTHORIZATION, null, List.of());
            DrawerTextureTransaction.execute(factory, () -> true, work(db));
            // An active receipt must not be overlooked, even though the SQL commit was verified.
            assertThrows(SQLException.class, () -> DrawerTextureReviewSnapshot.capturePass(factory, lease,
                () -> true, () -> true, db, AUTHORIZATION, first.fingerprint(), CHANGES));
            DrawerTextureReceiptRecovery.resolve(factory, lease, () -> true, db, AUTHORIZATION,
                DrawerTextureRowUpdate.ReceiptState.ALL_AFTER);
            var next = DrawerTextureReviewSnapshot.capturePass(factory, lease, () -> true, () -> true, db,
                AUTHORIZATION, first.fingerprint(), CHANGES);
            assertEquals(CHANGES.getFirst().after(), next.templates().get(10));
            assertNotEquals(first.fingerprint(), next.fingerprint());
            assertThrows(IOException.class, () -> DrawerTextureReviewSnapshot.capturePass(factory, lease,
                () -> true, () -> true, db, AUTHORIZATION, null, CHANGES));
            try (var connection = factory.open(); var sql = connection.createStatement()) {
                sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
            }
            assertThrows(SQLException.class, () -> DrawerTextureReviewSnapshot.capturePass(factory, lease,
                () -> true, () -> true, db, AUTHORIZATION, first.fingerprint(), CHANGES));
            assertEquals("18", query(db, "SELECT Amount FROM ItemStored WHERE ContainerID='2' AND ItemID='10'"));
        }
    }

    @Test void passSnapshotRejectsPriorTemplateRevertedToBeforeEvenWithNormalizedLedgerMatch() throws Exception {
        Path db = seed();
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            DrawerTextureTransaction.ConnectionFactory factory = () -> DriverManager.getConnection("jdbc:sqlite:" + db);
            var first = DrawerTextureReviewSnapshot.capturePass(factory, lease, () -> true, () -> true, db,
                AUTHORIZATION, null, List.of());
            DrawerTextureTransaction.execute(factory, () -> true, work(db));
            DrawerTextureReceiptRecovery.resolve(factory, lease, () -> true, db, AUTHORIZATION,
                DrawerTextureRowUpdate.ReceiptState.ALL_AFTER);
            try (var connection = factory.open();
                 var sql = connection.prepareStatement("UPDATE ItemStack SET Item=? WHERE ItemID='10'")) {
                sql.setString(1, CHANGES.getFirst().before());
                sql.executeUpdate();
            }
            assertThrows(SQLException.class, () -> DrawerTextureReviewSnapshot.capturePass(factory, lease,
                () -> true, () -> true, db, AUTHORIZATION, first.fingerprint(), CHANGES));
            assertEquals(CHANGES.getFirst().before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        }
    }

    private void prepareActiveBeforeReceipt(Path db) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db)) {
            try (var sql = connection.createStatement()) {
                sql.execute("PRAGMA synchronous=FULL");
            }
            connection.setAutoCommit(false);
            DrawerTextureReceipt.prepare(connection, db, directory.resolve(DrawerTextureReceipt.FILE_NAME),
                DrawerRecoveryJournal.pathFor(directory), DrawerTemplateJournal.pathFor(directory),
                AUTHORIZATION, CHANGES);
            connection.rollback();
        }
    }

    private boolean hasArchivedReceipt() throws IOException {
        try (var listing = Files.list(directory)) {
            return listing.anyMatch(file -> file.getFileName().toString()
                .startsWith(DrawerTextureReceipt.FILE_NAME + ".resolved-"));
        }
    }

    @Test void maintenanceWithNoReceiptStartsWithoutOpeningARecoveryConnection() throws Exception {
        Path db = seed();
        var opens = new AtomicInteger();
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertFalse(DrawerMaintenanceRecovery.reconcileActive(() -> {
                    opens.incrementAndGet();
                    return DriverManager.getConnection("jdbc:sqlite:" + db);
                }, lease, () -> true, db, AUTHORIZATION));
            assertEquals(0, opens.get());
        }
        assertFalse(hasArchivedReceipt());
        assertEquals(CHANGES.getFirst().before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
    }

    @Test void exactAllBeforeReceiptArchivesWithoutAnySqlReplay() throws Exception {
        Path db = seed();
        prepareActiveBeforeReceipt(db);
        Path active = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        byte[] original = Files.readAllBytes(active);
        String amount = query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored");
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertTrue(DrawerMaintenanceRecovery.reconcileActive(
                () -> DriverManager.getConnection("jdbc:sqlite:" + db),
                lease, () -> true, db, AUTHORIZATION));
        }
        assertFalse(Files.exists(active));
        assertFalse(Files.exists(directory.resolve(DrawerTextureReceipt.FILE_NAME + ".tmp")));
        assertTrue(hasArchivedReceipt());
        assertEquals(CHANGES.getFirst().before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals(amount, query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored"));
        assertTrue(original.length > 0);
    }

    @Test void exactAllAfterReceiptArchivesWithoutReapplyingTheCommittedUpdate() throws Exception {
        Path db = seed();
        String balance = query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored");
        DrawerTextureTransaction.execute(
            () -> DriverManager.getConnection("jdbc:sqlite:" + db), () -> true, work(db));
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            var factory = (DrawerTextureTransaction.ConnectionFactory) () ->
                DriverManager.getConnection("jdbc:sqlite:" + db);
            assertTrue(DrawerMaintenanceRecovery.reconcileActive(factory, lease, () -> true, db, AUTHORIZATION));
            assertFalse(DrawerMaintenanceRecovery.reconcileActive(factory, lease, () -> true, db, AUTHORIZATION));
        }
        assertTrue(hasArchivedReceipt());
        assertFalse(Files.exists(directory.resolve(DrawerTextureReceipt.FILE_NAME)));
        assertEquals(CHANGES.getFirst().after(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("Zm9yZWlnbg==", query(db, "SELECT Item FROM ItemStack WHERE ItemID='11'"));
        assertEquals(balance, query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored"));
    }

    @Test void foreignGrantCannotArchiveOrReapplyHistoricalReceipt() throws Exception {
        Path db = seed();
        prepareActiveBeforeReceipt(db);
        Path active = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        byte[] before = Files.readAllBytes(active);
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertThrows(IOException.class, () -> DrawerMaintenanceRecovery.reconcileActive(
                () -> DriverManager.getConnection("jdbc:sqlite:" + db),
                lease, () -> true, db, "b".repeat(64)));
        }
        assertArrayEquals(before, Files.readAllBytes(active));
        assertFalse(hasArchivedReceipt());
        assertEquals(CHANGES.getFirst().before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
    }

    @Test void changedLedgerCannotBeMisclassifiedAsACompletedReceipt() throws Exception {
        Path db = seed();
        prepareActiveBeforeReceipt(db);
        Path active = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        byte[] before = Files.readAllBytes(active);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db);
             var sql = connection.createStatement()) {
            sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
        }
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertThrows(SQLException.class, () -> DrawerMaintenanceRecovery.reconcileActive(
                () -> DriverManager.getConnection("jdbc:sqlite:" + db),
                lease, () -> true, db, AUTHORIZATION));
        }
        assertArrayEquals(before, Files.readAllBytes(active));
        assertFalse(hasArchivedReceipt());
        assertEquals("18", query(db, "SELECT Amount FROM ItemStored WHERE ContainerID='2' AND ItemID='10'"));
    }

    @Test void temporaryMarkerAndRevokedGrantRemainUnresolved() throws Exception {
        Path db = seed();
        prepareActiveBeforeReceipt(db);
        Path active = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        byte[] before = Files.readAllBytes(active);
        var opened = new AtomicInteger();
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertThrows(SQLException.class, () -> DrawerMaintenanceRecovery.reconcileActive(() -> {
                    opened.incrementAndGet();
                    return DriverManager.getConnection("jdbc:sqlite:" + db);
                }, lease, () -> false, db, AUTHORIZATION));
            assertEquals(0, opened.get());
            Path temp = directory.resolve(DrawerTextureReceipt.FILE_NAME + ".tmp");
            Files.writeString(temp, "unresolved temporary evidence");
            assertThrows(IOException.class, () -> DrawerMaintenanceRecovery.reconcileActive(() -> {
                    opened.incrementAndGet();
                    return DriverManager.getConnection("jdbc:sqlite:" + db);
                }, lease, () -> true, db, AUTHORIZATION));
            assertEquals(0, opened.get());
            assertEquals("unresolved temporary evidence", Files.readString(temp));
        }
        assertArrayEquals(before, Files.readAllBytes(active));
        assertFalse(hasArchivedReceipt());
    }
}

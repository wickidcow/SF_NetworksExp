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

import static com.ytdd9527.networksexpansion.utils.databases.DrawerTextureRowUpdate.ReceiptState.*;
import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureReceiptRecoveryTest {
    @TempDir Path directory;
    private static final String AUTHORIZATION = "a".repeat(64);
    private static final List<DrawerTextureRowUpdate.Change> CHANGES = List.of(
        new DrawerTextureRowUpdate.Change("10", "b2xk\r\nLWE=", "bmV3LWE="),
        new DrawerTextureRowUpdate.Change("11", "b2xkLWI=", "bmV3LWI="));

    private Connection open(Path database) throws SQLException {
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
        try (var sql = connection.createStatement()) {
            sql.execute("PRAGMA busy_timeout=0");
            sql.execute("PRAGMA synchronous=FULL");
        } catch (SQLException failure) {
            connection.close();
            throw failure;
        }
        return connection;
    }

    private Path receipt(Path database) {
        return database.resolveSibling(DrawerTextureReceipt.FILE_NAME);
    }

    private Path seed(String name, boolean commit) throws Exception {
        Path root = Files.createDirectory(directory.resolve(name));
        Path database = root.resolve("CargoStorageUnits.db");
        try (var lease = DrawerDatabaseLease.acquire(root);
             var c = open(database); var sql = c.createStatement()) {
            assertTrue(lease.owns(root));
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute(DataTables.CONTAINER_CREATION);
            sql.execute(DataTables.ITEM_STACK_CREATION);
            sql.execute(DataTables.ITEM_STORED_CREATION);
            sql.execute(DataTables.ENVIRONMENT_CREATION);
            sql.execute("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID, ItemID)");
            sql.execute("CREATE INDEX idx_networks_container_location ON Container(IsPlaced, LastLocation)");
            sql.execute("INSERT INTO Container VALUES (1,'owner-a',1,1,'placed'), (2,'owner-b',1,0,'offline')");
            sql.execute("INSERT INTO ItemStored VALUES (1,10,2147483647), (2,10,19), (2,11,7)");
            sql.execute("INSERT INTO Environment VALUES ('NEXT_ITEM_ID',12)");
            try (var insert = c.prepareStatement("INSERT INTO ItemStack VALUES (?,?)")) {
                for (var change : CHANGES) {
                    insert.setString(1, change.id()); insert.setString(2, change.before()); insert.executeUpdate();
                }
            }
            c.setAutoCommit(false);
            Path amounts = DrawerRecoveryJournal.pathFor(root), templates = DrawerTemplateJournal.pathFor(root);
            DrawerTextureReceipt.prepare(c, database, receipt(database), amounts, templates, AUTHORIZATION, CHANGES);
            if (commit) {
                DrawerTextureReceipt.applyPreparedInTransaction(c, database, receipt(database), amounts, templates,
                    AUTHORIZATION, CHANGES);
                c.commit();
            } else {
                c.rollback();
            }
        }
        return database;
    }

    private List<String> stock(Path db) throws SQLException {
        try (var c = open(db); var sql = c.createStatement();
             var rows = sql.executeQuery("SELECT ContainerID || ':' || ItemID || ':' || Amount FROM ItemStored ORDER BY ContainerID, ItemID")) {
            var values = new java.util.ArrayList<String>();
            while (rows.next()) values.add(rows.getString(1));
            return values;
        }
    }

    private List<String> templates(Path db) throws SQLException {
        try (var c = open(db); var sql = c.createStatement();
             var rows = sql.executeQuery("SELECT Item FROM ItemStack ORDER BY ItemID")) {
            var values = new java.util.ArrayList<String>();
            while (rows.next()) values.add(rows.getString(1));
            return values;
        }
    }

    @Test void bothExactStatesRetainBeforeImagesWithoutReplayAndPermitNormalStartupGuard() throws Exception {
        for (boolean commit : List.of(false, true)) {
            Path db = seed("state-" + commit, commit);
            byte[] original = Files.readAllBytes(receipt(db));
            List<String> amounts = stock(db), items = templates(db);
            AtomicInteger opens = new AtomicInteger();
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                Path archive = DrawerTextureReceiptRecovery.resolve(() -> {
                    opens.incrementAndGet();
                    return open(db);
                }, lease, () -> true, db, AUTHORIZATION, commit ? ALL_AFTER : ALL_BEFORE);
                assertEquals(2, opens.get());
                assertArrayEquals(original, Files.readAllBytes(archive));
                assertFalse(Files.exists(receipt(db)));
                assertDoesNotThrow(() -> DrawerTextureStartupGuard.requireClear(db.getParent()));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
                assertEquals(CHANGES.stream().map(row -> commit ? row.after() : row.before()).toList(), items);
                assertTrue(lease.owns(db.getParent()));
            }
        }
    }

    @Test void mixedStateWrongAuthorizationAndWrongExpectedStateRetainExactActiveReceipt() throws Exception {
        Path db = seed("mixed", false);
        byte[] original = Files.readAllBytes(receipt(db));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolve(() -> open(db),
                lease, () -> true, db, "b".repeat(64), ALL_BEFORE));
            assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolve(() -> open(db),
                lease, () -> true, db, AUTHORIZATION, ALL_AFTER));
            try (var c = open(db); var update = c.prepareStatement("UPDATE ItemStack SET Item=? WHERE ItemID='10'")) {
                update.setString(1, CHANGES.getFirst().after()); update.executeUpdate();
            }
            assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolve(() -> open(db),
                lease, () -> true, db, AUTHORIZATION, ALL_BEFORE));
            assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolve(() -> open(db),
                lease, () -> true, db, AUTHORIZATION, CONFLICT));
            assertArrayEquals(original, Files.readAllBytes(receipt(db)));
            assertThrows(SQLException.class, () -> DrawerTextureStartupGuard.requireClear(db.getParent()));
        }
    }

    @Test void busyCheckpointLeavesEvidenceAndStockUnchanged() throws Exception {
        Path db = seed("busy", true);
        byte[] original = Files.readAllBytes(receipt(db));
        List<String> amounts = stock(db);
        try (var lease = DrawerDatabaseLease.acquire(db.getParent());
             var reader = open(db); var writer = open(db); var sql = writer.createStatement()) {
            reader.setAutoCommit(false);
            try (var read = reader.createStatement(); var rows = read.executeQuery("SELECT Amount FROM ItemStored")) {
                assertTrue(rows.next());
                // Change and restore a ledger value in committed transactions;
                // the exact logical snapshot is unchanged but WAL has newer frames.
                sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
                sql.executeUpdate("UPDATE ItemStored SET Amount='19' WHERE ContainerID='2' AND ItemID='10'");
                assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolve(() -> open(db),
                    lease, () -> true, db, AUTHORIZATION, ALL_AFTER));
                assertArrayEquals(original, Files.readAllBytes(receipt(db)));
                assertEquals(amounts, stock(db));
            }
            reader.rollback();
            Path archive = DrawerTextureReceiptRecovery.resolve(() -> open(db), lease, () -> true, db,
                AUTHORIZATION, ALL_AFTER);
            assertArrayEquals(original, Files.readAllBytes(archive));
            assertEquals(amounts, stock(db));
        }
    }

    @Test void misroutedFirstOrSecondConnectionLeavesBothReceiptsAndStockExact() throws Exception {
        Path db = seed("bound-owner", true);
        Path foreign = seed("foreign-owner", false);
        byte[] original = Files.readAllBytes(receipt(db));
        byte[] foreignOriginal = Files.readAllBytes(receipt(foreign));
        List<String> amounts = stock(db), items = templates(db);
        List<String> foreignAmounts = stock(foreign), foreignItems = templates(foreign);
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            for (int wrongOpen : List.of(1, 2)) {
                AtomicInteger opens = new AtomicInteger();
                Connection misrouted = open(foreign);
                try {
                    assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolve(
                        () -> opens.incrementAndGet() == wrongOpen ? misrouted : open(db),
                        lease, () -> true, db, AUTHORIZATION, ALL_AFTER));
                    assertEquals(wrongOpen, opens.get());
                    assertTrue(misrouted.isClosed());
                } finally {
                    if (!misrouted.isClosed()) misrouted.close();
                }
                assertArrayEquals(original, Files.readAllBytes(receipt(db)));
                assertArrayEquals(foreignOriginal, Files.readAllBytes(receipt(foreign)));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
                assertEquals(foreignAmounts, stock(foreign));
                assertEquals(foreignItems, templates(foreign));
                assertTrue(lease.owns(db.getParent()));
            }
        }
    }

    private Path marker(Path db) {
        return receipt(db).resolveSibling(DrawerTextureReceipt.FILE_NAME + ".tmp");
    }

    private Path interruptedArchive(Path db, byte[] evidence) throws Exception {
        return receipt(db).resolveSibling(DrawerTextureReceipt.FILE_NAME + ".archive-"
            + java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(evidence)));
    }

    @Test void markerOnlyRecoveryReclassifiesCommittedRowsAndPreservesArchive() throws Exception {
        for (boolean linked : List.of(false, true)) {
            Path db = seed("interrupted-" + linked, true);
            byte[] evidence = Files.readAllBytes(receipt(db));
            List<String> amounts = stock(db), items = templates(db);
            Path archive = interruptedArchive(db, evidence);
            Files.move(receipt(db), marker(db));
            if (linked) Files.createLink(archive, marker(db));
            else Files.write(archive, evidence);
            AtomicInteger opens = new AtomicInteger();
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                assertThrows(SQLException.class, () -> DrawerTextureStartupGuard.requireClear(db.getParent()));
                assertEquals(archive, DrawerTextureReceiptRecovery.resolveInterruptedCommitted(() -> {
                    opens.incrementAndGet();
                    return open(db);
                }, lease, () -> true, db, AUTHORIZATION));
                assertEquals(2, opens.get());
                assertArrayEquals(evidence, Files.readAllBytes(archive));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
                assertFalse(Files.exists(marker(db)));
                DrawerTextureStartupGuard.requireClear(db.getParent());
            }
        }
    }

    @Test void markerOnlyRecoveryRejectsBeforeStateForeignAuthorityAndMissingArchive() throws Exception {
        for (boolean commit : List.of(false, true)) {
            Path db = seed("interrupted-refusal-" + commit, commit);
            byte[] evidence = Files.readAllBytes(receipt(db));
            Path archive = interruptedArchive(db, evidence);
            Files.move(receipt(db), marker(db));
            List<String> amounts = stock(db), items = templates(db);
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                if (commit) {
                    assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommitted(
                        () -> open(db), lease, () -> true, db, AUTHORIZATION));
                }
                Files.write(archive, evidence);
                assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommitted(
                    () -> open(db), lease, () -> true, db, "b".repeat(64)));
                if (!commit) {
                    assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommitted(
                        () -> open(db), lease, () -> true, db, AUTHORIZATION));
                }
                assertArrayEquals(evidence, Files.readAllBytes(marker(db)));
                assertArrayEquals(evidence, Files.readAllBytes(archive));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
            }
        }
    }

    @Test void markerOnlyRecoveryRefusesChangedStockOrActiveReceipt() throws Exception {
        Path db = seed("interrupted-stock", true);
        byte[] evidence = Files.readAllBytes(receipt(db));
        Path archive = interruptedArchive(db, evidence);
        Files.move(receipt(db), marker(db));
        Files.write(archive, evidence);
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            try (var c = open(db); var sql = c.createStatement()) {
                sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
            }
            List<String> amounts = stock(db), items = templates(db);
            assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommitted(
                () -> open(db), lease, () -> true, db, AUTHORIZATION));
            Files.write(receipt(db), evidence);
            assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommitted(
                () -> open(db), lease, () -> true, db, AUTHORIZATION));
            assertArrayEquals(evidence, Files.readAllBytes(receipt(db)));
            assertArrayEquals(evidence, Files.readAllBytes(marker(db)));
            assertArrayEquals(evidence, Files.readAllBytes(archive));
            assertEquals(amounts, stock(db));
            assertEquals(items, templates(db));
        }
    }

    @Test void activeAndMarkerRecoveryPreservesExactCommittedLedgerAndExistingArchive() throws Exception {
        for (boolean linked : List.of(false, true)) {
            Path db = seed("dual-committed-" + linked, true);
            byte[] evidence = Files.readAllBytes(receipt(db));
            Path archive = interruptedArchive(db, evidence);
            Files.write(marker(db), evidence);
            if (linked) Files.createLink(archive, marker(db));
            else Files.write(archive, evidence);
            List<String> amounts = stock(db), items = templates(db);
            AtomicInteger opens = new AtomicInteger();
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                assertEquals(archive, DrawerTextureReceiptRecovery.resolveInterruptedCommittedWithActive(() -> {
                    opens.incrementAndGet(); return open(db);
                }, lease, () -> true, db, AUTHORIZATION));
                assertEquals(2, opens.get());
                assertFalse(Files.exists(receipt(db)));
                assertFalse(Files.exists(marker(db)));
                assertArrayEquals(evidence, Files.readAllBytes(archive));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
                DrawerTextureStartupGuard.requireClear(db.getParent());
            }
        }
    }

    @Test void activeAndMarkerRecoveryRejectsPublicationTailAndMissingOrConflictingArchive() throws Exception {
        for (boolean committed : List.of(false, true)) {
            Path db = seed("dual-refusal-" + committed, committed);
            byte[] evidence = Files.readAllBytes(receipt(db));
            Path archive = interruptedArchive(db, evidence);
            if (committed) Files.write(marker(db), evidence);
            else Files.createLink(marker(db), receipt(db));
            List<String> amounts = stock(db), items = templates(db);
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                if (committed) {
                    assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommittedWithActive(
                        () -> open(db), lease, () -> true, db, AUTHORIZATION));
                    Files.write(archive, new byte[] {0});
                    assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommittedWithActive(
                        () -> open(db), lease, () -> true, db, AUTHORIZATION));
                    assertArrayEquals(new byte[] {0}, Files.readAllBytes(archive));
                } else {
                    Files.write(archive, evidence);
                    assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedCommittedWithActive(
                        () -> open(db), lease, () -> true, db, AUTHORIZATION));
                }
                assertArrayEquals(evidence, Files.readAllBytes(receipt(db)));
                assertArrayEquals(evidence, Files.readAllBytes(marker(db)));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
            }
        }
    }

    @Test void committedPreArchiveRecoveryCreatesExactArchiveWithoutChangingStock() throws Exception {
        for (boolean previouslyLinked : List.of(false, true)) {
            Path db = seed("pre-archive-" + previouslyLinked, true);
            byte[] evidence = Files.readAllBytes(receipt(db));
            Path archive = interruptedArchive(db, evidence);
            Files.write(marker(db), evidence);
            if (previouslyLinked) Files.createLink(archive, marker(db));
            List<String> amounts = stock(db), items = templates(db);
            AtomicInteger opens = new AtomicInteger();
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                assertEquals(archive, DrawerTextureReceiptRecovery.resolveInterruptedBeforeArchive(() -> {
                    opens.incrementAndGet(); return open(db);
                }, lease, () -> true, db, AUTHORIZATION));
                assertEquals(2, opens.get());
                assertArrayEquals(evidence, Files.readAllBytes(archive));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
                assertFalse(Files.exists(receipt(db)));
                assertFalse(Files.exists(marker(db)));
                DrawerTextureStartupGuard.requireClear(db.getParent());
            }
        }
    }

    @Test void preArchiveRecoveryRefusesUncommittedOrChangedLedgerWithoutPublishing() throws Exception {
        for (boolean committed : List.of(false, true)) {
            Path db = seed("pre-archive-refusal-" + committed, committed);
            byte[] evidence = Files.readAllBytes(receipt(db));
            Path archive = interruptedArchive(db, evidence);
            if (committed) {
                Files.write(marker(db), evidence);
                try (var conn = open(db); var sql = conn.createStatement()) {
                    sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
                }
            } else Files.createLink(marker(db), receipt(db));
            List<String> amounts = stock(db), items = templates(db);
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedBeforeArchive(
                    () -> open(db), lease, () -> true, db, AUTHORIZATION));
                assertTrue(Files.notExists(archive));
                assertArrayEquals(evidence, Files.readAllBytes(receipt(db)));
                assertArrayEquals(evidence, Files.readAllBytes(marker(db)));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
            }
        }
    }

    @Test void interruptedPublicationArchivesUntouchedDatabaseWithoutReplayingChanges() throws Exception {
        for (boolean linked : List.of(false, true)) {
            Path db = seed("publication-" + linked, false);
            byte[] evidence = Files.readAllBytes(receipt(db));
            if (linked) Files.createLink(marker(db), receipt(db));
            else Files.move(receipt(db), marker(db));
            List<String> amounts = stock(db), items = templates(db);
            AtomicInteger opens = new AtomicInteger();
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                assertThrows(SQLException.class, () -> DrawerTextureStartupGuard.requireClear(db.getParent()));
                Path archive = DrawerTextureReceiptRecovery.resolveInterruptedPublication(() -> {
                    opens.incrementAndGet(); return open(db);
                }, lease, () -> true, db, AUTHORIZATION);
                assertEquals(2, opens.get());
                assertArrayEquals(evidence, Files.readAllBytes(archive));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
                assertEquals(CHANGES.stream().map(row -> row.before()).toList(), items);
                assertFalse(Files.exists(receipt(db)));
                assertFalse(Files.exists(marker(db)));
                DrawerTextureStartupGuard.requireClear(db.getParent());
            }
        }
    }

    @Test void interruptedPublicationRejectsCommittedMixedForeignAndIndependentEvidence() throws Exception {
        for (String state : List.of("committed", "mixed", "foreign", "independent", "changed-stock")) {
            Path db = seed("publication-refusal-" + state, state.equals("committed"));
            byte[] evidence = Files.readAllBytes(receipt(db));
            if (state.equals("independent")) Files.write(marker(db), evidence);
            else Files.createLink(marker(db), receipt(db));
            if (state.equals("mixed")) {
                try (var c = open(db); var update = c.prepareStatement("UPDATE ItemStack SET Item=? WHERE ItemID='10'")) {
                    update.setString(1, CHANGES.getFirst().after()); update.executeUpdate();
                }
            }
            if (state.equals("changed-stock")) {
                try (var c = open(db); var sql = c.createStatement()) {
                    sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
                }
            }
            List<String> amounts = stock(db), items = templates(db);
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                String auth = state.equals("foreign") ? "b".repeat(64) : AUTHORIZATION;
                if (state.equals("foreign") || state.equals("independent")) {
                    assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedPublication(
                        () -> open(db), lease, () -> true, db, auth));
                } else {
                    assertThrows(SQLException.class, () -> DrawerTextureReceiptRecovery.resolveInterruptedPublication(
                        () -> open(db), lease, () -> true, db, auth));
                }
                assertArrayEquals(evidence, Files.readAllBytes(receipt(db)));
                assertArrayEquals(evidence, Files.readAllBytes(marker(db)));
                assertEquals(amounts, stock(db));
                assertEquals(items, templates(db));
                assertThrows(SQLException.class, () -> DrawerTextureStartupGuard.requireClear(db.getParent()));
            }
        }
    }

    @Test void startupDispatchRecoversEachExactInterruptedStateWithoutReplayingStock() throws Exception {
        for (String state : List.of("active-before", "active-after", "temporary-before",
                "linked-before", "marker-after", "dual-after", "pre-archive-after")) {
            boolean committed = state.endsWith("after");
            Path db = seed("startup-" + state, committed);
            byte[] evidence = Files.readAllBytes(receipt(db));
            if (state.equals("temporary-before")) Files.move(receipt(db), marker(db));
            if (state.equals("linked-before")) Files.createLink(marker(db), receipt(db));
            if (state.equals("marker-after")) {
                Files.move(receipt(db), marker(db));
                Files.createLink(interruptedArchive(db, evidence), marker(db));
            }
            if (state.equals("dual-after") || state.equals("pre-archive-after")) {
                Files.write(marker(db), evidence);
                if (state.equals("dual-after")) Files.createLink(interruptedArchive(db, evidence), marker(db));
            }
            List<String> amounts = stock(db), items = templates(db);
            AtomicInteger opens = new AtomicInteger();
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                var archive = DrawerTextureReceiptRecovery.recoverForStartup(() -> {
                    opens.incrementAndGet(); return open(db);
                }, lease, () -> true, db, AUTHORIZATION);
                assertEquals(3, opens.get(), state);
                assertNotNull(archive);
                assertArrayEquals(evidence, Files.readAllBytes(archive), state);
                assertEquals(amounts, stock(db), state);
                assertEquals(items, templates(db), state);
                assertTrue(lease.owns(db.getParent()));
                assertDoesNotThrow(() -> DrawerTextureStartupGuard.requireClear(db.getParent()));
                assertNull(DrawerTextureReceiptRecovery.recoverForStartup(() -> {
                    fail("Clear startup must not open a recovery connection"); return open(db);
                }, lease, () -> true, db, AUTHORIZATION));
            }
        }
    }

    @Test void startupDispatchRefusesForeignMixedOrMissingArchiveWithoutFallback() throws Exception {
        for (String state : List.of("foreign", "mixed", "missing-archive", "changed-stock", "different-marker")) {
            Path db = seed("startup-refusal-" + state, state.equals("missing-archive"));
            byte[] evidence = Files.readAllBytes(receipt(db));
            if (state.equals("missing-archive")) Files.move(receipt(db), marker(db));
            if (state.equals("different-marker")) Files.writeString(marker(db), "different");
            if (state.equals("mixed")) {
                try (var c = open(db); var update = c.prepareStatement("UPDATE ItemStack SET Item=? WHERE ItemID='10'")) {
                    update.setString(1, CHANGES.getFirst().after()); update.executeUpdate();
                }
            }
            if (state.equals("changed-stock")) {
                try (var c = open(db); var sql = c.createStatement()) {
                    sql.executeUpdate("UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
                }
            }
            List<String> amounts = stock(db), items = templates(db);
            String auth = state.equals("foreign") ? "b".repeat(64) : AUTHORIZATION;
            try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
                assertThrows(Exception.class, () -> DrawerTextureReceiptRecovery.recoverForStartup(
                    () -> open(db), lease, () -> true, db, auth), state);
                assertArrayEquals(evidence, Files.readAllBytes(state.equals("missing-archive") ? marker(db) : receipt(db)));
                if (state.equals("different-marker")) assertEquals("different", Files.readString(marker(db)));
                assertEquals(amounts, stock(db), state);
                assertEquals(items, templates(db), state);
                assertTrue(Files.notExists(interruptedArchive(db, evidence)), state);
                assertTrue(lease.owns(db.getParent()));
            }
        }
    }

    @Test void startupDispatchRejectsRevokedGrantBeforeOpeningSql() throws Exception {
        Path db = seed("startup-revoked", false);
        byte[] evidence = Files.readAllBytes(receipt(db));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent())) {
            assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.recoverForStartup(() -> {
                fail("Revoked startup must not open recovery SQL"); return open(db);
            }, lease, () -> false, db, AUTHORIZATION));
            assertArrayEquals(evidence, Files.readAllBytes(receipt(db)));
            assertTrue(lease.owns(db.getParent()));
        }
    }

    @Test void absentAuthorizationOrWrongLeaseRefusesBeforeConnectionOpen() throws Exception {
        Path db = seed("authorization", false);
        Path other = Files.createDirectory(directory.resolve("other"));
        AtomicInteger opens = new AtomicInteger();
        DrawerTextureTransaction.ConnectionFactory factory = () -> {
            opens.incrementAndGet();
            return open(db);
        };
        byte[] original = Files.readAllBytes(receipt(db));
        try (var lease = DrawerDatabaseLease.acquire(db.getParent());
             var wrong = DrawerDatabaseLease.acquire(other)) {
            assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolve(factory,
                lease, () -> false, db, AUTHORIZATION, ALL_BEFORE));
            assertThrows(IOException.class, () -> DrawerTextureReceiptRecovery.resolve(factory,
                wrong, () -> true, db, AUTHORIZATION, ALL_BEFORE));
            assertEquals(0, opens.get());
            assertArrayEquals(original, Files.readAllBytes(receipt(db)));
        }
    }
}

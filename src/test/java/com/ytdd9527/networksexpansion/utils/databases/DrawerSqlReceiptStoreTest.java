package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Real Xerial SQLite transactions on a disposable database. No Bukkit or fake JDBC. */
class DrawerSqlReceiptStoreTest {
    private static final String AUTH = "a".repeat(64);
    private static final String FOREIGN = "b".repeat(64);
    private static final DrawerTextureRowUpdate.Change FIRST =
        new DrawerTextureRowUpdate.Change("10", "b2xk\r\nLWE=", "bmV3LWE=");
    private static final DrawerTextureRowUpdate.Change SECOND =
        new DrawerTextureRowUpdate.Change("11", "b2xkLWI=", "bmV3LWI=");
    @TempDir Path directory;

    private Path seed() throws Exception {
        Path db = directory.toRealPath().resolve("CargoStorageUnits.db");
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db); var sql = c.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("PRAGMA synchronous=FULL");
            sql.execute(DataTables.CONTAINER_CREATION);
            sql.execute(DataTables.ITEM_STACK_CREATION);
            sql.execute(DataTables.ITEM_STORED_CREATION);
            sql.execute(DataTables.ENVIRONMENT_CREATION);
            sql.execute("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID,ItemID)");
            sql.execute("CREATE INDEX idx_networks_container_location ON Container(IsPlaced,LastLocation)");
            sql.execute("INSERT INTO Container VALUES (1,'11111111-1111-1111-1111-111111111111',12,1,'abcdef01-2345-6789-abcd-ef0123456789;1;2;3'),(2,'22222222-2222-2222-2222-222222222222',1,0,'offline')");
            sql.execute("INSERT INTO ItemStored VALUES (1,10,2147483647),(2,10,19),(2,11,7)");
            sql.execute("INSERT INTO Environment VALUES ('NEXT_ITEM_ID',12)");
            try (var insert = c.prepareStatement("INSERT INTO ItemStack VALUES (?,?)")) {
                insert.setString(1, FIRST.id()); insert.setString(2, FIRST.before()); insert.executeUpdate();
                insert.setString(1, SECOND.id()); insert.setString(2, SECOND.before()); insert.executeUpdate();
            }
        }
        return db;
    }

    static Connection transaction(Path db) throws SQLException {
        Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
        try (var sql = c.createStatement()) {
            sql.execute("PRAGMA synchronous=FULL");
            sql.execute("PRAGMA foreign_keys=ON");
        }
        c.setAutoCommit(false);
        return c;
    }

    static Path amounts(Path db) { return DrawerRecoveryJournal.pathFor(db.getParent()); }
    static Path templates(Path db) { return DrawerTemplateJournal.pathFor(db.getParent()); }

    private DrawerSqlReceiptStore.Pass start(Path db) throws Exception {
        try (var c = transaction(db)) {
            var pass = DrawerSqlReceiptStore.beginOrResume(c, db, amounts(db), templates(db), AUTH, () -> true);
            c.commit();
            return pass;
        }
    }

    private DrawerSqlReceiptStore.Pass append(Path db, String ledger, DrawerTextureRowUpdate.Change change)
            throws Exception {
        try (var c = transaction(db)) {
            var pass = DrawerSqlReceiptStore.append(c, db, amounts(db), templates(db),
                AUTH, ledger, List.of(change), () -> true);
            c.commit();
            return pass;
        }
    }

    private DrawerSqlReceiptStore.Pass verify(Path db) throws Exception {
        try (var c = transaction(db)) {
            var pass = DrawerSqlReceiptStore.verify(c, db, amounts(db), templates(db), AUTH, () -> true);
            c.rollback();
            return pass;
        }
    }

    private String query(Path db, String query) throws SQLException {
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db);
                var sql = c.createStatement(); var row = sql.executeQuery(query)) {
            assertTrue(row.next());
            return row.getString(1);
        }
    }

    private void update(Path db, String sql) throws SQLException {
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db); var s = c.createStatement()) {
            s.executeUpdate(sql);
        }
    }

    private void checkpoint(Path db) throws SQLException {
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db);
                var s = c.createStatement(); var row = s.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)")) {
            assertTrue(row.next());
            assertEquals(0, row.getInt(1), "Busy checkpoint is not durable finalization");
        }
    }

    @Test void atomicBatchesConserveWholeLedgerAndRetainCanonicalFoldedBeforeImage() throws Exception {
        Path db = seed();
        var original = start(db);
        var first = append(db, original.finalLedger(), FIRST);
        var second = append(db, first.finalLedger(), SECOND);
        assertEquals(original.baseline(), second.baseline());
        assertEquals(List.of(FIRST, SECOND), verify(db).changes());
        assertEquals("2147483673", query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored"));
        assertEquals(FIRST.after(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals(SECOND.after(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='11'"));
        assertFalse(Files.exists(db.resolveSibling(DrawerTextureReceipt.FILE_NAME)));
        try (var c = transaction(db)) {
            assertThrows(SQLException.class, () -> DrawerTextureSchemaGuard.requireSupported(c));
            assertThrows(SQLException.class, () -> DrawerSqlReceiptStore.requireClear(c));
            var marked = DrawerSqlReceiptStore.markOwnerVerified(c, db, amounts(db), templates(db),
                AUTH, second.finalLedger(), () -> true);
            assertTrue(marked.ownerVerified());
            c.commit();
        }
        checkpoint(db);
        assertTrue(verify(db).ownerVerified());
        try (var c = transaction(db)) {
            DrawerSqlReceiptStore.requireClear(c);
            c.rollback();
        }
        // Future legitimate stock changes must not be constrained by a historical verified archive.
        update(db, "UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
        try (var c = transaction(db)) {
            DrawerSqlReceiptStore.requireClear(c);
            assertThrows(SQLException.class, () -> DrawerSqlReceiptStore.verify(c, db, amounts(db),
                templates(db), AUTH, () -> true));
            c.rollback();
        }
    }

    @Test void rollbackNeverLeavesTemplateWithoutItsReceiptOrChangesThePass() throws Exception {
        Path db = seed();
        var pass = start(db);
        try (var c = transaction(db)) {
            DrawerSqlReceiptStore.append(c, db, amounts(db), templates(db),
                AUTH, pass.finalLedger(), List.of(FIRST), () -> true);
            c.rollback();
        }
        assertEquals(pass, verify(db));
        assertEquals(FIRST.before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("0", query(db, "SELECT count(*) FROM NetworksDoctorBatch"));
    }

    @Test void rejectsForeignPassStaleLedgerRepeatedIdsAndExternalJournal() throws Exception {
        Path db = seed();
        var pass = start(db);
        try (var c = transaction(db)) {
            assertThrows(SQLException.class, () -> DrawerSqlReceiptStore.beginOrResume(c, db,
                amounts(db), templates(db), FOREIGN, () -> true));
            assertThrows(SQLException.class, () -> DrawerSqlReceiptStore.append(c, db, amounts(db),
                templates(db), AUTH, FOREIGN, List.of(FIRST), () -> true));
            assertThrows(SQLException.class, () -> DrawerSqlReceiptStore.verify(c, db, amounts(db),
                templates(db), AUTH, () -> false));
            c.rollback();
        }
        var next = append(db, pass.finalLedger(), FIRST);
        try (var c = transaction(db)) {
            assertThrows(SQLException.class, () -> DrawerSqlReceiptStore.append(c, db, amounts(db),
                templates(db), AUTH, next.finalLedger(), List.of(FIRST), () -> true));
            c.rollback();
        }
        Files.writeString(db.resolveSibling(DrawerTextureReceipt.FILE_NAME), "foreign");
        try (var c = transaction(db)) {
            assertThrows(SQLException.class, () -> DrawerSqlReceiptStore.verify(c, db, amounts(db),
                templates(db), AUTH, () -> true));
            c.rollback();
        }
        assertEquals(FIRST.after(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("1", query(db, "SELECT count(*) FROM NetworksDoctorBatch"));
    }

    @Test void rejectsChangedStockAndCorruptCanonicalReceipt() throws Exception {
        Path db = seed();
        append(db, start(db).finalLedger(), FIRST);
        update(db, "UPDATE ItemStored SET Amount='18' WHERE ContainerID='2' AND ItemID='10'");
        assertThrows(SQLException.class, () -> verify(db));
        update(db, "UPDATE ItemStored SET Amount='19' WHERE ContainerID='2' AND ItemID='10'");
        assertEquals(List.of(FIRST), verify(db).changes());
        update(db, "UPDATE NetworksDoctorBatch SET Payload=X'00'");
        assertThrows(SQLException.class, () -> verify(db));
    }

    @Test void wrongDatabaseConnectionCannotCreateEvenAnEmptyPass() throws Exception {
        Path db = seed();
        Path foreign = Files.createDirectory(directory.resolve("other")).resolve("CargoStorageUnits.db");
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + foreign);
             var sql = c.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("CREATE TABLE Sentinel(Id INTEGER)");
            sql.execute("INSERT INTO Sentinel VALUES(731)");
        }
        try (var c = transaction(foreign)) {
            assertThrows(IOException.class, () -> DrawerSqlReceiptStore.beginOrResume(c, db,
                amounts(db), templates(db), AUTH, () -> true));
            c.rollback();
        }
        assertEquals("731", query(foreign, "SELECT Id FROM Sentinel"));
        assertEquals("0", query(foreign, "SELECT count(*) FROM sqlite_master WHERE name='NetworksDoctorPass'"));
        assertEquals("0", query(db, "SELECT count(*) FROM sqlite_master WHERE name='NetworksDoctorPass'"));
    }

    @Test void refusesPartialAndUnexpectedSqlSchemas() throws Exception {
        Path db = seed();
        update(db, DrawerSqlReceiptStore.PASS_DDL);
        assertThrows(SQLException.class, () -> start(db));
        update(db, DrawerSqlReceiptStore.BATCH_DDL);
        update(db, "CREATE TABLE Unexpected(Id INTEGER)");
        assertThrows(SQLException.class, () -> start(db));
    }

    @Test void abruptNativeProcessExitBeforeAndAfterCommitPreservesBothSides() throws Exception {
        Path db = seed();
        var pass = start(db);
        runCrash(db, pass.finalLedger(), false);
        assertEquals(pass, verify(db));
        assertEquals(FIRST.before(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        runCrash(db, pass.finalLedger(), true);
        var committed = verify(db);
        assertEquals(List.of(FIRST), committed.changes());
        assertFalse(committed.ownerVerified());
        assertEquals(FIRST.after(), query(db, "SELECT Item FROM ItemStack WHERE ItemID='10'"));
        assertEquals("2147483673", query(db, "SELECT sum(CAST(Amount AS INTEGER)) FROM ItemStored"));
    }

    private void runCrash(Path db, String ledger, boolean commit) throws Exception {
        // Use the actual test JVM's resolved driver and classes rather than the Gradle worker bootstrap classpath.
        var paths = new java.util.LinkedHashSet<String>();
        for (Class<?> type : List.of(DrawerSqlReceiptCrashProbe.class, DrawerSqlReceiptStore.class,
                Class.forName("org.sqlite.JDBC"), Class.forName("org.slf4j.LoggerFactory"))) {
            paths.add(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
        }
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin",
            System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        Path log = directory.resolve("child-" + commit + ".log");
        Process child = new ProcessBuilder(javaExecutable, "-cp", String.join(java.io.File.pathSeparator, paths),
            DrawerSqlReceiptCrashProbe.class.getName(), db.toString(), ledger, Boolean.toString(commit))
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS), "Native crash child timed out");
            assertEquals(73, child.exitValue(), Files.readString(log));
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
    }
}

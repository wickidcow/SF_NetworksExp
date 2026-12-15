package com.ytdd9527.networksexpansion.utils.databases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Native JDBC regression: never treat SQLite's rounded REAL text as exact ledger bytes. */
class DrawerRealLedgerGuardTest {
    @TempDir Path directory;

    @Test
    void realContainerFieldsRefuseAdmissionAndDirectFingerprint() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("CargoStorageUnits.db"))) {
            try (var sql = connection.createStatement()) {
                sql.execute("PRAGMA journal_mode=WAL");
                sql.execute("PRAGMA synchronous=FULL");
                sql.execute(DataTables.CONTAINER_CREATION);
                sql.execute(DataTables.ITEM_STACK_CREATION);
                sql.execute(DataTables.ITEM_STORED_CREATION);
                sql.execute(DataTables.ENVIRONMENT_CREATION);
                sql.execute("CREATE UNIQUE INDEX " + DataTables.ITEM_STORED_UNIQUE_INDEX + " ON ItemStored (ContainerID, ItemID)");
                sql.execute("CREATE INDEX " + DataTables.CONTAINER_LOCATION_INDEX + " ON Container (IsPlaced, LastLocation)");
                sql.execute("INSERT INTO Container VALUES ('1','11111111-1111-1111-1111-111111111111',1,0,'abcdef01-2345-6789-abcd-ef0123456789;1;2;3')");
            }
            connection.setAutoCommit(false);
            Path amounts = DrawerRecoveryJournal.pathFor(directory);
            Path templates = DrawerTemplateJournal.pathFor(directory);
            DrawerTextureAdmission.requireSupported(connection, amounts, templates);
            String before = DrawerTextureReceipt.snapshot(connection, List.of());
            for (String column : List.of("SizeType", "IsPlaced")) {
                for (double value : List.of(Math.nextUp(0.5), Math.nextDown(0.5))) {
                    try (var update = connection.prepareStatement("UPDATE Container SET " + column + "=? WHERE ContainerID='1'")) {
                        update.setDouble(1, value);
                        assertEquals(1, update.executeUpdate());
                    }
                    try (var sql = connection.createStatement(); var row = sql.executeQuery("SELECT typeof(" + column + "), " + column + " FROM Container")) {
                        assertTrue(row.next());
                        assertEquals("real", row.getString(1));
                        assertEquals(Double.doubleToRawLongBits(value), Double.doubleToRawLongBits(row.getDouble(2)));
                    }
                    assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amounts, templates));
                    assertThrows(SQLException.class, () -> DrawerTextureReceipt.snapshot(connection, List.of()));
                    connection.rollback();
                    assertEquals(before, DrawerTextureReceipt.snapshot(connection, List.of()));
                }
            }
            try (var sql = connection.createStatement()) {
                sql.executeUpdate("UPDATE Container SET IsPlaced=1 WHERE ContainerID='1'");
            }
            DrawerTextureAdmission.requireSupported(connection, amounts, templates);
            assertNotEquals(before, DrawerTextureReceipt.snapshot(connection, List.of()));
            connection.rollback();
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.balugaq.netex.api.enums.StorageUnitType;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SQL-only domain parity, not world resolution or Bukkit item proof. */
class DrawerHeaderAdmissionTest {
    @TempDir Path directory;
    private static final String OWNER = "abcdef01-2345-6789-abcd-ef0123456789";
    private static final String LOCATION = OWNER + ";1;-2;3";

    @Test
    void exactHeaderIdentitySyntax() {
        assertTrue(DrawerHeaderIdentity.canonicalOwner(OWNER.toUpperCase(Locale.ROOT)));
        assertFalse(DrawerHeaderIdentity.canonicalOwner("1-1-1-1-1"));
        assertTrue(DrawerHeaderIdentity.canonicalPlacedLocation(OWNER + ";-2147483648;0;2147483647"));
        for (String invalid : List.of(OWNER.toUpperCase(Locale.ROOT) + ";0;0;0",
                OWNER + ";00;0;0", OWNER + ";-0;0;0", OWNER + ";+1;0;0", OWNER + ";0;0;2147483648",
                OWNER + ";0;0;0;", "unknown;0;0;0")) {
            assertFalse(DrawerHeaderIdentity.canonicalPlacedLocation(invalid));
        }
    }

    @Test
    void rejectHeadersOutsideRuntimeDomainWithoutWritingRows() throws Exception {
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
                sql.execute("INSERT INTO Container VALUES ('1','" + OWNER + "',0,0,'" + LOCATION + "')");
                sql.execute("INSERT INTO Container VALUES ('2','" + OWNER.toUpperCase(Locale.ROOT) + "',0,0,'" + LOCATION + "')");
            }
            connection.setAutoCommit(false);
            Path amounts = DrawerRecoveryJournal.pathFor(directory);
            Path templates = DrawerTemplateJournal.pathFor(directory);
            DrawerTextureAdmission.requireSupported(connection, amounts, templates);
            String initial = DrawerTextureReceipt.snapshot(connection, List.of());
            for (int tier = 0; tier < StorageUnitType.values().length; tier++) {
                for (int placed = 0; placed <= 1; placed++) {
                    try (var statement = connection.prepareStatement("UPDATE Container SET SizeType=?, IsPlaced=? WHERE ContainerID='1'")) {
                        statement.setInt(1, tier);
                        statement.setInt(2, placed);
                        assertEquals(1, statement.executeUpdate());
                    }
                    DrawerTextureAdmission.requireSupported(connection, amounts, templates);
                    var header = DrawerStartupSnapshot.container(connection, 1, StorageUnitType.values().length);
                    assertEquals(tier, header.tier());
                    assertEquals(placed == 1, header.placed());
                    connection.rollback();
                }
            }
            // An unplaced drawer may retain an obsolete/unparseable historical location.
            try (var sql = connection.createStatement()) {
                assertEquals(1, sql.executeUpdate("UPDATE Container SET LastLocation='offline' WHERE ContainerID='1'"));
            }
            DrawerTextureAdmission.requireSupported(connection, amounts, templates);
            connection.rollback();
            for (String assignment : List.of("SizeType=-1", "SizeType=" + StorageUnitType.values().length,
                    "SizeType=2147483648", "SizeType='bad'", "SizeType=x'31'", "IsPlaced=-1", "IsPlaced=2",
                    "IsPlaced='bad'", "IsPlaced=x'31'", "PlayerUUID=x'31'", "LastLocation=x'31'",
                    "PlayerUUID='owner'", "PlayerUUID='1-1-1-1-1'", "IsPlaced=1, LastLocation='unknown;0;0;0'",
                    "IsPlaced=1, LastLocation='" + OWNER + ";00;0;0'")) {
                try (var sql = connection.createStatement()) {
                    assertEquals(1, sql.executeUpdate("UPDATE Container SET " + assignment + " WHERE ContainerID='1'"));
                }
                String invalid = DrawerTextureReceipt.snapshot(connection, List.of());
                assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amounts, templates));
                assertEquals(invalid, DrawerTextureReceipt.snapshot(connection, List.of()));
                connection.rollback();
                assertEquals(initial, DrawerTextureReceipt.snapshot(connection, List.of()));
            }
            try (var sql = connection.createStatement()) {
                assertEquals(2, sql.executeUpdate("UPDATE Container SET IsPlaced=1"));
            }
            String duplicate = DrawerTextureReceipt.snapshot(connection, List.of());
            assertThrows(SQLException.class, () -> DrawerTextureAdmission.requireSupported(connection, amounts, templates));
            assertEquals(duplicate, DrawerTextureReceipt.snapshot(connection, List.of()));
            connection.rollback();
            assertEquals(initial, DrawerTextureReceipt.snapshot(connection, List.of()));
        }
    }
}

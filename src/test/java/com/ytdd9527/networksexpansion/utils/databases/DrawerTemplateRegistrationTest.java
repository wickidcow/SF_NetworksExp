package com.ytdd9527.networksexpansion.utils.databases;

import com.balugaq.netex.api.data.ItemContainer;
import com.balugaq.netex.api.data.StorageUnitData;
import com.balugaq.netex.api.enums.MinecraftVersion;
import com.balugaq.netex.api.enums.StorageUnitType;
import com.ytdd9527.networksexpansion.core.managers.ConfigManager;
import com.ytdd9527.networksexpansion.core.services.LocalizationService;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DriverManager;
import java.nio.file.Path;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Real DataSource registration, Bukkit object serialization and SQLite.
 * The plugin host and unrelated component matcher are isolated; serialization,
 * identity metadata and SQL remain real. Injected failures are not a live exploit.
 */
@Timeout(20)
class DrawerTemplateRegistrationTest {
    private static final NamespacedKey OWNER = new NamespacedKey("registration_test", "owner");
    private static final NamespacedKey SERIAL = new NamespacedKey("registration_test", "serial");
    @TempDir Path directory;
    private final Map<String, Object> originalGlobals = new LinkedHashMap<>();
    private QueryQueue queue;
    private DataSource source;
    private MockedStatic<StackUtils> comparison;

    @BeforeAll
    static void initializeConstants() throws Exception {
        DrawerShutdownReceiptTest.initializePluginConstants();
        try (var networks = mockStatic(Networks.class)) {
            Networks plugin = mock(Networks.class);
            ConfigManager config = mock(ConfigManager.class);
            networks.when(Networks::getInstance).thenReturn(plugin);
            networks.when(Networks::getConfigManager).thenReturn(config);
            when(plugin.getMCVersion()).thenReturn(MinecraftVersion.UNKNOWN);
            Class.forName("io.github.sefiraat.networks.utils.StackUtils");
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        MockBukkit.mock();
        for (String name : new String[] {"instance", "dataSource", "queryQueue"}) {
            originalGlobals.put(name, field(Networks.class, name).get(null));
        }
        Networks plugin = mock(Networks.class);
        YamlConfiguration config = new YamlConfiguration();
        config.set("database.recovery-journal", true);
        config.set("database.startup-backups.enabled", false);
        Logger logger = Logger.getLogger("DrawerTemplateRegistrationTest");
        logger.setLevel(Level.OFF);
        when(plugin.getName()).thenReturn("Networks");
        when(plugin.namespace()).thenReturn("networks");
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        when(plugin.getLogger()).thenReturn(logger);
        ConfigManager manager = mock(ConfigManager.class);
        when(manager.useBukkitItemComparison()).thenReturn(false);
        field(Networks.class, "configManager").set(plugin, manager);
        LocalizationService localization = mock(LocalizationService.class);
        when(localization.getString(anyString())).thenAnswer(call -> call.getArgument(0));
        field(Networks.class, "localizationService").set(plugin, localization);
        field(Networks.class, "instance").set(null, plugin);
        DataStorage.clearRuntimeCache();
        // MockBukkit does not implement matchesWithoutData; ItemStackWrapper's
        // inherited native comparison also lacks its cached metadata. Isolate
        // registration from that unrelated matcher, using real Bukkit metadata
        // on a materialized stack. Never stub registration, serialization or SQL.
        comparison = mockStatic(StackUtils.class, CALLS_REAL_METHODS);
        comparison.when(() -> StackUtils.itemsMatch(any(ItemStack.class), any(ItemStack.class)))
            .thenAnswer(call -> {
                ItemStack first = call.getArgument(0);
                ItemStack wrapped = call.getArgument(1);
                ItemStack materialized = new ItemStack(wrapped.getType());
                materialized.setItemMeta(wrapped.getItemMeta());
                return first.isSimilar(materialized);
            });
        openRuntime();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            if (queue != null) {
                queue.shutdown(5_000);
                assertFalse(queue.isWorkerRunning(), "No database worker may escape the fixture");
            }
            if (source != null) source.close();
            DataStorage.clearRuntimeCache();
        } finally {
            if (comparison != null) comparison.close();
            for (var entry : originalGlobals.entrySet()) {
                field(Networks.class, entry.getKey()).set(null, entry.getValue());
            }
            MockBukkit.unmock();
        }
    }

    @Test
    void healthyRegistrationPreservesSerializedIdentityAndQuantity() throws Exception {
        ItemStack original = token("A", 13);
        ItemStack before = original.clone();
        int id = source.getItemId(original);
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(before, payload(id));
        assertEquals(before, original);
        assertEquals("A", payload(id).getItemMeta().getPersistentDataContainer().get(OWNER, PersistentDataType.STRING));
        assertEquals(Long.valueOf(123456789L), payload(id).getItemMeta().getPersistentDataContainer().get(SERIAL, PersistentDataType.LONG));
        assertEquals(1, templateRows());
    }

    @Test
    void runtimeSerializationFailurePublishesNothing() throws Exception { assertRejectedBeforePublication(Fault.RUNTIME); }

    @Test
    void checkedSerializationFailurePublishesNothing() throws Exception { assertRejectedBeforePublication(Fault.IO); }

    @Test
    void runtimeSerializationFailureCannotConsumePhysicalDeposit() throws Exception { assertDepositNotConsumed(Fault.RUNTIME); }

    @Test
    void checkedSerializationFailureCannotConsumePhysicalDeposit() throws Exception { assertDepositNotConsumed(Fault.IO); }

    @Test
    void failedRegistrationCanRetryWithoutPhantomIdentity() throws Exception {
        int next = nextId();
        ItemStack healthy = token("A", 11);
        assertThrows(RuntimeException.class, () -> source.getItemId(new ObservedStack(healthy, Fault.RUNTIME)));
        assertEquals(next, source.getItemId(healthy));
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(1, templates().size());
        assertEquals(1, templateRows());
        assertEquals(healthy, payload(next));
    }

    @Test
    void existingTypeDoesNotSerializeOrScheduleAgain() throws Exception {
        ItemStack original = token("A", 7);
        int id = source.getItemId(original);
        assertTrue(queue.awaitDrained(5_000));
        long scheduled = queue.snapshot().scheduled();
        ObservedStack sameType = new ObservedStack(original, Fault.RUNTIME);
        assertEquals(id, source.getItemId(sameType));
        assertEquals(0, sameType.serializations.get());
        assertEquals(scheduled, queue.snapshot().scheduled(), "No per-deposit serialization or database task for known identity");
    }

    @Test
    void acceptedRegistrationOwnsSnapshotEvenBeforeWorkerRuns() throws Exception {
        ItemStack original = token("A", 17);
        ItemStack expected = original.clone();
        int id;
        try (PausedWorker paused = pauseWorker()) {
            id = source.getItemId(original);
            original.setAmount(1);
            original.editMeta(meta -> meta.getPersistentDataContainer().set(OWNER, PersistentDataType.STRING, "B"));
            paused.release.countDown();
            assertTrue(queue.awaitDrained(5_000));
        }
        assertEquals(expected, payload(id));
        assertEquals(expected, templates().get(id));
    }

    @Test
    void rejectedQueueDoesNotPublishAUsableTemplate() throws Exception {
        assertTrue(queue.shutdown(5_000));
        ItemStack original = token("A", 9);
        ItemStack before = original.clone();
        assertThrows(IllegalStateException.class, () -> source.getItemId(original));
        assertEquals(Map.of(), templates(), "An unqueued identity must not be discoverable as a completed registration");
        assertEquals(0, templateRows());
        assertEquals(before, original);
    }

    @Test
    void newTemplateIsSerializedOnceOnRegisteringThreadBeforePublication() throws Exception {
        ObservedStack observed = new ObservedStack(token("A", 5), Fault.NONE);
        int id;
        String caller = Thread.currentThread().getName();
        try (PausedWorker paused = pauseWorker()) {
            id = source.getItemId(observed);
            assertEquals(1, observed.serializations.get(), "Preparation cannot be deferred until after registration returns");
            assertEquals(List.of(caller), observed.threads);
            paused.release.countDown();
            assertTrue(queue.awaitDrained(5_000));
        }
        assertEquals(1, observed.serializations.get(), "The database worker must reuse the prepared payload");
        assertEquals(token("A", 5), payload(id));
    }

    @Test
    void differentTypedOwnerPdcCannotShareItemId() throws Exception {
        ItemStack a = token("A", 5);
        ItemStack b = token("B", 5);
        int aid = source.getItemId(a);
        int bid = source.getItemId(b);
        assertNotEquals(aid, bid);
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(a, payload(aid));
        assertEquals(b, payload(bid));
        assertEquals(2, templateRows());
    }

    @Test
    void cloneFailureRemainsBeforeAnyRegistrationSideEffect() throws Exception {
        ItemStack failing = mock(ItemStack.class);
        when(failing.clone()).thenThrow(new IllegalStateException("injected clone failure"));
        int before = nextId();
        long scheduled = queue.snapshot().scheduled();
        assertThrows(IllegalStateException.class, () -> source.getItemId(failing));
        assertEquals(before, nextId());
        assertEquals(Map.of(), templates());
        assertEquals(scheduled, queue.snapshot().scheduled());
    }

    @Test
    void faultHarnessRetainsItsSerializerAcrossTheProductionClone() {
        ObservedStack observed = new ObservedStack(token("A", 5), Fault.RUNTIME);
        ObservedStack cloned = observed.clone();
        assertNotSame(observed, cloned);
        assertEquals(observed.getItemMeta(), cloned.getItemMeta());
        assertThrows(IllegalStateException.class, cloned::serialize);
        assertEquals(1, observed.serializations.get(), "Injected callback must actually be reached");
    }

    @Test
    void cancelledTemplateWriteRetainsExactIdentityAndAmountAfterRestart() throws Exception {
        ItemStack original = token("cancelled", 13);
        int id;
        try (PausedWorker ignored = pauseWorker()) {
            id = source.getItemId(original);
            DataStorage.setStoredAmount(7, id, 13);
            DataStorage.saveAmountChange();
            assertFalse(queue.shutdown(0));
            assertFalse(queue.isWorkerRunning());
            DataStorage.checkpointPendingChangesForShutdown();
            assertEquals(0, templateRows(), "The template SQL really was cancelled");
        }
        reopenAndReplay();
        assertEquals(original, payload(id), "Recovery must use the original serialized identity");
        assertEquals(13, storedAmount(7, id));
        assertEquals(id, source.getItemId(original));
        reopenAndReplay();
        assertEquals(original, payload(id));
        assertEquals(13, storedAmount(7, id), "A second startup must not replay an extra credit");
    }

    @Test
    void failedTemplateSqlRetainsOriginalBytesForLaterRestart() throws Exception {
        sql("CREATE TRIGGER reject_template BEFORE INSERT ON ItemStack "
            + "BEGIN SELECT RAISE(ABORT, 'injected-template-write-failure'); END;");
        ItemStack original = token("sql-failure", 9);
        int id = source.getItemId(original);
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(0, templateRows(), "Real SQLite rejected the identity INSERT");
        DataStorage.setStoredAmount(7, id, 9);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(9, storedAmount(7, id));
        sql("DROP TRIGGER reject_template;");
        reopenAndReplay();
        assertEquals(original, payload(id));
        assertEquals(9, storedAmount(7, id));
    }

    @Test
    void templateJournalFailurePrecedesPhysicalDepositAndIdPublication() throws Exception {
        Files.createDirectory(directory.resolve("CargoStorageUnits.templates.tsv"));
        ItemStack original = token("journal-failure", 13);
        var items = new ConcurrentHashMap<Integer, ItemContainer>();
        Location location = new Location(MockBukkit.getMock().addSimpleWorld("journal-failure"), 1, 64, 1);
        StorageUnitData drawer = new StorageUnitData(7, mock(OfflinePlayer.class), StorageUnitType.TINY,
            true, location, items);
        int next = nextId();
        long scheduled = queue.snapshot().scheduled();
        try (var slimefun = mockStatic(SlimefunItem.class)) {
            assertThrows(IllegalStateException.class, () -> drawer.depositItemStack0(location, original, false));
        }
        assertEquals(13, original.getAmount());
        assertTrue(drawer.getStoredItemsMap().isEmpty());
        assertEquals(Map.of(), templates());
        assertEquals(next, nextId());
        assertEquals(scheduled, queue.snapshot().scheduled());
    }

    @Test
    void orphanStoredItemIdCannotBeAssignedToANewIdentity() throws Exception {
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES (7, 2000, 27);");
        reopenAndReplay();
        int id = source.getItemId(token("new", 4));
        assertTrue(id > 2000, "An unresolved old ItemID must remain reserved");
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(27, storedAmount(7, 2000), "Unknown stock remains available for administrator recovery");
        assertFalse(templates().containsKey(2000), "No identity may be guessed for the old balance");
    }

    @Test
    void orphanStoredContainerIdCannotBeAssignedToANewDrawer() throws Exception {
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES (3000, 42, 8);");
        reopenAndReplay();
        assertTrue(source.getNextContainerId() > 3000, "An unresolved container must not become someone else's drawer");
        assertEquals(8, storedAmount(3000, 42));
    }

    @Test
    void pendingAmountJournalReservesBothIdsBeforeReplay() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        DrawerRecoveryJournal.writeSnapshot(directory.resolve(DrawerRecoveryJournal.FILE_NAME),
            Map.of(4000, Map.of(5000, 12)));
        openRuntime();
        assertTrue(source.getNextContainerId() > 4000);
        int id = source.getItemId(token("new-after-journal", 2));
        assertTrue(id > 5000, "Counters must inspect recovery references before they are replayed");
        assertTrue(queue.awaitDrained(5_000));
        assertFalse(templates().containsKey(5000));
        assertEquals(12, DrawerRecoveryJournal.read(source.getRecoveryJournalFile())
            .get(new DrawerRecoveryJournal.Key(4000, 5000)));
    }

    @Test
    void conflictingTemplateReplayRefusesStartupAndPreservesBothOriginals() throws Exception {
        ItemStack intended = token("intended", 6);
        int id;
        try (PausedWorker ignored = pauseWorker()) {
            id = source.getItemId(intended);
            assertFalse(queue.shutdown(0));
            assertFalse(queue.isWorkerRunning());
        }
        Path journal = directory.resolve("CargoStorageUnits.templates.tsv");
        assertTrue(Files.isRegularFile(journal), "Accepted identity must already have a durable receipt");
        byte[] originalJournal = Files.readAllBytes(journal);
        ItemStack conflicting = token("conflicting", 6);
        insertTemplate(id, conflicting);
        source.close();
        assertThrows(SQLException.class, this::openRuntime,
            "A conflicting durable identity must block startup, never overwrite either template");
        assertEquals(conflicting, payload(id));
        assertArrayEquals(originalJournal, Files.readAllBytes(journal));
    }

    @Test
    void unresolvedTextureReceiptBlocksOrdinaryStartupBeforeAnyJournalReplay() throws Exception {
        ItemStack original = token("existing", 13);
        int existingId = source.getItemId(original);
        assertTrue(queue.awaitDrained(5_000));
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES (7," + existingId + ",13)");
        assertTrue(queue.shutdown(5_000));
        source.close();
        DataStorage.clearRuntimeCache();

        int pendingId = 5000;
        ItemStack pending = token("pending-template", 3);
        Path templateJournal = DrawerTemplateJournal.pathFor(directory);
        Path amountJournal = DrawerRecoveryJournal.pathFor(directory);
        DrawerTemplateJournal.record(templateJournal, pendingId, DataSource.getBase64String(pending));
        DrawerRecoveryJournal.writeSnapshot(amountJournal, Map.of(7, Map.of(existingId, 17)));
        byte[] templateBefore = Files.readAllBytes(templateJournal);
        byte[] amountBefore = Files.readAllBytes(amountJournal);
        Networks.getInstance().getConfig().set("database.startup-backups.enabled", true);

        Path receipt = directory.resolve(DrawerTextureReceipt.FILE_NAME);
        Path temporary = receipt.resolveSibling(receipt.getFileName() + ".tmp");
        for (Path marker : List.of(receipt, temporary)) {
            byte[] evidence = "unclassified fixture evidence".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Files.write(marker, evidence);
            SQLException failure = assertThrows(SQLException.class, DataSource::new);
            assertTrue(failure.getMessage().contains("Unresolved Networks drawer texture migration receipt"));
            assertArrayEquals(evidence, Files.readAllBytes(marker));
            assertArrayEquals(templateBefore, Files.readAllBytes(templateJournal));
            assertArrayEquals(amountBefore, Files.readAllBytes(amountJournal));
            assertFalse(Files.exists(directory.resolve("database-backups")));
            assertEquals(1, templateRows());
            assertEquals(original, payload(existingId));
            assertEquals(13, storedAmount(7, existingId));
            // Fixture-only cleanup, not a production receipt recovery path.
            Files.delete(marker);
        }

        openRuntime();
        DataStorage.replayRecoveryJournal();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(original, payload(existingId));
        assertEquals(pending, payload(pendingId));
        assertEquals(17, storedAmount(7, existingId));
        assertEquals(2, templateRows());
    }

    @Test
    void corruptPersistedTemplateRefusesStartupAndPreservesBothBalances() throws Exception {
        ItemStack original = token("healthy", 13);
        int id = source.getItemId(original);
        assertTrue(queue.awaitDrained(5_000));
        assertTrue(queue.shutdown(5_000));
        source.close();
        int corruptId = 5000;
        sql("INSERT INTO ItemStack (ItemID, Item) VALUES ('5000', 'AA==')");
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES (7," + id + ",13),(7,5000,27)");
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Could not decode Networks drawer template: " + corruptId));
        assertEquals(2, templateRows());
        assertEquals(original, payload(id));
        assertEquals(13, storedAmount(7, id));
        assertEquals(27, storedAmount(7, corruptId));
        try (Connection connection = connection(); var statement = connection.createStatement();
             var row = statement.executeQuery("SELECT Item FROM ItemStack WHERE ItemID='5000'")) {
            assertTrue(row.next());
            assertEquals("AA==", row.getString(1));
        }
        // Disposable fixture recovery using the known original, never guessed production data.
        sql("DELETE FROM ItemStack WHERE ItemID='5000'");
        ItemStack recovered = token("known-original", 4);
        insertTemplate(corruptId, recovered);
        openRuntime();
        assertEquals(recovered, payload(corruptId));
        assertEquals(27, storedAmount(7, corruptId));
        assertEquals(id, source.getItemId(original));
        assertEquals(corruptId, source.getItemId(recovered));
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(2, templateRows());
    }

    @Test
    void aliasedPersistedTemplateIdsCannotCollapseIntoOneRuntimeIdentity() throws Exception {
        ItemStack original = token("canonical", 11);
        int id = source.getItemId(original);
        assertTrue(queue.awaitDrained(5_000));
        assertTrue(queue.shutdown(5_000));
        source.close();
        String alias = "0" + id;
        ItemStack other = token("different-owner-data", 3);
        String serialized = DataSource.getBase64String(other);
        try (Connection connection = connection();
             var row = connection.prepareStatement("INSERT INTO ItemStack (ItemID,Item) VALUES (?,?)")) {
            row.setString(1, alias);
            row.setString(2, serialized);
            assertEquals(1, row.executeUpdate());
        }
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES (7,'" + id + "',11),(7,'" + alias + "',29)");
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        // Indexed-stock preflight rejects the alias before template hydration.
        assertTrue(failure.getMessage().contains("Invalid legacy Networks stock identity or amount"));
        assertEquals(2, templateRows());
        assertEquals(original, payload(id));
        assertEquals(11, storedAmount(7, id));
        try (Connection connection = connection();
             var row = connection.prepareStatement("SELECT i.Item,s.Amount FROM ItemStack i JOIN ItemStored s ON i.ItemID=s.ItemID WHERE i.ItemID=?")) {
            row.setString(1, alias);
            try (var data = row.executeQuery()) {
                assertTrue(data.next());
                assertEquals(serialized, data.getString(1));
                assertEquals(29, data.getInt(2));
                assertFalse(data.next());
            }
        }
    }

    @Test
    void unreferencedAliasedTemplateStillRefusesStartupBeforeCachePublication() throws Exception {
        ItemStack original = token("canonical", 11);
        int id = source.getItemId(original);
        assertTrue(queue.awaitDrained(5_000));
        assertTrue(queue.shutdown(5_000));
        source.close();
        String alias = "0" + id;
        String serialized = DataSource.getBase64String(token("different-owner-data", 3));
        try (Connection connection = connection();
             var row = connection.prepareStatement("INSERT INTO ItemStack (ItemID,Item) VALUES (?,?)")) {
            row.setString(1, alias);
            row.setString(2, serialized);
            assertEquals(1, row.executeUpdate());
        }
        // Keep stock canonical so startup reaches the separate template identity gate.
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES (7,'" + id + "',11)");
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Noncanonical Networks drawer template ID"));
        assertEquals(2, templateRows());
        assertEquals(original, payload(id));
        assertEquals(11, storedAmount(7, id));
        try (Connection connection = connection();
             var row = connection.prepareStatement("SELECT Item FROM ItemStack WHERE ItemID=?")) {
            row.setString(1, alias);
            try (var data = row.executeQuery()) {
                assertTrue(data.next());
                assertEquals(serialized, data.getString(1));
                assertFalse(data.next());
            }
        }
    }

    @Test
    void legacyStockFoldRejectsMalformedAmountsWithoutRewritingRows() throws Exception {
        prepareLegacyStockFold("('7','1','12junk'),('7','1','4')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid legacy Networks stock"));
        assertEquals(before, legacyStockRows());
        assertFalse(legacyStockIndexExists());
    }

    @Test
    void legacyStockFoldRejectsOverflowWithoutRewritingRows() throws Exception {
        prepareLegacyStockFold("('7','1','2147483647'),('7','1','1')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Legacy Networks stock total exceeds runtime range"));
        assertEquals(before, legacyStockRows());
        assertFalse(legacyStockIndexExists());
    }

    @Test
    void legacyStockFoldRejectsAliasedIdsWithoutRewritingRows() throws Exception {
        prepareLegacyStockFold("('7','01','4'),('7','1','7')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid legacy Networks stock"));
        assertEquals(before, legacyStockRows());
        assertFalse(legacyStockIndexExists());
    }

    @Test
    void legacyStockFoldConservesValidAmountsAndLeavesMainSentinelUntouched() throws Exception {
        prepareLegacyStockFold("('7','1','2147483640'),('7','1','7'),('8','2','0')");
        sql("CREATE TABLE Networks_ItemStored_Merged (Sentinel TEXT)");
        sql("INSERT INTO Networks_ItemStored_Merged VALUES ('keep')");
        openRuntime();
        assertEquals(List.of("7:1:2147483647", "8:2:0"), legacyStockRows());
        assertTrue(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var row = statement.executeQuery("SELECT Sentinel FROM main.Networks_ItemStored_Merged")) {
            assertTrue(row.next());
            assertEquals("keep", row.getString(1));
            assertFalse(row.next());
        }
    }

    @Test
    void legacyStockFoldCannotFireTriggerThatIncreasesBalances() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('7','1','29'),('8','2','91')");
        sql("CREATE TRIGGER alter_stock AFTER INSERT ON ItemStored BEGIN UPDATE ItemStored "
            + "SET Amount=CAST(NEW.Amount AS INTEGER)+1 WHERE rowid=NEW.rowid; END");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Legacy Networks stock triggers are unsupported"));
        assertEquals(before, legacyStockRows());
        assertFalse(legacyStockIndexExists());
    }

    @Test
    void legacyStockFoldCannotFireTriggerThatDeletesForeignRows() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('7','1','29')");
        sql("CREATE TABLE ForeignStock (Sentinel TEXT)");
        sql("INSERT INTO ForeignStock VALUES ('preserve')");
        sql("CREATE TRIGGER stock_delete AFTER DELETE ON ItemStored BEGIN DELETE FROM ForeignStock; END");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Legacy Networks stock triggers are unsupported"));
        assertEquals(before, legacyStockRows());
        assertFalse(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT Sentinel FROM ForeignStock")) {
            assertTrue(rows.next());
            assertEquals("preserve", rows.getString(1));
            assertFalse(rows.next());
        }
    }

    @Test
    void legacyStockFoldCannotCascadeDeleteForeignOwnerRows() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('8','2','91')");
        sql("CREATE UNIQUE INDEX unique_container ON ItemStored(ContainerID)");
        sql("CREATE TABLE ForeignOwner (ContainerID CHAR(8) REFERENCES ItemStored(ContainerID) ON DELETE CASCADE)");
        sql("INSERT INTO ForeignOwner VALUES ('7')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Legacy Networks stock foreign references are unsupported"));
        assertEquals(before, legacyStockRows());
        assertFalse(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT ContainerID FROM ForeignOwner")) {
            assertTrue(rows.next());
            assertEquals("7", rows.getString(1));
            assertFalse(rows.next());
        }
    }

    @Test
    void legacyStockFoldCannotDiscardUnrecognizedCustodyColumns() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('7','1','29')");
        sql("ALTER TABLE ItemStored ADD COLUMN Custody TEXT DEFAULT 'preserve'");
        sql("UPDATE ItemStored SET Custody='different-owner' WHERE Amount='29'");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Unsupported legacy Networks stock table"));
        assertEquals(before, legacyStockRows());
        assertFalse(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT Custody FROM ItemStored ORDER BY Amount")) {
            assertTrue(rows.next());
            assertEquals("preserve", rows.getString(1));
            assertTrue(rows.next());
            assertEquals("different-owner", rows.getString(1));
            assertFalse(rows.next());
        }
    }

    @Test
    void indexedStockCannotAdmitTriggerThatChangesAnotherBalance() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO ItemStored VALUES ('7','1','11'),('8','2','91')");
        sql("CREATE TRIGGER alter_stock AFTER UPDATE ON ItemStored BEGIN UPDATE ItemStored "
            + "SET Amount='99' WHERE ContainerID='8'; END");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("stock triggers are unsupported"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
    }

    @Test
    void indexedStockCannotAdmitCascadeIntoForeignOwner() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO ItemStored VALUES ('7','1','11'),('8','2','91')");
        sql("CREATE UNIQUE INDEX unique_container ON ItemStored(ContainerID)");
        sql("CREATE TABLE ForeignOwner (ContainerID CHAR(8) REFERENCES ItemStored(ContainerID) ON DELETE CASCADE)");
        sql("INSERT INTO ForeignOwner VALUES ('7')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("stock foreign references are unsupported"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT ContainerID FROM ForeignOwner")) {
            assertTrue(rows.next());
            assertEquals("7", rows.getString(1));
            assertFalse(rows.next());
        }
    }

    @Test
    void indexedStockCannotAdmitUnknownCustodyColumn() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO ItemStored VALUES ('7','1','11')");
        sql("ALTER TABLE ItemStored ADD COLUMN Custody TEXT DEFAULT 'keep'");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Unsupported legacy Networks stock table"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT Custody FROM ItemStored")) {
            assertTrue(rows.next());
            assertEquals("keep", rows.getString(1));
            assertFalse(rows.next());
        }
    }

    @Test
    void indexedStockAllowsUnrelatedSchemaAndPreservesStock() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO ItemStored VALUES ('7','1','11'),('8','2','91')");
        sql("CREATE TABLE Other (Sentinel TEXT)");
        sql("CREATE TRIGGER other_insert AFTER INSERT ON Other BEGIN SELECT 1; END");
        sql("INSERT INTO Other VALUES ('preserve')");
        List<String> before = legacyStockRows();
        openRuntime();
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT Sentinel FROM Other")) {
            assertTrue(rows.next());
            assertEquals("preserve", rows.getString(1));
            assertFalse(rows.next());
        }
    }

    @Test
    void namedNonuniqueStockIndexCannotAdmitDuplicateBalances() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('7','1','29')");
        sql("CREATE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID,ItemID)");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid Networks stock uniqueness index"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
    }

    @Test
    void namedPartialStockIndexCannotAdmitDuplicateBalances() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('7','1','29')");
        sql("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID,ItemID) WHERE Amount='99'");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid Networks stock uniqueness index"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
    }

    @Test
    void namedStockIndexOnForeignTableIsNotAStockConstraint() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('7','1','29')");
        sql("CREATE TABLE ForeignStock (ContainerID CHAR(8), ItemID CHAR(8))");
        sql("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ForeignStock(ContainerID,ItemID)");
        sql("INSERT INTO ForeignStock VALUES ('3','5')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid Networks stock uniqueness index"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT ContainerID,ItemID FROM ForeignStock")) {
            assertTrue(rows.next());
            assertEquals("3", rows.getString(1));
            assertEquals("5", rows.getString(2));
            assertFalse(rows.next());
        }
    }

    @Test
    void namedUniqueIndexOnWrongStockColumnsIsRejected() throws Exception {
        prepareLegacyStockFold("('7','1','11'),('7','1','29')");
        sql("CREATE UNIQUE INDEX idx_networks_item_stored_unique ON ItemStored(ContainerID,Amount)");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid Networks stock uniqueness index"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
    }

    @Test
    void indexedStockRejectsMalformedAmountsWithoutRewritingRows() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES ('7','1','2147483648')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid legacy Networks stock"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
    }

    @Test
    void indexedStockRejectsAliasedKeysWithoutRewritingRows() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES ('7','1','11'),('7','01','29')");
        List<String> before = legacyStockRows();
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid legacy Networks stock"));
        assertEquals(before, legacyStockRows());
        assertTrue(legacyStockIndexExists());
    }

    @Test
    void aliasedContainerIdentityCannotBeAdmitted() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO Container VALUES ('1','00000000-0000-0000-0000-000000000001',0,0,''),"
            + "('01','00000000-0000-0000-0000-000000000002',0,0,'')");
        SQLException failure = assertThrows(SQLException.class, this::openRuntime);
        assertTrue(failure.getMessage().contains("Invalid Networks container identity"));
        try (Connection connection = connection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT ContainerID, PlayerUUID FROM Container ORDER BY ContainerID")) {
            assertTrue(rows.next());
            assertEquals("01", rows.getString(1));
            assertEquals("00000000-0000-0000-0000-000000000002", rows.getString(2));
            assertTrue(rows.next());
            assertEquals("1", rows.getString(1));
            assertEquals("00000000-0000-0000-0000-000000000001", rows.getString(2));
            assertFalse(rows.next());
        }
    }

    @Test
    void indexedCanonicalOrphanStockRemainsReservedAndUnchanged() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES ('3000','2000','2147483647')");
        List<String> before = legacyStockRows();
        openRuntime();
        assertEquals(before, legacyStockRows());
        assertTrue(source.getNextContainerId() > 3000);
        assertTrue(source.getItemId(new ItemStack(Material.STONE)) > 2000);
        assertTrue(legacyStockIndexExists());
    }

    @Test
    void unresolvedStockPreventsPartialDrawerPublicationAndPreservesRows() throws Exception {
        int known = source.getItemId(token("known", 1));
        assertTrue(queue.awaitDrained(5_000));
        sql("INSERT INTO Container VALUES ('7','00000000-0000-0000-0000-000000000001',0,0,'')");
        sql("INSERT INTO ItemStored VALUES ('7','" + known + "','13'),('7','2000','29')");
        List<String> before = legacyStockRows();
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> source.getStorageData(7));
        assertInstanceOf(SQLException.class, failure.getCause());
        assertEquals(before, legacyStockRows());
        DataStorage.requestStorageData(7);
        assertTrue(queue.awaitDrained(5_000));
        assertFalse(DataStorage.isContainerLoaded(7));
        assertTrue(DataStorage.getCachedStorageData(7).isEmpty());
        assertEquals(0, DataStorage.getLoadingContainerCount());
        assertEquals(before, legacyStockRows());
    }

    @Test
    void completeDrawerLookupConservesMaximumAndOtherOwners() throws Exception {
        int known = source.getItemId(token("known", 1));
        assertTrue(queue.awaitDrained(5_000));
        sql("INSERT INTO Container VALUES ('7','00000000-0000-0000-0000-000000000001',0,0,''),"
            + "('8','00000000-0000-0000-0000-000000000002',0,0,'')");
        sql("INSERT INTO ItemStored VALUES ('7','" + known + "','2147483647'),('8','" + known + "','91')");
        List<String> before = legacyStockRows();
        try (var slimefun = mockStatic(SlimefunItem.class)) {
            StorageUnitData first = source.getStorageData(7);
            StorageUnitData second = source.getStorageData(8);
            assertNotNull(first);
            assertNotNull(second);
            assertEquals(2147483647, first.getStoredItemsMap().get(known).getAmount());
            assertEquals(91, second.getStoredItemsMap().get(known).getAmount());
            assertEquals(UUID.fromString("00000000-0000-0000-0000-000000000001"), first.getOwner().getUniqueId());
            assertEquals(UUID.fromString("00000000-0000-0000-0000-000000000002"), second.getOwner().getUniqueId());
        }
        assertNull(source.getStorageData(9));
        assertEquals(before, legacyStockRows());
    }

    @Test
    void malformedRuntimeStockAndSqlFailureAreNotEmptySuccessfulLookups() throws Exception {
        int known = source.getItemId(token("known", 1));
        assertTrue(queue.awaitDrained(5_000));
        sql("INSERT INTO Container VALUES ('7','00000000-0000-0000-0000-000000000001',0,0,'')");
        sql("INSERT INTO ItemStored VALUES ('7','" + known + "','2147483648')");
        List<String> before = legacyStockRows();
        assertThrows(IllegalStateException.class, () -> source.getStorageData(7));
        assertEquals(before, legacyStockRows());
        // Deliberately destroy only this disposable fixture's table to reproduce a read failure.
        sql("DROP TABLE ItemStored");
        assertThrows(IllegalStateException.class, () -> source.getStorageData(7));
        sql("DROP TABLE Container");
        assertThrows(IllegalStateException.class, () -> source.getStorageData(7));
    }

    @Test
    void duplicatePlacedLocationsDoNotSelectAnArbitraryOwnerOrPublishStock() throws Exception {
        int known = source.getItemId(token("known", 1));
        assertTrue(queue.awaitDrained(5_000));
        Location location = new Location(MockBukkit.getMock().addSimpleWorld("duplicate-drawer"), 3, 64, -7);
        String key = DataStorage.formatLocation(location);
        sql("INSERT INTO Container VALUES ('7','00000000-0000-0000-0000-000000000001',0,1,'" + key + "'),"
            + "('8','00000000-0000-0000-0000-000000000002',12,1,'" + key + "')");
        sql("INSERT INTO ItemStored VALUES ('7','" + known + "','13'),('8','" + known + "','29')");
        List<String> before = legacyStockRows();
        assertThrows(IllegalStateException.class, () -> source.getIdFromLocation(location));
        assertThrows(IllegalStateException.class, () -> source.getStorageData(7));
        assertThrows(IllegalStateException.class, () -> source.getStorageData(8));
        assertEquals(before, legacyStockRows());
        // Only the fixture operator resolves the ambiguity; the read path never writes.
        sql("UPDATE Container SET IsPlaced=0 WHERE ContainerID='8'");
        assertEquals(7, source.getIdFromLocation(location));
        try (var slimefun = mockStatic(SlimefunItem.class)) {
            StorageUnitData first = source.getStorageData(7);
            assertNotNull(first);
            assertEquals(13, first.getStoredItemsMap().get(known).getAmount());
            assertEquals(UUID.fromString("00000000-0000-0000-0000-000000000001"), first.getOwner().getUniqueId());
            StorageUnitData second = source.getStorageData(8);
            assertNotNull(second);
            assertEquals(29, second.getStoredItemsMap().get(known).getAmount());
        }
        assertEquals(before, legacyStockRows());
    }

    @Test
    void invalidDrawerHeaderIsNotCoercedToAnotherTierOrOwner() throws Exception {
        String owner = "00000000-0000-0000-0000-000000000001";
        sql("INSERT INTO Container VALUES ('7','" + owner + "',0,0,'')");
        for (String change : List.of("SizeType=-1", "SizeType=13", "SizeType=2147483648",
            "SizeType=1.5", "SizeType='invalid'", "IsPlaced=2", "IsPlaced=-1",
            "IsPlaced=0.5", "PlayerUUID='0-0-0-0-1'", "PlayerUUID='invalid'")) {
            sql("UPDATE Container SET SizeType=0, IsPlaced=0, PlayerUUID='" + owner + "' WHERE ContainerID='7'");
            sql("UPDATE Container SET " + change + " WHERE ContainerID='7'");
            assertThrows(IllegalStateException.class, () -> source.getStorageData(7), change);
        }
        sql("UPDATE Container SET SizeType=12, IsPlaced=0, PlayerUUID='" + owner + "' WHERE ContainerID='7'");
        StorageUnitData valid = source.getStorageData(7);
        assertNotNull(valid);
        assertEquals(StorageUnitType.END_GAME_MAX, valid.getSizeType());
        assertEquals(UUID.fromString(owner), valid.getOwner().getUniqueId());
    }

    @Test
    void placedDrawerWithUnavailableWorldDoesNotPublishEmptyLocation() throws Exception {
        sql("INSERT INTO Container VALUES ('7','00000000-0000-0000-0000-000000000001',0,1,"
            + "'00000000-0000-0000-0000-000000000099;3;64;-7')");
        assertThrows(IllegalStateException.class, () -> source.getStorageData(7));
        DataStorage.requestStorageData(7);
        assertTrue(queue.awaitDrained(5_000));
        assertFalse(DataStorage.isContainerLoaded(7));
        assertTrue(DataStorage.getCachedStorageData(7).isEmpty());
        assertEquals(0, DataStorage.getLoadingContainerCount());
    }

    private void prepareLegacyStockFold(String values) throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("DROP INDEX idx_networks_item_stored_unique");
        sql("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES " + values);
    }

    private List<String> legacyStockRows() throws Exception {
        List<String> rows = new ArrayList<>();
        try (Connection connection = connection(); var statement = connection.createStatement();
             var data = statement.executeQuery("SELECT ContainerID, ItemID, Amount FROM ItemStored "
                 + "ORDER BY ContainerID, ItemID, Amount")) {
            while (data.next()) {
                rows.add(data.getString(1) + ":" + data.getString(2) + ":" + data.getString(3));
            }
        }
        return rows;
    }

    private boolean legacyStockIndexExists() throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement();
             var data = statement.executeQuery("SELECT 1 FROM sqlite_master "
                 + "WHERE name = 'idx_networks_item_stored_unique'")) {
            return data.next();
        }
    }

    @Test
    void unadmittedDatabaseStartupRefusesBeforeCreatingAnyDirectory() throws Exception {
        Networks plugin = Networks.getInstance();
        DrawerDoctorLifecycle original = plugin.getDrawerDoctorLifecycle();
        DrawerDoctorLifecycle lifecycle = new DrawerDoctorLifecycle();
        Path untouched = directory.resolve("unadmitted-startup");
        when(plugin.getDataFolder()).thenReturn(untouched.toFile());
        when(plugin.getDrawerDoctorLifecycle()).thenReturn(lifecycle);
        try {
            assertAdmissionRefusedWithoutCreatingDirectory(untouched);
            lifecycle.checkpointClear();
            assertAdmissionRefusedWithoutCreatingDirectory(untouched);
            lifecycle.beginDatabaseStartup();
            lifecycle.admitGameplay();
            assertAdmissionRefusedWithoutCreatingDirectory(untouched);
            lifecycle.revoke();
            assertAdmissionRefusedWithoutCreatingDirectory(untouched);
            assertTrue(source.isOpen(), "Refusals must not close the existing fixture connection");
        } finally {
            when(plugin.getDataFolder()).thenReturn(directory.toFile());
            when(plugin.getDrawerDoctorLifecycle()).thenReturn(original);
        }
    }

    private void assertAdmissionRefusedWithoutCreatingDirectory(Path untouched) {
        IllegalStateException failure = assertThrows(IllegalStateException.class, DataSource::new);
        assertTrue(failure.getMessage().contains("Networks drawer admission refused"));
        assertFalse(Files.exists(untouched), "No filesystem work is allowed before admission");
    }

    @Test
    void verifiedHandoffKeepsSameLeaseThroughRealDatabaseHydration() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        Path db = directory.toRealPath().resolve("CargoStorageUnits.db");
        var lifecycle = new DrawerDoctorLifecycle();
        lifecycle.beginMaintenance();
        when(Networks.getInstance().getDrawerDoctorLifecycle()).thenReturn(lifecycle);
        var lease = DrawerDatabaseLease.acquire(db.getParent());
        // Before transfer the fixture owns the lease; after transfer only
        // DataSource may close it, including when a later assertion fails.
        boolean transferred = false;
        try (var handoff = DrawerTextureHydrationHandoff.afterRetirement(lifecycle, lease, db,
                 DrawerDatabasePath.capture(db), () -> true)) {
            assertThrows(IllegalStateException.class, DataSource::new,
                "Ordinary startup cannot hydrate during verified handoff");
            queue = new QueryQueue();
            field(Networks.class, "queryQueue").set(null, queue);
            source = new DataSource(handoff);
            transferred = true;
            field(Networks.class, "dataSource").set(null, source);
            queue.startThread();
            assertTrue(queue.awaitDrained(5_000));
            assertEquals(DrawerDoctorLifecycle.State.DATABASE_STARTING, lifecycle.state());
            assertThrows(java.io.IOException.class, () -> handoff.claim(lifecycle, db.getParent()));
            handoff.close();
            assertTrue(lease.owns(db.getParent()), "Claimed handoff must not close the runtime lease");
            assertThrows(java.io.IOException.class, () -> DrawerDatabaseLease.acquire(db.getParent()));
            assertTrue(source.isOpen());
            assertTrue(queue.shutdown(5_000));
            source.close();
            assertFalse(lease.owns(db.getParent()));
            try (var newOwner = DrawerDatabaseLease.acquire(db.getParent())) {
                assertTrue(newOwner.owns(db.getParent()));
            }
        } finally {
            if (!transferred) lease.close();
        }
    }

    @Test
    void secondRuntimeCannotAcquireDrawerOwnerOrCreateBackup() throws Exception {
        assertTrue(source.isOpen());
        Networks.getInstance().getConfig().set("database.startup-backups.enabled", true);
        SQLException failure = assertThrows(SQLException.class, DataSource::new);
        assertTrue(failure.getMessage().contains("exclusive Networks drawer database ownership"));
        assertTrue(source.isOpen(), "A refused second startup must not retire the original connection");
        assertFalse(Files.exists(directory.resolve("database-backups")));
        assertTrue(queue.shutdown(5_000));
        source.close();
        assertFalse(source.isOpen());
        Networks.getInstance().getConfig().set("database.startup-backups.enabled", false);
        openRuntime();
        assertTrue(source.isOpen());
        assertTrue(Files.isRegularFile(directory.resolve(DrawerDatabaseLease.FILE_NAME)),
            "The permanent owner lock must not be unlinked during shutdown");
    }

    @Test
    void uncertainJdbcCloseRetainsExclusiveOwner() throws Exception {
        assertTrue(queue.shutdown(5_000));
        Field connectionField = field(DataSource.class, "connection");
        Connection actual = (Connection) connectionField.get(source);
        Connection uncertain = mock(Connection.class);
        doThrow(new SQLException("injected close failure")).when(uncertain).close();
        connectionField.set(source, uncertain);
        try {
            source.close();
            assertSame(uncertain, connectionField.get(source));
            SQLException failure = assertThrows(SQLException.class, DataSource::new);
            assertTrue(failure.getMessage().contains("exclusive Networks drawer database ownership"));
            assertFalse(actual.isClosed(), "Fixture's real database connection must still be open");
        } finally {
            connectionField.set(source, actual);
        }
        source.close();
        assertFalse(source.isOpen());
        openRuntime();
        assertTrue(source.isOpen());
    }

    @Test
    void startupBackupIncludesPendingTemplateAndAmountRecoveryFiles() throws Exception {
        try (PausedWorker ignored = pauseWorker()) {
            int id = source.getItemId(token("backup", 5));
            DrawerRecoveryJournal.writeSnapshot(source.getRecoveryJournalFile(), Map.of(7, Map.of(id, 5)));
            Path backup = DatabaseBackupManager.createStartupBackup(directory, 2,
                Logger.getLogger("drawer-backup-test"));
            assertNotNull(backup);
            Path templates = directory.resolve("CargoStorageUnits.templates.tsv");
            assertTrue(Files.isRegularFile(backup.resolve(templates.getFileName())));
            assertArrayEquals(Files.readAllBytes(templates), Files.readAllBytes(backup.resolve(templates.getFileName())));
            assertArrayEquals(Files.readAllBytes(source.getRecoveryJournalFile()),
                Files.readAllBytes(backup.resolve(DrawerRecoveryJournal.FILE_NAME)));
        }
    }

    private void openRuntime() throws Exception {
        DrawerShutdownReceiptTest.beginFixtureDatabaseStartup();
        queue = new QueryQueue();
        field(Networks.class, "queryQueue").set(null, queue);
        source = new DataSource();
        field(Networks.class, "dataSource").set(null, source);
        queue.startThread();
        assertTrue(queue.awaitDrained(5_000));
    }

    private void reopenAndReplay() throws Exception {
        if (queue.isWorkerRunning()) assertTrue(queue.shutdown(5_000));
        source.close();
        DataStorage.clearRuntimeCache();
        openRuntime();
        DataStorage.replayRecoveryJournal();
        assertTrue(queue.awaitDrained(5_000));
    }

    private int storedAmount(int container, int item) throws Exception {
        try (Connection connection = connection();
             var statement = connection.prepareStatement("SELECT Amount FROM ItemStored WHERE ContainerID = ? AND ItemID = ?")) {
            statement.setInt(1, container);
            statement.setInt(2, item);
            try (var result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getInt(1);
            }
        }
    }

    private void insertTemplate(int id, ItemStack item) throws Exception {
        try (Connection connection = connection();
             var statement = connection.prepareStatement("INSERT INTO ItemStack (ItemID, Item) VALUES (?, ?)")) {
            statement.setInt(1, id);
            statement.setString(2, DataSource.getBase64String(item));
            statement.executeUpdate();
        }
    }

    private void sql(String sql) throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertRejectedBeforePublication(Fault fault) throws Exception {
        ObservedStack input = new ObservedStack(token("A", 13), fault);
        int before = nextId();
        long scheduled = queue.snapshot().scheduled();
        RuntimeException failure = null;
        try { source.getItemId(input); } catch (RuntimeException expected) { failure = expected; }
        RuntimeException observedFailure = failure;
        assertAll(
            () -> assertNotNull(observedFailure, "Serialization failure must be visible before a caller can credit stock"),
            () -> assertEquals(1, input.serializations.get(), "The serializer fault must have been reached"),
            () -> assertEquals(before, nextId()),
            () -> assertEquals(Map.of(), templates()),
            () -> assertEquals(scheduled, queue.snapshot().scheduled()),
            () -> assertEquals(13, input.getAmount()));
    }

    private void assertDepositNotConsumed(Fault fault) throws Exception {
        ObservedStack input = new ObservedStack(token("A", 13), fault);
        var items = new ConcurrentHashMap<Integer, ItemContainer>();
        Location location = new Location(MockBukkit.getMock().addSimpleWorld("registration"), 1, 64, 1);
        StorageUnitData drawer = new StorageUnitData(7, mock(OfflinePlayer.class), StorageUnitType.TINY,
            true, location, items);
        RuntimeException failure = null;
        try (var slimefun = mockStatic(SlimefunItem.class)) {
            try { drawer.depositItemStack0(location, input, false); }
            catch (RuntimeException expected) { failure = expected; }
        }
        RuntimeException observedFailure = failure;
        assertAll(
            () -> assertNotNull(observedFailure),
            () -> assertEquals(1, input.serializations.get(), "The serializer fault must have been reached"),
            () -> assertEquals(13, input.getAmount(), "Physical input must remain with its original owner"),
            () -> assertTrue(drawer.getStoredItemsMap().isEmpty(), "No orphan balance may be accepted"),
            () -> assertEquals(Map.of(), templates()));
    }

    private ItemStack payload(int id) throws Exception {
        try (Connection connection = connection();
             var statement = connection.prepareStatement("SELECT Item FROM ItemStack WHERE ItemID = ?")) {
            statement.setInt(1, id);
            try (var result = statement.executeQuery()) {
                assertTrue(result.next(), "The exact registered identity must reach SQLite");
                return DataSource.getItemStack(result.getString(1));
            }
        }
    }

    private int templateRows() throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT COUNT(*) FROM ItemStack")) {
            assertTrue(result.next());
            return result.getInt(1);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<Integer, ItemStack> templates() throws Exception {
        return (Map<Integer, ItemStack>) field(DataSource.class, "itemMap").get(source);
    }

    private int nextId() throws Exception { return field(DataSource.class, "nextItemId").getInt(source); }

    private Connection connection() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("CargoStorageUnits.db"));
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static ItemStack token(String owner, int amount) {
        ItemStack item = new ItemStack(Material.DIAMOND, amount);
        item.editMeta(meta -> {
            meta.displayName(Component.text("registration-" + owner));
            meta.lore(List.of(Component.text("preserve lore")));
            meta.getPersistentDataContainer().set(OWNER, PersistentDataType.STRING, owner);
            meta.getPersistentDataContainer().set(SERIAL, PersistentDataType.LONG, 123456789L);
        });
        return item;
    }

    private PausedWorker pauseWorker() throws Exception {
        PausedWorker paused = new PausedWorker();
        queue.scheduleQuery(() -> {
            paused.entered.countDown();
            try { paused.release.await(); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            return false;
        });
        assertTrue(paused.entered.await(5, TimeUnit.SECONDS));
        return paused;
    }

    private enum Fault { NONE, RUNTIME, IO }

    @DelegateDeserialization(ItemStack.class)
    public static final class ObservedStack extends ItemStack {
        private final Fault fault;
        final AtomicInteger serializations;
        final List<String> threads;
        ObservedStack(ItemStack item, Fault fault) {
            this(item, fault, new AtomicInteger(), Collections.synchronizedList(new ArrayList<>()));
        }
        private ObservedStack(ItemStack item, Fault fault, AtomicInteger serializations, List<String> threads) {
            super(item);
            this.fault = fault;
            this.serializations = serializations;
            this.threads = threads;
        }
        @Override
        public ObservedStack clone() {
            // Paper delegates clone() to the underlying stack, discarding arbitrary
            // subclasses. Retain only this explicit fault injection across that copy.
            return new ObservedStack(super.clone(), fault, serializations, threads);
        }
        @Override
        public Map<String, Object> serialize() {
            serializations.incrementAndGet();
            threads.add(Thread.currentThread().getName());
            if (fault == Fault.RUNTIME) throw new IllegalStateException("injected template serialization failure");
            Map<String, Object> values = new LinkedHashMap<>(super.serialize());
            if (fault == Fault.IO) values.put("injected-nonserializable-payload", new Object());
            return values;
        }
    }

    private static final class PausedWorker implements AutoCloseable {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        @Override public void close() { release.countDown(); }
    }
}


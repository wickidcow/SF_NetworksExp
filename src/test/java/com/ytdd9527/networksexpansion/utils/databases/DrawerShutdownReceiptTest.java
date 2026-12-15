package com.ytdd9527.networksexpansion.utils.databases;

import com.balugaq.netex.api.enums.MinecraftVersion;
import com.ytdd9527.networksexpansion.core.managers.ConfigManager;
import com.ytdd9527.networksexpansion.core.services.LocalizationService;
import io.github.sefiraat.networks.managers.SupportedPluginManager;
import io.github.sefiraat.networks.Networks;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** Production cache/queue/journal/JDBC integration; only the Bukkit plugin host is mocked.
 * Synthetic existing IDs isolate amount persistence; this is not item-template or gameplay acceptance.
 */
@Timeout(20)
class DrawerShutdownReceiptTest {
    @TempDir
    Path directory;

    private final Map<String, Object> originalGlobals = new LinkedHashMap<>();
    private QueryQueue queue;
    private DataSource source;
    private YamlConfiguration config;

    @BeforeAll
    static void initializePluginConstants() throws Exception {
        // Match the existing discovery fixture: Paper keys use Plugin.namespace().
        // Initialize on this thread while bootstrap-only static collaborators are visible.
        try (var networks = mockStatic(Networks.class);
             var integrations = mockStatic(SupportedPluginManager.class)) {
            Networks plugin = mock(Networks.class);
            ConfigManager config = mock(ConfigManager.class);
            SupportedPluginManager supported = mock(SupportedPluginManager.class);
            networks.when(Networks::getConfigManager).thenReturn(config);
            networks.when(Networks::getInstance).thenReturn(plugin);
            networks.when(Networks::getSupportedPluginManager).thenReturn(supported);
            integrations.when(SupportedPluginManager::getInstance).thenReturn(supported);
            when(plugin.getName()).thenReturn("Networks");
            when(plugin.namespace()).thenReturn("networks");
            when(plugin.getMCVersion()).thenReturn(MinecraftVersion.UNKNOWN);
            Class.forName("io.github.sefiraat.networks.network.NetworkRoot");
            Class.forName("io.github.sefiraat.networks.slimefun.network.NetworkDirectional");
            Class.forName("com.ytdd9527.networksexpansion.implementation.machines.unit.NetworksDrawer");
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        MockBukkit.mock();
        for (String name : new String[] {"instance", "dataSource", "queryQueue"}) {
            originalGlobals.put(name, field(name).get(null));
        }
        Networks plugin = mock(Networks.class);
        config = new YamlConfiguration();
        config.set("database.recovery-journal", true);
        config.set("database.startup-backups.enabled", false);
        Logger logger = Logger.getLogger("DrawerShutdownReceiptTest");
        logger.setLevel(Level.OFF);
        when(plugin.getName()).thenReturn("Networks");
        when(plugin.namespace()).thenReturn("networks");
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        when(plugin.getLogger()).thenReturn(logger);
        LocalizationService localization = mock(LocalizationService.class);
        when(localization.getString(anyString())).thenAnswer(call -> call.getArgument(0));
        field("localizationService").set(plugin, localization);
        field("instance").set(null, plugin);
        DataStorage.clearRuntimeCache();
        openRuntime();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            if (queue != null) {
                queue.shutdown(5_000);
                assertFalse(queue.isWorkerRunning(), "A test must not leak the production worker");
            }
            if (source != null) source.close();
            DataStorage.clearRuntimeCache();
        } finally {
            for (var entry : originalGlobals.entrySet()) field(entry.getKey()).set(null, entry.getValue());
            MockBukkit.unmock();
        }
    }

    @Test
    void ordinaryPublicConstructorWithoutStartupPermitRefusesBeforeFilesystem() throws Exception {
        Path absent = directory.resolve("unapproved-startup");
        Networks previous = Networks.getInstance();
        Networks unapproved = mock(Networks.class);
        when(unapproved.getDataFolder()).thenReturn(absent.toFile());
        field("instance").set(null, unapproved);
        try {
            java.sql.SQLException failure = assertThrows(java.sql.SQLException.class, DataSource::new);
            assertTrue(failure.getMessage().contains("ordinary database startup permit"));
            org.mockito.Mockito.verify(unapproved, org.mockito.Mockito.never()).getDataFolder();
            assertFalse(Files.exists(absent));
            assertTrue(source.isOpen(), "A rejected constructor cannot close the original owner");
        } finally {
            field("instance").set(null, previous);
        }
    }

    @Test
    void unstartedSaveKeepsDetachedAbsoluteAmountAfterRestart() throws Exception {
        seed(3, 10);
        try (PausedWorker ignored = pauseWorker()) {
            DataStorage.setStoredAmount(7, 3, 7);
            DataStorage.saveAmountChange();
            assertEquals(0, DataStorage.getPendingAmountChangeCount(), "The save owns the detached map");
            cancelAndCheckpoint();
            assertEquals(1, queue.snapshot().cancelled());
            assertEquals(Map.of("7:3", 10), rows(), "Cancelled SQL must not execute");
        }
        reopenAndReplay();
        assertEquals(Map.of("7:3", 7), rows(), "Cancelled receipt must survive a closed/reopened SQLite file");
    }

    @Test
    void cancelledDeleteRemainsTombstoneAfterRestart() throws Exception {
        seed(3, 10);
        try (PausedWorker ignored = pauseWorker()) {
            DataStorage.deleteStoredItem(7, 3);
            DataStorage.saveAmountChange();
            cancelAndCheckpoint();
            assertEquals(2, queue.snapshot().cancelled(), "Direct DELETE and save were both unstarted");
        }
        reopenAndReplay();
        assertEquals(Map.of(), rows(), "An old balance must not reappear after the final withdrawal");
    }

    @Test
    void newerPendingWinsWithoutDiscardingOtherDetachedKeys() throws Exception {
        seed(3, 10);
        seed(4, 9);
        try (PausedWorker ignored = pauseWorker()) {
            DataStorage.setStoredAmount(7, 3, 7);
            DataStorage.setStoredAmount(7, 4, 5);
            DataStorage.saveAmountChange();
            DataStorage.setStoredAmount(7, 3, 2);
            cancelAndCheckpoint();
        }
        reopenAndReplay();
        assertEquals(Map.of("7:3", 2, "7:4", 5), rows(), "Newer intent wins per key, not per whole snapshot");
    }

    @Test
    void cancelledDeleteAndReinsertRetainsNewAbsoluteAmount() throws Exception {
        seed(3, 10);
        try (PausedWorker ignored = pauseWorker()) {
            DataStorage.deleteStoredItem(7, 3);
            DataStorage.addStoredItem(7, 3, 4);
            DataStorage.saveAmountChange();
            cancelAndCheckpoint();
            assertEquals(3, queue.snapshot().cancelled());
        }
        reopenAndReplay();
        assertEquals(Map.of("7:3", 4), rows(), "Reinsert recovery is absolute, not old amount plus new amount");
    }

    @Test
    void retainedZeroSurvivesOrdinarySaveAndRestartWithoutLoadedLockCache() throws Exception {
        seed(3, 10);
        seed(4, 9);
        DataStorage.setStoredAmount(7, 3, 0);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(Map.of("7:3", 0, "7:4", 9), rows(),
            "An explicit zero amount retains the item reservation even without a loaded drawer");
        assertFalse(Files.exists(source.getRecoveryJournalFile()));
        reopenAndReplay();
        assertEquals(Map.of("7:3", 0, "7:4", 9), rows());
        DataStorage.deleteStoredItem(7, 3);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        reopenAndReplay();
        assertEquals(Map.of("7:4", 9), rows(), "An explicit deletion still removes the zero reservation");
    }

    @Test
    void cancelledZeroAndDeletionReplayWithDistinctSignedIntent() throws Exception {
        seed(3, 10);
        seed(4, 9);
        seed(5, 11);
        try (PausedWorker ignored = pauseWorker()) {
            DataStorage.setStoredAmount(7, 3, 0);
            DataStorage.deleteStoredItem(7, 4);
            DataStorage.saveAmountChange();
            cancelAndCheckpoint();
            assertEquals(Map.of("7:3", 10, "7:4", 9, "7:5", 11), rows(),
                "Cancelled SQL leaves all original balances intact");
            assertEquals(Map.of(new DrawerRecoveryJournal.Key(7, 3), 0,
                new DrawerRecoveryJournal.Key(7, 4), -1),
                DrawerRecoveryJournal.read(source.getRecoveryJournalFile()));
        }
        reopenAndReplay();
        assertEquals(Map.of("7:3", 0, "7:5", 11), rows(),
            "Startup replay must retain zero, delete only the tombstone, and preserve unrelated stock");
    }

    @Test
    void zeroUpsertFailureRollsBackBatchAndRetainsSignedReceipt() throws Exception {
        seed(3, 10);
        seed(4, 9);
        seed(5, 11);
        sql("CREATE TRIGGER reject_test_zero BEFORE UPDATE ON ItemStored "
            + "WHEN NEW.ItemID = '3' AND NEW.Amount = '0' "
            + "BEGIN SELECT RAISE(ABORT, 'injected-zero-failure'); END;");
        DataStorage.setStoredAmount(7, 3, 0);
        // Exercise the buffered tombstone in the same SQL batch, without a separate direct DELETE.
        DataStorage.setStoredAmount(7, 4, -1);
        DataStorage.setStoredAmount(7, 5, 12);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals("save-failed", DataStorage.getLastSaveStatus());
        assertEquals(Map.of("7:3", 10, "7:4", 9, "7:5", 11), rows());
        assertEquals(Map.of(new DrawerRecoveryJournal.Key(7, 3), 0,
            new DrawerRecoveryJournal.Key(7, 4), -1,
            new DrawerRecoveryJournal.Key(7, 5), 12),
            DrawerRecoveryJournal.read(source.getRecoveryJournalFile()));
        sql("DROP TRIGGER reject_test_zero;");
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(Map.of("7:3", 0, "7:5", 12), rows());
        reopenAndReplay();
        assertEquals(Map.of("7:3", 0, "7:5", 12), rows());
    }

    @Test
    void failedStartupReplayCannotAdmitGameplayAndRetainsReceipt() throws Exception {
        seed(3, 10);
        seed(4, 9);
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 7, 4, -1)));
        Map<DrawerRecoveryJournal.Key, Integer> before = DrawerRecoveryJournal.read(journal);
        sql("CREATE TRIGGER reject_startup_replay BEFORE UPDATE ON ItemStored "
            + "WHEN NEW.ItemID = '3' BEGIN SELECT RAISE(ABORT, 'startup-replay-failure'); END;");
        DataStorage.replayRecoveryJournal();
        assertThrows(IllegalStateException.class, () -> DataStorage.requireStartupRecoveryComplete(5_000));
        assertEquals("recovery-failed", DataStorage.getLastSaveStatus());
        assertEquals(Map.of("7:3", 10, "7:4", 9), rows());
        assertEquals(before, DrawerRecoveryJournal.read(journal));
        sql("DROP TRIGGER reject_startup_replay;");
        reopenAndReplay();
        assertEquals(Map.of("7:3", 7), rows());
    }

    @Test
    void startupReplayRefusesSilentUpdateAndDeleteFailures() throws Exception {
        seed(3, 10);
        seed(4, 9);
        seed(9, 6);
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 0, 4, -1, 5, 8)));
        byte[] before = Files.readAllBytes(journal);
        sql("CREATE TRIGGER ignore_test_update BEFORE UPDATE ON ItemStored "
            + "WHEN NEW.ItemID = '3' BEGIN SELECT RAISE(IGNORE); END;");
        DataStorage.replayRecoveryJournal();
        assertThrows(IllegalStateException.class, () -> DataStorage.requireStartupRecoveryComplete(5_000));
        assertEquals(Map.of("7:3", 10, "7:4", 9, "7:9", 6), rows());
        assertArrayEquals(before, Files.readAllBytes(journal));
        sql("DROP TRIGGER ignore_test_update;");
        sql("CREATE TRIGGER ignore_test_delete BEFORE DELETE ON ItemStored "
            + "WHEN OLD.ItemID = '4' BEGIN SELECT RAISE(IGNORE); END;");
        DataStorage.replayRecoveryJournal();
        assertThrows(IllegalStateException.class, () -> DataStorage.requireStartupRecoveryComplete(5_000));
        assertEquals(Map.of("7:3", 10, "7:4", 9, "7:9", 6), rows());
        assertArrayEquals(before, Files.readAllBytes(journal));
        sql("DROP TRIGGER ignore_test_delete;");
        reopenAndReplay();
        assertEquals(Map.of("7:3", 0, "7:5", 8, "7:9", 6), rows());
    }

    @Test
    void changedStartupReceiptBeforeQueuedReplayIsPreservedWithoutSqlChanges() throws Exception {
        seed(3, 10);
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 7)));
        try (PausedWorker paused = pauseWorker()) {
            DataStorage.replayRecoveryJournal();
            DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 2)));
            byte[] changed = Files.readAllBytes(journal);
            paused.release.countDown();
            assertThrows(IllegalStateException.class, () -> DataStorage.requireStartupRecoveryComplete(5_000));
            assertEquals(Map.of("7:3", 10), rows());
            assertArrayEquals(changed, Files.readAllBytes(journal));
        }
        reopenAndReplay();
        assertEquals(Map.of("7:3", 2), rows());
    }

    @Test
    void startupAdmissionRechecksReceiptAfterEarlierEmptyResult() throws Exception {
        seed(3, 10);
        DataStorage.replayRecoveryJournal();
        assertEquals("recovery-empty", DataStorage.getLastSaveStatus());
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 7)));
        byte[] before = Files.readAllBytes(journal);
        assertThrows(IllegalStateException.class, () -> DataStorage.requireStartupRecoveryComplete(5_000));
        assertEquals(Map.of("7:3", 10), rows());
        assertArrayEquals(before, Files.readAllBytes(journal));
        reopenAndReplay();
        assertEquals(Map.of("7:3", 7), rows());
    }

    @Test
    void startupRetirementRefusesChangedOrAmbiguousReceipt() throws Exception {
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 2)));
        byte[] before = Files.readAllBytes(journal);
        assertThrows(java.io.IOException.class,
            () -> DrawerRecoveryJournal.retireStartupReplay(journal, Map.of(7, Map.of(3, 7))));
        assertArrayEquals(before, Files.readAllBytes(journal));
        Path temporary = journal.resolveSibling(journal.getFileName() + ".tmp");
        Files.writeString(temporary, "ambiguous");
        assertThrows(java.io.IOException.class,
            () -> DrawerRecoveryJournal.retireStartupReplay(journal, Map.of(7, Map.of(3, 2))));
        assertArrayEquals(before, Files.readAllBytes(journal));
        assertEquals("ambiguous", Files.readString(temporary));
    }

    @Test
    void startupAdmissionRefusesQueueRejection() throws Exception {
        seed(3, 10);
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 7)));
        assertTrue(queue.shutdown(5_000));
        DataStorage.replayRecoveryJournal();
        assertThrows(IllegalStateException.class, () -> DataStorage.requireStartupRecoveryComplete(5_000));
        assertEquals(Map.of("7:3", 10), rows());
        assertEquals(Map.of(new DrawerRecoveryJournal.Key(7, 3), 7), DrawerRecoveryJournal.read(journal));
        reopenAndReplay();
        assertEquals(Map.of("7:3", 7), rows());
    }

    @Test
    void startupAdmissionRefusesUnfinishedRecovery() throws Exception {
        seed(3, 10);
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 7)));
        try (PausedWorker paused = pauseWorker()) {
            DataStorage.replayRecoveryJournal();
            assertThrows(IllegalStateException.class, () -> DataStorage.requireStartupRecoveryComplete(0));
            assertEquals(Map.of("7:3", 10), rows());
            assertEquals(Map.of(new DrawerRecoveryJournal.Key(7, 3), 7), DrawerRecoveryJournal.read(journal));
            paused.release.countDown();
            DataStorage.requireStartupRecoveryComplete(5_000);
        }
        assertEquals(Map.of("7:3", 7), rows());
        assertFalse(Files.exists(journal));
    }

    @Test
    void disabledRecoveryWithExistingReceiptRefusesDatabaseStartup() throws Exception {
        seed(3, 10);
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 7)));
        byte[] original = Files.readAllBytes(journal);
        assertTrue(queue.shutdown(5_000));
        source.close();
        config.set("database.recovery-journal", false);
        assertThrows(java.sql.SQLException.class, () -> new DataSource(() -> { }));
        assertArrayEquals(original, Files.readAllBytes(journal));
        assertEquals(Map.of("7:3", 10), rows());
        config.set("database.recovery-journal", true);
        reopenAndReplay();
        assertEquals(Map.of("7:3", 7), rows());
    }

    @Test
    void ambiguousTemporaryReceiptRefusesDatabaseStartupWithoutDeletingEitherFile() throws Exception {
        seed(3, 10);
        Path journal = source.getRecoveryJournalFile();
        DrawerRecoveryJournal.writeSnapshot(journal, Map.of(7, Map.of(3, 7)));
        Path temporary = journal.resolveSibling(journal.getFileName() + ".tmp");
        Files.writeString(temporary, "ambiguous newer intent");
        byte[] original = Files.readAllBytes(journal);
        assertTrue(queue.shutdown(5_000));
        source.close();
        assertThrows(java.sql.SQLException.class, () -> new DataSource(() -> { }));
        assertArrayEquals(original, Files.readAllBytes(journal));
        assertEquals("ambiguous newer intent", Files.readString(temporary));
        assertEquals(Map.of("7:3", 10), rows());
    }

    @Test
    void productionStartupGatesItemRegistrationAndAutosaveOnRecovery() throws Exception {
        String code = Files.readString(Path.of("src/main/java/io/github/sefiraat/networks/Networks.java"));
        int replay = code.indexOf("DataStorage.replayRecoveryJournal();");
        int gate = code.indexOf("DataStorage.requireStartupRecoveryComplete(15_000L);", replay);
        int autosave = code.indexOf("startAutoSave();", gate);
        int registration = code.indexOf("SetupUtil.setupAll();", gate);
        assertTrue(replay >= 0 && gate > replay && autosave > gate && registration > gate);
    }

    @Test
    void completedSaveCannotBeCheckpointedAgain() throws Exception {
        DataStorage.setStoredAmount(7, 3, 7);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertFalse(DataStorage.isSaveInFlight());
        assertFalse(Files.exists(source.getRecoveryJournalFile()));
        DataStorage.checkpointPendingChangesForShutdown();
        assertFalse(Files.exists(source.getRecoveryJournalFile()), "Successful receipt must be released");
        assertEquals(Map.of("7:3", 7), rows());
        reopenAndReplay();
        assertEquals(Map.of("7:3", 7), rows());
    }

    @Test
    void queueRejectionMergesBackBeforeNewerUpdates() throws Exception {
        seed(3, 10);
        assertTrue(queue.shutdown(5_000));
        DataStorage.setStoredAmount(7, 3, 7);
        DataStorage.saveAmountChange();
        assertFalse(DataStorage.isSaveInFlight());
        assertEquals("queue-rejected", DataStorage.getLastSaveStatus());
        DataStorage.setStoredAmount(7, 3, 2);
        DataStorage.checkpointPendingChangesForShutdown();
        reopenAndReplay();
        assertEquals(Map.of("7:3", 2), rows());
    }

    @Test
    void workerJournalFailurePreventsSqlAndRetainsRetry() throws Exception {
        seed(3, 10);
        Path journal = source.getRecoveryJournalFile();
        Files.createDirectory(journal);
        DataStorage.setStoredAmount(7, 3, 42);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals("save-failed", DataStorage.getLastSaveStatus());
        assertFalse(DataStorage.isSaveInFlight());
        assertEquals(Map.of("7:3", 10), rows(), "Journal failure must precede every SQL mutation");
        Files.delete(journal);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(Map.of("7:3", 42), rows());
    }

    @Test
    void actualSqliteRollbackRetainsAmountsForRetry() throws Exception {
        seed(3, 10);
        sql("CREATE TRIGGER reject_test_update BEFORE UPDATE ON ItemStored "
            + "WHEN NEW.ItemID = '3' BEGIN SELECT RAISE(ABORT, 'injected-test-write-failure'); END;");
        DataStorage.setStoredAmount(7, 3, 17);
        DataStorage.setStoredAmount(7, 4, 8);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals("save-failed", DataStorage.getLastSaveStatus());
        assertEquals(Map.of("7:3", 10), rows(), "The real JDBC transaction must roll back all writes");
        assertEquals(2, DataStorage.getPendingAmountChangeCount());
        assertFalse(source.isQuarantined(), "A verified rollback keeps the existing retry policy");
        assertFalse(DataSource.isGameplayQuarantined());
        sql("DROP TRIGGER reject_test_update;");
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(Map.of("7:3", 17, "7:4", 8), rows());
    }

    @Test
    void uncertainRollbackBlocksLaterQueuedSqlAndReplaysExactPendingAmountsAfterRestart() throws Exception {
        seed(3, 10);
        seed(4, 50);
        sql("CREATE TRIGGER reject_test_update BEFORE UPDATE ON ItemStored "
            + "WHEN NEW.ItemID = '3' BEGIN SELECT RAISE(ABORT, 'injected-test-write-failure'); END;");

        // Keep the production lease, queue, journal and SQLite handle; inject only
        // the rollback failure through the actual owned connection.
        Field field = DataSource.class.getDeclaredField("connection");
        field.setAccessible(true);
        Connection real = (Connection) field.get(source);
        List<String> calls = new ArrayList<>();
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
        field.set(source, fault);
        DataStorage.setStoredAmount(7, 3, 17);
        DataStorage.setStoredAmount(7, 4, 20);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertTrue(source.isQuarantined());
        assertTrue(DataSource.isGameplayQuarantined());
        assertFalse(source.isOpen());
        assertFalse(real.getAutoCommit());
        assertEquals("save-failed", DataStorage.getLastSaveStatus());
        assertEquals(Map.of("7:3", 10, "7:4", 50), rows());
        assertEquals(2, DataStorage.getPendingAmountChangeCount());

        int count = calls.size();
        // A subsequent independent direct stock task and retry must never reach
        // the uncertain JDBC connection. Existing absolute receipts remain owned.
        source.addStoredItem(7, 4, 1);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(count, calls.size());
        assertThrows(IllegalStateException.class, source::getNextContainerId);
        assertEquals(Map.of("7:3", 10, "7:4", 50), rows());

        DataStorage.checkpointPendingChangesForShutdown();
        assertTrue(queue.shutdown(5_000));
        source.close();
        sql("DROP TRIGGER reject_test_update;");
        reopenAndReplay();
        assertFalse(source.isQuarantined());
        assertFalse(DataSource.isGameplayQuarantined());
        assertEquals(Map.of("7:3", 17, "7:4", 20), rows());
    }

    @Test
    void finalCheckpointAfterWorkerStopsOverridesOlderWorkerJournal() throws Exception {
        seed(3, 10);
        try (PausedWorker paused = pauseWorker()) {
            DataStorage.setStoredAmount(7, 3, 7);
            DataStorage.saveAmountChange();
            DataStorage.setStoredAmount(7, 3, 2);
            DataStorage.checkpointPendingChangesForShutdown();
            assertEquals(2, DrawerRecoveryJournal.read(source.getRecoveryJournalFile())
                .get(new DrawerRecoveryJournal.Key(7, 3)));
            paused.release.countDown();
            assertTrue(queue.awaitDrained(5_000));
            assertEquals(Map.of("7:3", 7), rows(), "Older worker is intentionally allowed to finish");
            assertFalse(Files.exists(source.getRecoveryJournalFile()), "Old worker cleaned its own journal value");
            assertTrue(queue.shutdown(5_000));
            DataStorage.checkpointPendingChangesForShutdown();
        }
        reopenAndReplay();
        assertEquals(Map.of("7:3", 2), rows());
    }

    @Test
    void shutdownSourceCheckpointsAfterStoppedWorkerAndBeforeClosingDatabase() throws Exception {
        String code = Files.readString(Path.of("src/main/java/io/github/sefiraat/networks/Networks.java"));
        int shutdown = code.indexOf("boolean drained = queryQueue.shutdown(timeoutMillis);");
        int stoppedGuard = code.indexOf("if (dataSource != null && databaseWorkerStopped)", shutdown);
        int close = code.indexOf("dataSource.close();", stoppedGuard);
        assertTrue(shutdown >= 0 && stoppedGuard > shutdown && close > stoppedGuard);
        assertTrue(code.substring(stoppedGuard, close).contains("DataStorage.checkpointPendingChangesForShutdown();"),
            "The lifecycle must use the final checkpoint; the helper alone cannot repair the race");
    }

    @Test
    void unavailableCoreObservationRefusesBeforeOpeningDatabaseAndReleasesLease() throws Exception {
        assertTrue(queue.shutdown(5_000));
        source.close();
        source = null;
        Path db = directory.resolve("CargoStorageUnits.db");
        byte[] before = Files.readAllBytes(db);
        config.set("database.startup-backups.enabled", true);
        List<String> names;
        try (var paths = Files.list(directory)) {
            names = paths.map(path -> path.getFileName().toString()).sorted().toList();
        }
        SQLException rejected = assertThrows(SQLException.class, () -> new DataSource(() -> {
            // The observation must run after acquisition of the cooperative lease.
            assertThrows(java.io.IOException.class, () -> DrawerDatabaseLease.acquire(directory));
            throw new SQLException("UNAVAILABLE");
        }));
        assertEquals("UNAVAILABLE", rejected.getMessage());
        assertArrayEquals(before, Files.readAllBytes(db));
        try (var paths = Files.list(directory)) {
            assertEquals(names, paths.map(path -> path.getFileName().toString()).sorted().toList());
        }
        try (var lease = DrawerDatabaseLease.acquire(directory)) {
            assertTrue(lease.owns(directory));
        }
    }

    @Test
    void configuredDisabledJournalDoesNotPreventNormalSqlOrCreateAFile() throws Exception {
        config.set("database.recovery-journal", false);
        DataStorage.setStoredAmount(7, 3, 4);
        DataStorage.saveAmountChange();
        assertTrue(queue.awaitDrained(5_000));
        DataStorage.checkpointPendingChangesForShutdown();
        assertFalse(Files.exists(source.getRecoveryJournalFile()));
        assertEquals(Map.of("7:3", 4), rows());
    }

    @Test
    void idleSavesDoNotScheduleDatabaseWorkOrCreateJournal() {
        long scheduled = queue.snapshot().scheduled();
        for (int i = 0; i < 64; i++) DataStorage.saveAmountChange();
        assertEquals(scheduled, queue.snapshot().scheduled());
        assertFalse(DataStorage.isSaveInFlight());
        assertFalse(Files.exists(source.getRecoveryJournalFile()));
    }

    private void cancelAndCheckpoint() {
        DataStorage.checkpointPendingChangesForShutdown();
        assertFalse(queue.shutdown(0), "The paused worker forces deadline cancellation");
        assertFalse(queue.isWorkerRunning());
        assertEquals(0, queue.getTaskAmount());
        DataStorage.checkpointPendingChangesForShutdown();
    }

    private void openRuntime() throws Exception {
        queue = new QueryQueue();
        field("queryQueue").set(null, queue);
        source = new DataSource(() -> { });
        field("dataSource").set(null, source);
        queue.startThread();
        assertTrue(queue.awaitDrained(5_000), "Initial counter writes complete before the scenario");
    }

    private void reopenAndReplay() throws Exception {
        if (queue.isWorkerRunning()) assertTrue(queue.shutdown(5_000));
        source.close();
        DataStorage.clearRuntimeCache();
        openRuntime();
        DataStorage.replayRecoveryJournal();
        DataStorage.requireStartupRecoveryComplete(5_000);
        assertFalse(DataStorage.isSaveInFlight());
        assertFalse(Files.exists(source.getRecoveryJournalFile()), "Successful replay removes committed entries");
        Map<String, Integer> firstReplay = rows();
        DataStorage.replayRecoveryJournal();
        assertTrue(queue.awaitDrained(5_000));
        assertEquals(firstReplay, rows(), "Replay is idempotent");
    }

    private PausedWorker pauseWorker() throws Exception {
        PausedWorker paused = new PausedWorker();
        queue.scheduleQuery(() -> {
            paused.entered.countDown();
            try {
                paused.release.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return false;
        });
        assertTrue(paused.entered.await(5, TimeUnit.SECONDS), "Real worker reached the controlled pause");
        return paused;
    }

    private void seed(int itemId, int amount) throws Exception {
        try (Connection connection = connection();
             var statement = connection.prepareStatement("INSERT INTO ItemStored (ContainerID, ItemID, Amount) VALUES (7, ?, ?)")) {
            statement.setInt(1, itemId);
            statement.setInt(2, amount);
            statement.executeUpdate();
        }
    }

    private Map<String, Integer> rows() throws Exception {
        Map<String, Integer> rows = new LinkedHashMap<>();
        try (Connection connection = connection();
             var statement = connection.createStatement();
             var results = statement.executeQuery("SELECT ContainerID, ItemID, Amount FROM ItemStored ORDER BY ContainerID, ItemID")) {
            while (results.next()) rows.put(results.getInt(1) + ":" + results.getInt(2), results.getInt(3));
        }
        return rows;
    }

    private void sql(String sql) throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private Connection connection() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("CargoStorageUnits.db"));
    }

    private static Field field(String name) throws Exception {
        Field field = Networks.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class PausedWorker implements AutoCloseable {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        @Override
        public void close() { release.countDown(); }
    }
}

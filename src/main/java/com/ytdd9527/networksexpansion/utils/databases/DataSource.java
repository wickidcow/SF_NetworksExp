package com.ytdd9527.networksexpansion.utils.databases;

import com.balugaq.netex.api.data.ItemContainer;
import com.balugaq.netex.api.data.StorageUnitData;
import com.balugaq.netex.api.enums.StorageUnitType;
import com.balugaq.netex.utils.Debug;
import com.balugaq.netex.utils.Lang;
import com.ytdd9527.networksexpansion.implementation.machines.unit.NetworksDrawer;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;

/** SQLite persistence for Networks drawers. All runtime calls are serialized by {@link QueryQueue}. */
@SuppressWarnings("SqlSourceToSinkFlow")
public final class DataSource implements AutoCloseable {

    private static final String ITEM_ID_KEY = "NEXT_ITEM_ID";
    private static final String CONTAINER_ID_KEY = "NEXT_CONTAINER_ID";

    private final @NotNull Logger logger;
    private final @NotNull Map<Integer, ItemStack> itemMap = new ConcurrentHashMap<>();
    private final @NotNull Map<String, String> environment = new ConcurrentHashMap<>();
    private Connection connection;
    private final DrawerRuntimeTransaction runtimeTransaction = new DrawerRuntimeTransaction();
    // True only after the exact database, template journal and counters have loaded.
    // Retired before stopping addon callbacks or attempting JDBC close. Never restore
    // this flag on the same instance following an uncertain close.
    private volatile boolean drawerRuntimeReady;
    private DrawerDatabaseLease databaseLease;
    private int nextContainerId;
    private int nextItemId;
    private Path databaseFile;
    private Path recoveryJournalFile;
    private Path templateJournalFile;
    private String integrityStatus = "not-run";
    private String lastBackup = "none";

    @FunctionalInterface
    interface StartupObservation {
        void verify() throws SQLException;
    }

    public DataSource() throws ClassNotFoundException, SQLException {
        this(productionStartupObservation());
    }

    private static StartupObservation productionStartupObservation() throws SQLException {
        // Claim before entering the constructor that can touch the filesystem.
        var current = Networks.claimDrawerDatabaseStartup();
        return () -> {
            if (!current.getAsBoolean()) {
                throw new SQLException("Networks ordinary database startup owner retired");
            }
            // Recheck the core under the exclusive lease, not just before acquiring it.
            DrawerTextureCoreBridge.requireOrdinaryStartup(Networks.getInstance());
            if (!current.getAsBoolean()) {
                throw new SQLException("Networks ordinary database startup owner retired");
            }
        };
    }

    // Package-private seam for isolated database fixtures without a loaded core.
    DataSource(StartupObservation startupObservation) throws ClassNotFoundException, SQLException {
        logger = Networks.getInstance().getLogger();
        try {
            connect(java.util.Objects.requireNonNull(startupObservation));
            verifyIntegrity();
            createTable();
            replayTemplateJournal();
            loadItemMap();
            loadEnvironment();
            initCounters();
            drawerRuntimeReady = true;
        } catch (ClassNotFoundException | SQLException | RuntimeException | LinkageError exception) {
            close();
            throw exception;
        }
    }

    /** Register the exact historical item alias before any drawer database is opened. */
    public static void prepareTemplateCodec() {
        DrawerTemplateCodec.registerLegacyAlias();
    }

    @SuppressWarnings("deprecation")
    public static @NotNull String getBase64String(@NotNull ItemStack item) throws IOException {
        boolean special = DrawerTemplateCodec.needsNativeSnapshot(item);
        ItemStack snapshot = special ? DrawerTemplateCodec.detachExact(item) : item;
        String encoded;
        try (ByteArrayOutputStream stream = new ByteArrayOutputStream();
             BukkitObjectOutputStream output = new BukkitObjectOutputStream(stream)) {
            output.writeObject(snapshot);
            output.flush();
            encoded = Base64.getEncoder().encodeToString(stream.toByteArray());
        }
        if (special) {
            try {
                DrawerTemplateCodec.requireExact(item, getItemStack(encoded));
            } catch (ClassNotFoundException failure) {
                throw new IOException("Networks drawer template roundtrip unavailable", failure);
            }
        }
        return encoded;
    }

    @SuppressWarnings("deprecation")
    public static @NotNull ItemStack getItemStack(@NotNull String base64) throws IOException, ClassNotFoundException {
        byte[] bytes = Base64.getMimeDecoder().decode(base64);
        try (ByteArrayInputStream stream = new ByteArrayInputStream(bytes);
             BukkitObjectInputStream input = new BukkitObjectInputStream(stream)) {
            Object value = input.readObject();
            if (!(value instanceof ItemStack itemStack)) {
                throw new IOException("Stored Networks item is not an ItemStack");
            }
            return itemStack;
        }
    }

    void saveNewStorageData(@NotNull StorageUnitData storageData) {
        Networks.getQueryQueue().scheduleUpdate(() -> {
            String sql = "INSERT INTO " + DataTables.CONTAINER + " VALUES(?,?,?,?,?);";
            try (PreparedStatement statement = runtimeTransaction.requireIdle(connection).prepareStatement(sql)) {
                statement.setInt(1, storageData.getId());
                statement.setString(2, storageData.getOwner().getUniqueId().toString());
                statement.setInt(3, storageData.getSizeType().ordinal());
                statement.setInt(4, storageData.isPlaced() ? 1 : 0);
                statement.setString(5, DataStorage.formatLocation(storageData.getLastLocation()));
                statement.executeUpdate();
                return true;
            } catch (SQLException exception) {
                logger.warning(Lang.getString("messages.data-saving.error-occurred-when-saving-new-data"));
                Debug.trace(exception);
                return false;
            }
        });
    }

    synchronized int getNextContainerId() {
        requireIdentityAdmission();
        requireAvailableId(nextContainerId, "container");
        int id = nextContainerId++;
        persistCounter(CONTAINER_ID_KEY, nextContainerId);
        return id;
    }

    @Nullable
    StorageUnitData getStorageData(int id) {
        try {
            StorageUnitType[] types = StorageUnitType.values();
            DrawerStartupSnapshot.ContainerHeader header = DrawerStartupSnapshot.container(runtimeTransaction.requireIdle(connection), id, types.length);
            if (header == null) {
                return null;
            }
            Location location = parseLocation(header.location());
            // A placed drawer with an unavailable world, malformed location or another
            // claimant is not safe to publish. Keep the original row for a later retry.
            if (header.placed() && (location == null
                || !DataStorage.formatLocation(location).equals(header.location())
                || DrawerStartupSnapshot.locationId(connection, header.location()) != id)) {
                throw new SQLException("Unresolved or ambiguous placed Networks drawer: " + id);
            }
            return new StorageUnitData(
                header.id(), header.owner(), types[header.tier()], header.placed(), location, loadStoredItems(id));
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not load complete Networks drawer: " + id, exception);
        }
    }

    synchronized int getItemId(@NotNull ItemStack item) {
        requireIdentityAdmission();
        // The old SlimefunItemStack clone can reapply its registered numeric
        // model. Compare the caller's actual metadata, not that normalized copy.
        ItemStack clone = item.clone();
        ItemStackWrapper wrapper = ItemStackWrapper.wrap(item);
        for (Map.Entry<Integer, ItemStack> entry : itemMap.entrySet()) {
            if (StackUtils.itemsMatch(entry.getValue(), wrapper)) {
                return entry.getKey();
            }
        }

        // Prepare the exact historical payload before publishing an ID or accepting stock.
        // A serializer failure must reach the depositing caller while its input is untouched.
        // Known item types return above and never repeat this work on ordinary deposits.
        final String serialized;
        try {
            boolean special = DrawerTemplateCodec.needsNativeSnapshot(item)
                || DrawerTemplateCodec.needsNativeSnapshot(clone);
            if (special) clone = DrawerTemplateCodec.detachExact(item);
            serialized = getBase64String(clone);
            if (special) DrawerTemplateCodec.requireExact(item, getItemStack(serialized));
        } catch (IOException | ClassNotFoundException exception) {
            throw new IllegalStateException("Could not serialize a new Networks drawer item template", exception);
        }

        requireAvailableId(nextItemId, "item");
        int id = nextItemId;
        try {
            // Before any stock can be accepted, preserve the original bytes outside
            // the cancellable worker. A failed SQL INSERT can be replayed unchanged.
            DrawerTemplateJournal.record(templateJournalFile, id, serialized);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not preserve a new Networks drawer item identity", exception);
        }
        nextItemId++;
        persistCounter(ITEM_ID_KEY, nextItemId);

        Networks.getQueryQueue().scheduleUpdate(() -> {
            Map<Integer, String> receipt = Map.of(id, serialized);
            try {
                DrawerTemplatePersistence.persist(runtimeTransaction.requireIdle(connection), receipt, false,
                    runtimeTransaction::quarantine);
                removeCommittedTemplates(receipt);
                return true;
            } catch (SQLException | RuntimeException | LinkageError exception) {
                if (isQuarantined()) {
                    logger.severe("Networks drawer SQL admission quarantined after item-template persistence failure.");
                }
                logger.warning("Networks retained item-template recovery receipt " + id + " after a failed SQL write.");
                Debug.trace(exception);
                return false;
            }
        });
        // getItemId remains synchronized: concurrent registrants cannot pass this
        // publication boundary, and rejected submissions cannot leave a phantom type.
        itemMap.put(id, clone);
        return id;
    }

    void updateContainer(int id, @NotNull String key, @NotNull String value) {
        DrawerRuntimeTransaction.requireMetadataColumn(key);
        Networks.getQueryQueue().scheduleUpdate(() -> {
            try {
                runtimeTransaction.updateContainerMetadata(connection, id, key, value);
                return true;
            } catch (SQLException exception) {
                // The cache may already reflect this submitted value. Never allow
                // another SQL operation on a potentially divergent drawer owner.
                throw new IllegalStateException("Networks drawer metadata persistence failed; "
                    + "SQL admission quarantined until restart", exception);
            }
        });
    }

    void addStoredItem(int containerId, int itemId, int amount) {
        if (amount <= 0) {
            return;
        }
        Networks.getQueryQueue().scheduleUpdate(() -> {
            String sql = "INSERT INTO " + DataTables.ITEM_STORED
                + " (ContainerID, ItemID, Amount) VALUES(?,?,?) "
                + "ON CONFLICT(ContainerID, ItemID) DO UPDATE SET "
                + "Amount = CAST(Amount AS INTEGER) + CAST(excluded.Amount AS INTEGER);";
            try (PreparedStatement statement = runtimeTransaction.requireIdle(connection).prepareStatement(sql)) {
                statement.setInt(1, containerId);
                statement.setInt(2, itemId);
                statement.setInt(3, amount);
                statement.executeUpdate();
                return true;
            } catch (SQLException exception) {
                logger.warning(Lang.getString("messages.data-saving.error-occurred-when-updating-storage"));
                Debug.trace(exception);
                return false;
            }
        });
    }

    void updateItemAmount(int containerId, int itemId, int amount) {
        if ((NetworksDrawer.isLocked(containerId) && amount < 0)
            || (!NetworksDrawer.isLocked(containerId) && amount <= 0)) {
            deleteStoredItem(containerId, itemId);
            return;
        }

        Networks.getQueryQueue().scheduleUpdate(() -> {
            String sql = "INSERT INTO " + DataTables.ITEM_STORED
                + " (Amount, ContainerID, ItemID) VALUES(?,?,?) "
                + "ON CONFLICT(ContainerID, ItemID) DO UPDATE SET Amount = excluded.Amount;";
            try (PreparedStatement statement = runtimeTransaction.requireIdle(connection).prepareStatement(sql)) {
                statement.setInt(1, amount);
                statement.setInt(2, containerId);
                statement.setInt(3, itemId);
                statement.executeUpdate();
                return true;
            } catch (SQLException exception) {
                logger.warning(Lang.getString("messages.data-saving.error-occurred-when-updating-storage"));
                Debug.trace(exception);
                return false;
            }
        });
    }

    void deleteStoredItem(int containerId, int itemId) {
        Networks.getQueryQueue().scheduleUpdate(() -> {
            String sql = "DELETE FROM " + DataTables.ITEM_STORED + " WHERE ContainerID = ? AND ItemID = ?;";
            try (PreparedStatement statement = runtimeTransaction.requireIdle(connection).prepareStatement(sql)) {
                statement.setInt(1, containerId);
                statement.setInt(2, itemId);
                statement.executeUpdate();
                return true;
            } catch (SQLException exception) {
                logger.warning(Lang.getString("messages.data-saving.error-occurred-when-updating-storage"));
                Debug.trace(exception);
                return false;
            }
        });
    }


    /**
     * Reserves one FIFO SQLite task before any later direct drawer write can be queued.
     * The worker must force the absolute-value journal before it touches SQL.
     * Normal saves journal here; startup replay uses the already durable historical journal.
     */
    void applyAmountChanges(
        @NotNull Map<Integer, ? extends Map<Integer, Integer>> changes,
        @NotNull Consumer<Boolean> completion
    ) {
        scheduleAmountChanges(changes, completion, true);
    }

    void applyRecoveredAmountChanges(
        @NotNull Map<Integer, ? extends Map<Integer, Integer>> changes,
        @NotNull Consumer<Boolean> completion
    ) {
        scheduleAmountChanges(changes, completion, false);
    }

    private void scheduleAmountChanges(
        @NotNull Map<Integer, ? extends Map<Integer, Integer>> changes,
        @NotNull Consumer<Boolean> completion,
        boolean recordJournal
    ) {
        // Do not read Bukkit configuration from the database worker.
        boolean journalRequired = recordJournal && Networks.getInstance() != null
            && Networks.getInstance().getConfig().getBoolean("database.recovery-journal", true);
        Map<Integer, Map<Integer, Integer>> immutableSnapshot = new LinkedHashMap<>();
        for (Map.Entry<Integer, ? extends Map<Integer, Integer>> container : changes.entrySet()) {
            immutableSnapshot.put(container.getKey(), Map.copyOf(container.getValue()));
        }

        Networks.getQueryQueue().scheduleUpdate(new QueuedTask() {
            private boolean success;

            @Override
            public boolean execute() {
                try {
                    if (journalRequired) {
                        // The original three-column journal and write/fsync semantics are unchanged.
                        // If this fails, absolutely no portion of the SQLite transaction may run.
                        DrawerRecoveryJournal.merge(recoveryJournalFile, immutableSnapshot);
                    }
                    if (recordJournal) {
                        success = applyAmountChangesTransaction(immutableSnapshot);
                    } else {
                        DrawerRecoveryJournal.requireExactStartupReplay(recoveryJournalFile, immutableSnapshot);
                        DrawerAmountStartupReplay.apply(runtimeTransaction.requireIdle(connection), immutableSnapshot,
                            () -> writeAmountChanges(immutableSnapshot));
                        success = true;
                    }
                } catch (IOException | SQLException exception) {
                    success = false;
                    logger.warning("Networks refused a drawer SQL update because recovery validation failed.");
                    Debug.trace(exception);
                } catch (RuntimeException | LinkageError exception) {
                    success = false;
                    logger.warning("An unexpected error interrupted a Networks drawer amount transaction.");
                    Debug.trace(exception);
                }
                return true;
            }

            @Override
            public boolean callback() {
                completion.accept(success);
                return false;
            }
        });
    }

    public @NotNull String getIntegrityStatus() {
        return integrityStatus;
    }

    public @NotNull String getLastBackup() {
        return lastBackup;
    }

    public @NotNull Path getRecoveryJournalFile() {
        return recoveryJournalFile;
    }

    private boolean applyAmountChangesTransaction(
        @NotNull Map<Integer, ? extends Map<Integer, Integer>> changes
    ) {
        if (changes.isEmpty()) {
            return true;
        }

        try {
            runtimeTransaction.execute(connection, () -> writeAmountChanges(changes));
            return true;
        } catch (SQLException | RuntimeException | LinkageError exception) {
            if (isQuarantined()) {
                logger.severe("Networks drawer amount transaction failed; SQL admission quarantined until restart.");
            } else {
                logger.warning(Lang.getString("messages.data-saving.error-occurred-when-updating-storage"));
            }
            Debug.trace(exception);
            return false;
        }
    }

    private void writeAmountChanges(Map<Integer, ? extends Map<Integer, Integer>> changes) throws SQLException {
        String upsert = "INSERT INTO " + DataTables.ITEM_STORED
            + " (Amount, ContainerID, ItemID) VALUES(?,?,?) "
            + "ON CONFLICT(ContainerID, ItemID) DO UPDATE SET Amount = excluded.Amount;";
        String delete = "DELETE FROM " + DataTables.ITEM_STORED + " WHERE ContainerID = ? AND ItemID = ?;";

        try (PreparedStatement upsertStatement = connection.prepareStatement(upsert);
             PreparedStatement deleteStatement = connection.prepareStatement(delete)) {
            for (Map.Entry<Integer, ? extends Map<Integer, Integer>> container : changes.entrySet()) {
                int containerId = container.getKey();
                for (Map.Entry<Integer, Integer> item : container.getValue().entrySet()) {
                    int itemId = item.getKey();
                    int amount = item.getValue();
                    // The absolute receipt already encodes the publisher's intent:
                    // negative is a deletion, zero is a retained item reservation.
                    // Do not reinterpret it using the live lock cache. That cache
                    // is not hydrated for unloaded drawers during startup replay.
                    boolean deleteRow = amount < 0;
                    if (deleteRow) {
                        deleteStatement.setInt(1, containerId);
                        deleteStatement.setInt(2, itemId);
                        deleteStatement.addBatch();
                    } else {
                        upsertStatement.setInt(1, amount);
                        upsertStatement.setInt(2, containerId);
                        upsertStatement.setInt(3, itemId);
                        upsertStatement.addBatch();
                    }
                }
            }
            deleteStatement.executeBatch();
            upsertStatement.executeBatch();
        }
    }

    int getIdFromLocation(@NotNull Location location) {
        try {
            return DrawerStartupSnapshot.locationId(runtimeTransaction.requireIdle(connection), DataStorage.formatLocation(location));
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not resolve Networks drawer location", exception);
        }
    }

    /** Reports logical SQL admission; physical ownership is retained until confirmed close. */
    public boolean isQuarantined() {
        return runtimeTransaction.isQuarantined();
    }

    /**
     * Read-only gameplay admission for a currently owned drawer database.
     * Never probes JDBC from a gameplay thread. A missing owner is handled by
     * the existing startup/lifecycle checks, not treated as an SQL fault.
     */
    public static boolean isGameplayQuarantined() {
        DataSource source = Networks.getDataSource();
        return source != null && source.isQuarantined();
    }

    /**
     * Strict admission for expansion drawer callbacks only. Their private
     * database may own previously placed stock even when no live DataSource
     * has been published yet. A null owner therefore means NOT ready, never
     * permission to place, break, hydrate or move drawer items.
     *
     * <p>Do not use this for original Networks features: when Networks
     * Expansion is intentionally disabled, the normal DataSource is absent.
     * No SQL, Bukkit lookup or filesystem access occurs in this hot-path test.
     */
    public static boolean isDrawerStorageUnavailable() {
        DataSource source = Networks.getDataSource();
        return source == null || !Networks.isDrawerRuntimeActive()
            || !source.isDrawerRuntimeReady() || source.isQuarantined();
    }

    /** Pure volatile readiness observation. Never open JDBC from a place/tick/cargo callback. */
    public boolean isDrawerRuntimeReady() {
        return drawerRuntimeReady;
    }

    /** Weakly consistent, read-only catalog cursor. Never expose the live templates or a removable iterator. */
    public java.util.Iterator<Integer> doctorTemplateIds() {
        return java.util.Collections.unmodifiableSet(itemMap.keySet()).iterator();
    }

    public byte[] doctorTemplateBytes(int id) {
        if (!Bukkit.isPrimaryThread() || Networks.getDataSource() != this || isDrawerStorageUnavailable()) {
            throw new IllegalStateException("Drawer catalog unavailable");
        }
        return itemMap.get(id).serializeAsBytes();
    }

    /** Retire gameplay first; the existing worker still owns all already-submitted writes. */
    public void retireDrawerGameplayAdmission() {
        drawerRuntimeReady = false;
    }

    private void requireIdentityAdmission() {
        if (isQuarantined()) {
            throw new IllegalStateException("Networks drawer database is quarantined; restart required");
        }
    }

    public boolean isOpen() {
        if (isQuarantined()) {
            return false;
        }
        try {
            return connection != null && !connection.isClosed();
        } catch (SQLException exception) {
            return false;
        }
    }

    @Override
    public synchronized void close() {
        retireDrawerGameplayAdmission();
        if (connection != null) {
            try {
                connection.close();
                if (!connection.isClosed()) {
                    logger.severe("Networks drawer connection is still open; exclusive owner retained.");
                    return;
                }
                connection = null;
            } catch (SQLException | RuntimeException exception) {
                logger.severe("Failed to confirm Networks drawer database close; exclusive owner retained.");
                Debug.trace(exception);
                return;
            }
        }
        if (databaseLease != null) {
            try {
                databaseLease.close();
                databaseLease = null;
            } catch (IOException | RuntimeException exception) {
                logger.severe("Failed to release Networks drawer database ownership; restart required.");
                Debug.trace(exception);
            }
        }
    }

    private void connect(StartupObservation startupObservation) throws SQLException, ClassNotFoundException {
        File dataFolder = Networks.getInstance().getDataFolder();
        if (!dataFolder.exists() && !dataFolder.mkdirs()) {
            throw new IllegalStateException(
                Lang.getString("messages.data-saving.error-occurred-when-creating-data-folder"));
        }

        Path dataPath = dataFolder.toPath();
        // Acquire the cooperative owner before backup, opening SQLite or inspecting
        // recovery receipts. Keep it through shutdown until JDBC closure is confirmed.
        try {
            databaseLease = DrawerDatabasePath.windows() && DrawerWindowsFile.localNtfs(dataPath)
                ? DrawerDatabaseLease.acquire(dataPath, DrawerWindowsFile::identity)
                : DrawerDatabaseLease.acquire(dataPath);
        } catch (IOException exception) {
            throw new SQLException("Could not acquire exclusive Networks drawer database ownership", exception);
        }
        // Refuse before backup, schema changes, journal replay or cache publication.
        DrawerMaintenanceCompletionFence.requireClear(dataPath);
        DrawerTextureStartupGuard.requireClear(dataPath);
        startupObservation.verify();
        databaseFile = dataPath.resolve("CargoStorageUnits.db");
        try {
            DrawerDatabasePath.requireStartup(dataPath.toRealPath().resolve("CargoStorageUnits.db"));
        } catch (IOException exception) {
            throw new SQLException("Unsafe Networks drawer database or sidecar path", exception);
        }
        recoveryJournalFile = DrawerRecoveryJournal.pathFor(dataPath);
        templateJournalFile = DrawerTemplateJournal.pathFor(dataPath);
        try {
            DrawerAmountStartupGate.requireSafePaths(recoveryJournalFile);
            DrawerTemplateJournal.requireSafePaths(templateJournalFile);
            if (!Networks.getInstance().getConfig().getBoolean("database.recovery-journal", true)
                && !DrawerRecoveryJournal.read(recoveryJournalFile).isEmpty()) {
                throw new IOException("Pending Networks drawer amounts require database.recovery-journal to be enabled");
            }
        } catch (IOException exception) {
            throw new SQLException("Unsafe Networks drawer recovery startup; preserve the original receipts", exception);
        }
        if (Networks.getInstance().getConfig().getBoolean("database.startup-backups.enabled", true)) {
            int retained = Math.max(1,
                Networks.getInstance().getConfig().getInt("database.startup-backups.retained", 5));
            try {
                Path backup = DatabaseBackupManager.createStartupBackup(dataPath, retained, logger);
                if (backup != null) {
                    lastBackup = dataPath.relativize(backup).toString();
                    logger.info("Created Networks drawer database startup backup: " + lastBackup);
                }
            } catch (IOException exception) {
                throw new SQLException("Could not create the required Networks drawer database startup backup", exception);
            }
        } else {
            lastBackup = "disabled";
        }

        Class.forName("org.sqlite.JDBC");
        connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
        DrawerSqlMaintenance.requireStartupClear(connection, databaseFile, databaseLease);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON;");
            statement.execute("PRAGMA busy_timeout = 10000;");
            statement.execute("PRAGMA journal_mode = WAL;");
            statement.execute("PRAGMA synchronous = NORMAL;");
        }
    }

    private void verifyIntegrity() throws SQLException {
        if (!Networks.getInstance().getConfig().getBoolean("database.integrity-check", true)) {
            integrityStatus = "disabled";
            return;
        }

        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA quick_check;")) {
            StringBuilder problems = new StringBuilder();
            while (result.next()) {
                String status = result.getString(1);
                if (status != null && !status.equalsIgnoreCase("ok")) {
                    if (!problems.isEmpty()) {
                        problems.append("; ");
                    }
                    problems.append(status);
                }
            }
            if (!problems.isEmpty()) {
                integrityStatus = "failed";
                throw new SQLException("CargoStorageUnits.db failed PRAGMA quick_check: " + problems);
            }
            integrityStatus = "ok";
        }
    }

    private void createTable() throws SQLException {
        DrawerStartupTransaction.execute(connection, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute(DataTables.CONTAINER_CREATION);
                statement.execute(DataTables.ITEM_STACK_CREATION);
                statement.execute(DataTables.ITEM_STORED_CREATION);
                statement.execute(DataTables.ENVIRONMENT_CREATION);

                // A pre-existing index does not establish that its textual keys or amounts
                // can be represented by the runtime. Validate both indexed and legacy rows.
                // Preserve canonical orphan references: initCounters reserves their IDs.
                try (ResultSet invalid = statement.executeQuery("SELECT 1 FROM main.ItemStored WHERE "
                    + invalidFoldField("ContainerID") + " OR " + invalidFoldField("ItemID")
                    + " OR " + invalidFoldField("Amount") + " LIMIT 1;")) {
                    if (invalid.next()) {
                        throw new SQLException("Invalid legacy Networks stock identity or amount; original rows retained");
                    }
                }
                try (ResultSet invalid = statement.executeQuery("SELECT 1 FROM main.Container WHERE "
                    + invalidFoldField("ContainerID") + " LIMIT 1;")) {
                    if (invalid.next()) {
                        throw new SQLException("Invalid Networks container identity; original rows retained");
                    }
                }

                if (!DrawerStockIndexGuard.exists(connection)) {
                    // Older Networks builds could write duplicate rows for one container/item pair.
                    // Merge them transactionally before adding the uniqueness guarantee.
                    // SQLite SUM can exceed the runtime int range.
                    DrawerLegacyStockFold.fold(connection);
                } else {
                    // A correct unique index cannot prevent triggers or cascades from
                    // changing another owner's stock during ordinary writes.
                    DrawerLegacyStockFold.requireKnownSchema(connection);
                }

                statement.execute("CREATE UNIQUE INDEX IF NOT EXISTS main." + DataTables.ITEM_STORED_UNIQUE_INDEX
                    + " ON " + DataTables.ITEM_STORED + " (ContainerID, ItemID);");
                if (!DrawerStockIndexGuard.exists(connection)) {
                    throw new SQLException("Missing Networks stock uniqueness index after creation");
                }
                statement.execute("CREATE INDEX IF NOT EXISTS " + DataTables.CONTAINER_LOCATION_INDEX
                    + " ON " + DataTables.CONTAINER + " (IsPlaced, LastLocation);");
            }
        });
    }

    private static String invalidFoldField(String column) {
        // Only called for the three fixed historical CHAR columns, never external identifiers.
        return column + " IS NULL OR typeof(" + column + ") <> 'text' OR "
            + column + " COLLATE BINARY <> CAST(CAST(" + column + " AS INTEGER) AS TEXT) OR CAST("
            + column + " AS INTEGER) NOT BETWEEN 0 AND 2147483647";
    }

    private void replayTemplateJournal() throws SQLException {
        final Map<Integer, String> receipts;
        try {
            receipts = DrawerTemplateJournal.read(templateJournalFile);
            // Validate every payload before any SQL mutation. Invalid bytes and
            // conflicts retain the complete journal for administrator inspection.
            for (String serialized : receipts.values()) {
                getItemStack(serialized);
            }
        } catch (IOException | ClassNotFoundException | RuntimeException exception) {
            throw new SQLException("Could not validate the Networks item-template recovery journal", exception);
        }
        if (!receipts.isEmpty()) {
            DrawerTemplatePersistence.persist(connection, receipts, true);
            try {
                DrawerTemplateJournal.retireStartup(templateJournalFile, receipts);
            } catch (IOException exception) {
                throw new SQLException("Could not retire verified Networks startup item-template receipts", exception);
            }
            logger.info("Recovered " + receipts.size() + " exact Networks drawer item-template receipt(s).");
        }
    }

    private void removeCommittedTemplates(Map<Integer, String> receipts) {
        try {
            DrawerTemplateJournal.removeCommitted(templateJournalFile, receipts);
        } catch (IOException exception) {
            // A leftover receipt is safe: replay checks exact bytes and is idempotent.
            logger.warning("Networks retained committed item-template receipts because journal cleanup failed.");
            Debug.trace(exception);
        }
    }

    private void loadItemMap() throws SQLException {
        itemMap.putAll(DrawerStartupSnapshot.templates(connection, DataSource::getItemStack));
    }

    private void loadEnvironment() throws SQLException {
        environment.putAll(DrawerStartupSnapshot.environment(connection));
    }

    private void initCounters() throws SQLException {
        int itemMaximum = Math.max(highestUsedId(DataTables.ITEM_STACK, "ItemID"),
            highestUsedId(DataTables.ITEM_STORED, "ItemID"));
        int containerMaximum = Math.max(highestUsedId(DataTables.CONTAINER, "ContainerID"),
            highestUsedId(DataTables.ITEM_STORED, "ContainerID"));
        try {
            if (Files.exists(recoveryJournalFile) && !Files.isRegularFile(recoveryJournalFile)) {
                throw new IOException("Networks amount recovery journal is not a regular file");
            }
            for (DrawerRecoveryJournal.Key key : DrawerRecoveryJournal.read(recoveryJournalFile).keySet()) {
                itemMaximum = Math.max(itemMaximum, key.itemId());
                containerMaximum = Math.max(containerMaximum, key.containerId());
            }
        } catch (IOException exception) {
            throw new SQLException("Could not reserve the IDs referenced by the Networks amount recovery journal", exception);
        }
        // References with no known template/container are still owned. Never reuse
        // them for a newly created identity or silently reassign an orphan balance.
        nextItemId = nextSafeCounter(ITEM_ID_KEY, itemMaximum);
        nextContainerId = nextSafeCounter(CONTAINER_ID_KEY, containerMaximum);
        persistCounter(ITEM_ID_KEY, nextItemId);
        persistCounter(CONTAINER_ID_KEY, nextContainerId);
    }

    private int nextSafeCounter(String key, int maximum) throws SQLException {
        if (maximum == Integer.MAX_VALUE) {
            throw new SQLException("Networks database ID space is exhausted for " + key);
        }
        return Math.max(parseCounter(key), maximum + 1);
    }

    private static void requireAvailableId(int id, String kind) {
        if (id < 0 || id == Integer.MAX_VALUE) {
            throw new IllegalStateException("Networks drawer " + kind + " ID space is exhausted");
        }
    }

    private int highestUsedId(@NotNull String table, @NotNull String column) throws SQLException {
        String sql = "SELECT MAX(CAST(" + column + " AS INTEGER)) FROM " + table + ';';
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            if (!result.next()) {
                return -1;
            }
            long value = result.getLong(1);
            if (result.wasNull()) {
                return 0;
            }
            if (value > Integer.MAX_VALUE) {
                throw new SQLException("Networks database ID exceeds supported range in " + table + '.' + column);
            }
            return (int) Math.max(-1L, value);
        }
    }

    private int parseCounter(String key) {
        String value = environment.get(key);
        if (value == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(value));
        } catch (NumberFormatException exception) {
            logger.warning("Invalid Networks database counter " + key + "='" + value + "'; resetting to 0.");
            return 0;
        }
    }

    private void persistCounter(@NotNull String key, int value) {
        environment.put(key, Integer.toString(value));
        Networks.getQueryQueue().scheduleUpdate(() -> {
            String sql = "INSERT INTO " + DataTables.ENVIRONMENT
                + " (VarName, VarValue) VALUES (?, ?) ON CONFLICT(VarName) DO UPDATE SET VarValue = excluded.VarValue;";
            try (PreparedStatement statement = runtimeTransaction.requireIdle(connection).prepareStatement(sql)) {
                statement.setString(1, key);
                statement.setInt(2, value);
                statement.executeUpdate();
                return true;
            } catch (SQLException exception) {
                logger.warning(Lang.getString("messages.data-saving.error-occurred-when-updating-environment-var"));
                Debug.trace(exception);
                return false;
            }
        });
    }

    private @NotNull ConcurrentHashMap<Integer, ItemContainer> loadStoredItems(int containerId) throws SQLException {
        // Never publish a partial balance after a cursor failure or an unresolved template.
        // The original SQL rows remain reserved for recovery.
        Map<Integer, Integer> snapshot = DrawerStartupSnapshot.stock(connection, containerId, itemMap);
        ConcurrentHashMap<Integer, ItemContainer> stored = new ConcurrentHashMap<>();
        for (Map.Entry<Integer, Integer> entry : snapshot.entrySet()) {
            int itemId = entry.getKey();
            ItemStack item = itemMap.get(itemId);
            if (item == null) {
                throw new SQLException("Networks drawer template disappeared during load: " + itemId);
            }
            stored.put(itemId, new ItemContainer(itemId, item, entry.getValue()));
        }
        return stored;
    }

    private @Nullable Location parseLocation(@Nullable String serialized) {
        if (serialized == null || serialized.isBlank()) {
            return null;
        }
        String[] parts = serialized.split(";");
        if (parts.length != 4) {
            return null;
        }
        try {
            World world = Bukkit.getWorld(UUID.fromString(parts[0]));
            if (world == null) {
                return null;
            }
            return new Location(
                world,
                Integer.parseInt(parts[1]),
                Integer.parseInt(parts[2]),
                Integer.parseInt(parts[3]));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

}

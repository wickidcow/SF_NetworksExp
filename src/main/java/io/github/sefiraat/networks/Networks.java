package io.github.sefiraat.networks;

import com.balugaq.netex.api.algorithm.ID;
import com.balugaq.netex.api.data.ItemFlowRecord;
import com.balugaq.netex.api.enums.MinecraftVersion;
import com.balugaq.netex.api.keybind.Keybinds;
import com.balugaq.netex.core.guide.GridNewStyleCustomAmountGuideOption;
import com.balugaq.netex.utils.Debug;
import com.ytdd9527.networksexpansion.core.managers.ConfigManager;
import com.ytdd9527.networksexpansion.core.services.LocalizationService;
import com.ytdd9527.networksexpansion.setup.SetupUtil;
import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import com.ytdd9527.networksexpansion.utils.databases.DrawerMaintenanceCoordinator;
import com.ytdd9527.networksexpansion.utils.databases.DrawerStartupGeneration;
import com.ytdd9527.networksexpansion.utils.databases.DataStorage;
import com.ytdd9527.networksexpansion.utils.databases.QueryQueue;
import io.github.sefiraat.networks.commands.NetworksMain;
import io.github.sefiraat.networks.compatibility.CompatibilityReport;
import io.github.sefiraat.networks.compatibility.RuntimeCompatibility;
import io.github.sefiraat.networks.diagnostics.LegacyDoctorBridge;
import io.github.sefiraat.networks.diagnostics.NetworksDoctor;
import io.github.sefiraat.networks.integrations.HudCallbacks;
import io.github.sefiraat.networks.integrations.NetheoPlants;
import io.github.sefiraat.networks.managers.ListenerManager;
import io.github.sefiraat.networks.managers.SupportedPluginManager;
import io.github.sefiraat.networks.slimefun.network.AdminDebuggable;
import io.github.sefiraat.networks.slimefun.network.NetworkController;
import io.github.sefiraat.networks.slimefun.network.pusher.AbstractNetworkPusher;
import io.github.sefiraat.networks.slimefun.network.NetworkObject;
import io.github.sefiraat.networks.utils.NetworkTransferUtils;
import io.github.sefiraat.networks.utils.TransferAudit;
import io.github.thebusybiscuit.slimefun4.api.SlimefunAddon;
import io.github.thebusybiscuit.slimefun4.core.guide.options.SlimefunGuideSettings;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.libraries.paperlib.PaperLib;
import lombok.Getter;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.AdvancedPie;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.yaml.snakeyaml.error.YAMLException;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;

public class Networks extends JavaPlugin implements SlimefunAddon {

    private static final String DEFAULT_LANGUAGE = "en-US";
    private static Networks instance;
    // Fresh per plugin startup: old callbacks retain a retired generation, never
    // authority from a future reload or a maintenance-only boot.
    private static volatile DrawerStartupGeneration drawerStartupGeneration;

    @Getter
    private static DataSource dataSource;

    @Getter
    private static QueryQueue queryQueue;

    /** Kept under its historical name for binary compatibility with existing integrations. */
    @Getter
    private static BukkitRunnable autoSaveThread;

    @Getter
    private static CompatibilityReport compatibilityReport;

    private static MinecraftVersion minecraftVersion = MinecraftVersion.UNKNOWN;
    private ConfigManager configManager;
    private ListenerManager listenerManager;
    private SupportedPluginManager supportedPluginManager;
    private LocalizationService localizationService;
    private long slimefunTickCount;
    private boolean startupComplete;
    private boolean ordinaryStartupSelected;
    private String startupStage = "not started";
    private DrawerMaintenanceCoordinator drawerMaintenance;

    public static ConfigManager getConfigManager() {
        return Networks.getInstance().configManager;
    }

    public static Networks getInstance() {
        return Networks.instance;
    }

    /** Read-only expansion admission. Never resolve a chunk, Bukkit API or SQL from this check. */
    public static boolean isDrawerRuntimeActive() {
        DrawerStartupGeneration generation = drawerStartupGeneration;
        return generation != null && generation.isRuntimeActive();
    }

    /** One ordinary database constructor per selected, current primary-thread startup. */
    public static BooleanSupplier claimDrawerDatabaseStartup() throws SQLException {
        Networks owner = instance;
        DrawerStartupGeneration generation = drawerStartupGeneration;
        if (owner == null || generation == null || !owner.ordinaryStartupSelected
            || !Bukkit.isPrimaryThread() || !owner.isEnabled()
            || Bukkit.getPluginManager().getPlugin("Networks") != owner
            || !generation.claimOrdinaryDatabaseOpen()) {
            throw new SQLException("Networks ordinary database startup permit unavailable");
        }
        return () -> instance == owner && drawerStartupGeneration == generation
            && generation.isOrdinaryDatabaseOpening() && Bukkit.isPrimaryThread()
            && owner.isEnabled() && Bukkit.getPluginManager().getPlugin("Networks") == owner;
    }

    /** Read-only identity of a maintenance-only boot, never a gameplay admission. */
    public static boolean isDrawerMaintenanceOnly() {
        DrawerStartupGeneration generation = drawerStartupGeneration;
        return generation != null && generation.isMaintenanceCurrent();
    }

    @NotNull
    public static PluginManager getPluginManager() {
        return Networks.getInstance().getServer().getPluginManager();
    }

    public static SupportedPluginManager getSupportedPluginManager() {
        return Networks.getInstance().supportedPluginManager;
    }

    public static LocalizationService getLocalizationService() {
        return Networks.getInstance().localizationService;
    }

    public static ListenerManager getListenerManager() {
        return Networks.getInstance().listenerManager;
    }

    public static long getSlimefunTickCount() {
        return getInstance().slimefunTickCount;
    }

    @Override
    public void onEnable() {
        DrawerStartupGeneration generation = new DrawerStartupGeneration();
        drawerStartupGeneration = generation;
        getLogger().info("✦ 🔗 Loading Networks... ✦ | Maintained by wickidcow | Report issues: " + getBugTrackerURL());
        instance = this;
        ID.beginStartup();
        startupComplete = false;
        ordinaryStartupSelected = false;
        NetworksDoctor.resetRuntimeState();
        TransferAudit.reset();

        try {
            // Inspect the saved policy before any configuration or language publication.
            LocalizationService.clearRuntimeCache();
            startupStage = "checking Slimefun core and runtime compatibility";
            compatibilityReport = RuntimeCompatibility.inspect(this);
            logCompatibility(compatibilityReport);
            if (!compatibilityReport.isSupported()) {
                getLogger().severe(
                    "Networks cannot start on this runtime. Correct the errors above or use the explicit unsupported-runtime override.");
                getServer().getPluginManager().disablePlugin(this);
                return;
            }

             // Do not instantiate SupportedPluginManager before maintenance
            // selection: its constructor schedules deferred integration tasks.
            // A maintenance-only boot must not schedule *any* normal workers.
            // A PENDING core numeric pass is not permission to launch normal
            // drawers. Enter a separate maintenance-only startup that publishes
            // sterile item definitions and retains its exclusive SQLite lease.
            // An operator can request this mode for the *next restart* to run
            // an initial /sf doctor rp sync/refresh without ordinary gameplay.
            startupStage = "inspecting core Networks drawer maintenance checkpoint";
            drawerMaintenance = DrawerMaintenanceCoordinator.enterIfNeeded(
                this, generation, getConfig().getBoolean("database.doctor-maintenance-only", false),
                () -> {
                    loadLanguage(false);
                    environmentCheck();
                });
            if (drawerMaintenance != null) {
                startupStage = "maintenance-only";
                getLogger().warning("Networks is running in drawer Doctor maintenance-only mode. "
                    + "Ordinary gameplay, Cargo, menus, tickers and automatic saves remain OFF. "
                    + "Run the confirmed Slimefun Doctor pass on the console. "
                    + "After verification, stop the server, turn off database.doctor-maintenance-only "
                    + "and restart before admitting players.");
                return;
            }

            ordinaryStartupSelected = true;
            startupStage = "loading configuration and language";
            saveDefaultConfig();
            loadLanguage(true);
            // Compatibility inspection already loaded the pre-migration config.
            // Read the normal-startup defaults/migrations after they are saved.
            reloadConfig();
            superHead();
            environmentCheck();
            getLogger().info(getLocalizationService().getString("messages.startup.loaded-language"));
            getLogger().info(getLocalizationService().getString("messages.startup.getting-config"));
            getLogger().info(getLocalizationService().getString("messages.startup.trying-auto-update"));

            startupStage = "configuring controller runtime safety";
            NetworkController.configureRuntimeSafety(this);

            startupStage = "detecting optional integrations";
            supportedPluginManager = new SupportedPluginManager();

            if (configManager.isNetworksExpansionEnabled()) {
                startupStage = "preparing known Networks drawer item serialization";
                DataSource.prepareTemplateCodec();
                if (!generation.beginOrdinaryDatabaseStartup()) {
                    throw new IllegalStateException("Networks cannot reserve its ordinary database startup");
                }
                startupStage = "starting the ordered drawer database worker";
                getLogger().info(getLocalizationService().getString("messages.startup.creating-query-queue"));
                queryQueue = new QueryQueue();
                queryQueue.startThread();

                startupStage = "opening CargoStorageUnits.db";
                getLogger().info(getLocalizationService().getString("messages.startup.connecting-database"));
                dataSource = new DataSource();
                startupStage = "verifying ordered drawer amount recovery";
                DataStorage.replayRecoveryJournal();
                DataStorage.requireStartupRecoveryComplete(15_000L);
                startAutoSave();
            } else {
                getLogger().info(
                    "Networks Expansion is disabled by configuration. Running with original Networks features only; "
                        + "Expansion data is preserved and its database services will not be started.");
            }

            startupStage = "registering Networks items and integrations";
            getLogger().info(getLocalizationService().getString("messages.startup.registering-items"));
            SetupUtil.setupAll();
            NetworkObject.startSharedTicker();

            startupStage = "registering listeners";
            getLogger().info(getLocalizationService().getString("messages.startup.registering-listeners"));
            listenerManager = new ListenerManager();

            startupStage = "registering commands";
            getLogger().info(getLocalizationService().getString("messages.startup.registering-commands"));
            PluginCommand command = getCommand("networks");
            if (command == null) {
                throw new IllegalStateException("The networks command is missing from plugin.yml.");
            }
            NetworksMain executor = new NetworksMain();
            command.setExecutor(executor);
            command.setTabCompleter(executor);

            startupStage = "starting metrics and maintenance services";
            setupMetrics();
            startMaintenanceTasks();

            AdminDebuggable.load();
            LegacyDoctorBridge.register(this);

            if (configManager.isNetworksExpansionEnabled()) {
                SlimefunGuideSettings.addOption(GridNewStyleCustomAmountGuideOption.instance());
                Bukkit.getScheduler().runTaskLater(this, Keybinds::distinctAll, 1L);
                ID.fetchId();
                Keybinds.fetchScripts();
            }

            // Never publish normal expansion callbacks while item definitions,
            // private SQL hydration, integration setup or listeners are incomplete.
            // A maintenance-only generation must be retired and restarted instead
            // of promoting its old grant/lease to an ordinary runtime.
            if (configManager.isNetworksExpansionEnabled()
                && (dataSource == null || !dataSource.isDrawerRuntimeReady())) {
                throw new IllegalStateException("Networks private drawer runtime is not ready");
            }
            boolean admitted = configManager.isNetworksExpansionEnabled()
                ? generation.publishDatabaseRuntime() : generation.publishRuntime();
            if (!admitted) {
                throw new IllegalStateException("Networks startup generation cannot enter runtime");
            }
            startupComplete = true;
            startupStage = "complete";
            getLogger().info(getLocalizationService().getString("messages.startup.enabled-successfully"));
        } catch (ClassNotFoundException | SQLException exception) {
            failStartup(exception);
        } catch (RuntimeException | LinkageError exception) {
            failStartup(exception);
        }
    }

    @Override
    public void onDisable() {
        DrawerStartupGeneration generation = drawerStartupGeneration;
        // A failed or retired maintenance generation must not be mistaken for
        // an ordinary boot during shutdown.
        boolean wasMaintenanceOnly = !ordinaryStartupSelected
            || (generation != null && generation.isMaintenanceCurrent());
        if (generation != null) generation.retireStopping();
        DrawerMaintenanceCoordinator maintenance = drawerMaintenance;
        if (maintenance != null) {
            maintenance.stopAndClose();
            drawerMaintenance = null;
        }
        // Seal new expansion-drawer events before ticker shutdown and before
        // draining the query queue; already claimed writer receipts still settle.
        DataSource owned = dataSource;
        if (owned != null) owned.retireDrawerGameplayAdmission();
        LegacyDoctorBridge.unregister(this);
        if (configManager != null) {
            NetworkObject.stopSharedTicker();
        }

        if (autoSaveThread != null) {
            autoSaveThread.cancel();
            autoSaveThread = null;
        }

        try {
            if (localizationService != null) {
                getLogger().info(getLocalizationService().getString("messages.shutdown.saving-config"));
            }
            if (!wasMaintenanceOnly && configManager != null && configManager.isNetworksExpansionEnabled()) {
                ID.saveId();
            }
            if (!wasMaintenanceOnly && configManager != null) {
                configManager.saveAll();
            }
        } catch (Throwable throwable) {
            Debug.trace(throwable);
        }

        if (dataSource != null && queryQueue != null && queryQueue.isAcceptingTasks()) {
            try {
                DataStorage.saveAmountChange();
                DataStorage.checkpointPendingChangesForShutdown();
            } catch (RuntimeException exception) {
                Debug.trace(exception);
            }
        }

        boolean databaseWorkerStopped = true;
        if (queryQueue != null) {
            long timeoutMillis = Math.max(1000L, getConfig().getLong("database.shutdown-timeout-seconds", 15L) * 1000L);
            int pending = queryQueue.getTaskAmount();
            if (pending > 0) {
                getLogger().info("Waiting for " + pending + " Networks database task(s) to finish.");
            }
            boolean drained = queryQueue.shutdown(timeoutMillis);
            databaseWorkerStopped = !queryQueue.isWorkerRunning();
            if (!drained) {
                getLogger().warning("Networks database shutdown exceeded its drain deadline. "
                    + "Unstarted tasks were cancelled to prevent writes after disable.");
            }
            if (!databaseWorkerStopped) {
                getLogger().severe("Networks database worker did not stop after interruption. "
                    + "The SQLite connection will not be closed concurrently; make a backup before restarting.");
            }
        }

        if (dataSource != null && databaseWorkerStopped) {
            // A worker journal merge may overtake the pre-drain checkpoint.
            // Cancelled tasks also skip their completion callbacks. Only after
            // the worker stops is it safe to checkpoint all remaining receipts.
            try {
                DataStorage.checkpointPendingChangesForShutdown();
            } catch (RuntimeException exception) {
                getLogger().severe("Networks could not write the final drawer recovery checkpoint.");
                Debug.trace(exception);
            }
            dataSource.close();
            dataSource = null;
        }
        if (databaseWorkerStopped) {
            queryQueue = null;
        }
        SupportedPluginManager.shutdown();
        DataStorage.clearRuntimeCache();
        // Compatibility and drawer admission can fail before loadLanguage creates the config.
        // Both NetworkRoot and the pusher's SoftCellBannable read static thresholds from it.
        // Keep cleanup for partially started runtimes that got as far as configuration.
        if (configManager != null) {
            NetworkStorage.clear();
            NetworkController.getNetworks().clear();
            NetworkController.getRecords().clear();
            NetworkController.getRecordFlow().clear();
            NetworkController.getCrayons().clear();
            NetworkController.resetRuntimeSafety();
            AbstractNetworkPusher.resetRuntimeState();
            NetworkTransferUtils.resetRuntimeSafety();
        }

        if (localizationService != null) {
            getLogger().info(getLocalizationService().getString("messages.shutdown.saved-all-data"));
            getLogger().info(getLocalizationService().getString("messages.shutdown.disabled-successfully"));
        } else if (startupComplete) {
            getLogger().info("Networks disabled.");
        }
        startupComplete = false;
        startupStage = "disabled";
        ordinaryStartupSelected = false;
        listenerManager = null;
        supportedPluginManager = null;
        configManager = null;
        localizationService = null;
        compatibilityReport = null;
        minecraftVersion = MinecraftVersion.UNKNOWN;
        slimefunTickCount = 0L;
        LocalizationService.clearRuntimeCache();
        NetworksDoctor.resetRuntimeState();
        TransferAudit.reset();
        instance = null;
        drawerStartupGeneration = null;
    }

    private void failStartup(@NotNull Throwable throwable) {
        DrawerStartupGeneration generation = drawerStartupGeneration;
        if (generation != null) generation.retireFailed();
        DataSource owned = dataSource;
        if (owned != null) owned.retireDrawerGameplayAdmission();
        getLogger().log(
            Level.SEVERE,
            "Networks failed during " + startupStage + ". The plugin is disabling and will preserve existing world/data formats.",
            throwable);
        getServer().getPluginManager().disablePlugin(this);
    }

    private void loadLanguage(boolean writable) {
        getLogger().info("Loading language");
        configManager = new ConfigManager(writable);
        localizationService = new LocalizationService(this, "lang", writable);
        String language = configManager.getLanguage();
        try {
            localizationService.addLanguage(language);
            getLogger().info("Language " + language + " loaded successfully.");
        } catch (ClassCastException | IllegalArgumentException | YAMLException exception) {
            if (!writable) {
                throw new IllegalStateException("Cannot read maintenance language without modifying it", exception);
            }
            getLogger().log(Level.WARNING, "Failed to load language " + language, exception);
        }

        if (!DEFAULT_LANGUAGE.equals(language)) {
            localizationService.addDefaultLanguage(DEFAULT_LANGUAGE);
            getLogger().info("Default language " + DEFAULT_LANGUAGE + " loaded successfully.");
        }
    }

    private void logCompatibility(@NotNull CompatibilityReport report) {
        getLogger().info("Compatibility target: " + report.getCoreVariant().getDisplayName()
            + " " + report.getCoreVersion()
            + ", Minecraft " + report.getMinecraftVersion()
            + ", Java " + report.getJavaFeature());
        for (String warning : report.getWarnings()) {
            getLogger().warning(warning);
        }
    }

    private void startAutoSave() {
        getLogger().info(getLocalizationService().getString("messages.startup.creating-auto-save-thread"));
        autoSaveThread = new BukkitRunnable() {
            @Override
            public void run() {
                if (queryQueue != null && queryQueue.isAcceptingTasks()) {
                    DataStorage.saveAmountChange();
                }
            }
        };
        int seconds = getConfig().getInt("drawer-auto-save-period");
        seconds = seconds <= 0 ? 300 : seconds;
        long period = 20L * seconds;
        autoSaveThread.runTaskTimer(this, 2L * period, period);
    }

    private void startMaintenanceTasks() {
        long tickRate = Math.max(1L, Slimefun.getTickerTask().getTickRate());
        Bukkit.getScheduler().runTaskTimer(this, () -> slimefunTickCount++, 1L, tickRate);

        long doctorPeriod = Math.max(200L, getConfig().getLong("doctor.auto-scan-period-ticks", 1200L));
        int doctorBudget = Math.max(1, getConfig().getInt("doctor.max-auto-scan-entries", 512));
        if (getConfig().getBoolean("doctor.auto-repair-stale-runtime-state", true)) {
            Bukkit.getScheduler().runTaskTimer(this, () -> {
                try {
                    var report = NetworksDoctor.runAutomaticRepair(doctorBudget);
                    if (report.getRepairedEntries() > 0 || report.getFailures() > 0) {
                        getLogger().info("Networks Doctor scanned " + report.getScannedEntries()
                            + " entry/entries and repaired " + report.getRepairedEntries()
                            + "; failures=" + report.getFailures());
                    }
                } catch (RuntimeException exception) {
                    getLogger().log(Level.WARNING, "Automatic Networks Doctor pass failed.", exception);
                }
            }, doctorPeriod, doctorPeriod);
        }

        Bukkit.getScheduler().runTaskTimer(
            this,
            () -> NetworkController.getRecords().values().forEach(ItemFlowRecord::gc),
            tickRate,
            tickRate);
    }

    public void superHead() {
        List<String> superHead = getLocalizationService().getStringList("messages.super-head");
        for (String line : superHead) {
            getLogger().info(line);
        }
    }

    public void environmentCheck() {
        try {
            minecraftVersion = MinecraftVersion.current();
        } catch (NoClassDefFoundError | NoSuchFieldError error) {
            for (int i = 0; i < 20; i++) {
                getLogger().severe(getLocalizationService().getString("messages.depend.suggest-download-newer-slimefun"));
            }
        }

        if (minecraftVersion == MinecraftVersion.UNKNOWN) {
            int major = PaperLib.getMinecraftVersion();
            int minor = PaperLib.getMinecraftPatchVersion();
            minecraftVersion = MinecraftVersion.of(major, minor);
        }
    }

    public void setupIntegrations() {
        if (supportedPluginManager.isSlimeHud()) {
            getLogger().info(getLocalizationService().getString("messages.integrations.found-slimehud"));
            try {
                HudCallbacks.setup();
            } catch (RuntimeException | LinkageError exception) {
                getLogger().warning(getLocalizationService().getString("messages.integrations.not-found-slimehud"));
                supportedPluginManager.disableOptionalIntegration("SlimeHUD", exception);
            }
        }
        if (supportedPluginManager.isNetheopoiesis()) {
            getLogger().info(getLocalizationService().getString("messages.integrations.found-netheopoiesis"));
            try {
                NetheoPlants.setup();
            } catch (RuntimeException | LinkageError exception) {
                getLogger().warning(getLocalizationService().getString("messages.integrations.not-found-netheopoiesis"));
                supportedPluginManager.disableOptionalIntegration("Netheopoiesis", exception);
            }
        }
    }

    public MinecraftVersion getMCVersion() {
        return minecraftVersion;
    }

    public void setupMetrics() {
        try {
            Metrics metrics = new Metrics(this, 13644);
            AdvancedPie networksChart = new AdvancedPie("networks", () -> {
                Map<String, Integer> networksMap = new HashMap<>();
                networksMap.put("Number of networks", NetworkController.getNetworks().size());
                return networksMap;
            });
            metrics.addCustomChart(networksChart);
        } catch (RuntimeException | LinkageError exception) {
            getLogger().log(Level.WARNING, "bStats metrics could not start; Networks will continue without metrics.", exception);
        }
    }

    @NotNull
    @Override
    public JavaPlugin getJavaPlugin() {
        return this;
    }

    @Nullable
    @Override
    public String getBugTrackerURL() {
        return "https://github.com/wickidcow/SF_NetworksExp/issues";
    }

    @NotNull
    public String getWikiURL() {
        return "https://github.com/wickidcow/SF_NetworksExp#readme";
    }

    public void debug(String message) {
        if (getConfigManager().isDebug()) {
            getLogger().warning("[DEBUG] " + message);
        }
    }
}

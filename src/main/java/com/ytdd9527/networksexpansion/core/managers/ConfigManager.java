package com.ytdd9527.networksexpansion.core.managers;

import com.balugaq.netex.utils.Debug;
import com.balugaq.netex.utils.Lang;
import io.github.sefiraat.networks.Networks;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import javax.annotation.ParametersAreNonnullByDefault;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;

public class ConfigManager {

    private static final String LEGACY_CONFIG_VERSION_1_0 = "2.1.112-legacy-1.0";
    private static final String LEGACY_CONFIG_VERSION_1_1 = "2.1.112-legacy-1.1";

    private boolean warnedAsyncTickerOverride;
    private final boolean writable;

    public ConfigManager() {
        this(true);
    }

    public ConfigManager(boolean writable) {
        this.writable = writable;
        if (writable) {
            setupDefaultConfig();
        }
    }

    private void setupDefaultConfig() {
        // config.yml
        final Networks plugin = Networks.getInstance();
        final InputStream inputStream = plugin.getResource("config.yml");
        final File existingFile = new File(plugin.getDataFolder(), "config.yml");

        if (inputStream == null) {
            return;
        }

        final Reader reader = new InputStreamReader(inputStream);
        final FileConfiguration resourceConfig = YamlConfiguration.loadConfiguration(reader);
        final FileConfiguration existingConfig = YamlConfiguration.loadConfiguration(existingFile);

        migrateStockPerformanceDefaults(existingConfig);

        for (String key : resourceConfig.getKeys(false)) {
            checkKey(existingConfig, resourceConfig, key);
        }

        // This distribution is English-only and never replaces its own JAR.
        existingConfig.set("language", "en-US");
        existingConfig.set("auto-update", false);

        try {
            existingConfig.save(existingFile);
        } catch (IOException e) {
            Debug.trace(e);
        }
    }

    /**
     * Migrates only the old bundled performance values. Administrator tuning is preserved.
     */
    private void migrateStockPerformanceDefaults(@NotNull FileConfiguration existingConfig) {
        if (!LEGACY_CONFIG_VERSION_1_0.equals(existingConfig.getString("config-version"))) {
            return;
        }

        migrateStockInt(existingConfig, "items.NTW_EXPANSION_LINE_TRANSFER.max-targets-per-tick", 16, 8);
        migrateStockInt(existingConfig, "items.NTW_EXPANSION_LINE_TRANSFER_GRABBER.max-targets-per-tick", 16, 12);
        migrateStockInt(existingConfig, "items.NTW_EXPANSION_LINE_TRANSFER_PLUS.max-targets-per-tick", 16, 8);
        migrateStockInt(existingConfig, "items.NTW_EXPANSION_LINE_TRANSFER_PLUS_GRABBER.max-targets-per-tick", 16, 12);
        existingConfig.set("config-version", LEGACY_CONFIG_VERSION_1_1);
    }

    private void migrateStockInt(
        @NotNull FileConfiguration existingConfig,
        @NotNull String path,
        int oldStockValue,
        int newStockValue
    ) {
        if (existingConfig.getInt(path, Integer.MIN_VALUE) == oldStockValue) {
            existingConfig.set(path, newStockValue);
        }
    }

    @ParametersAreNonnullByDefault
    private void checkKey(FileConfiguration existingConfig, FileConfiguration resourceConfig, String key) {
        final Object currentValue = existingConfig.get(key);
        final Object newValue = resourceConfig.get(key);
        if (newValue instanceof ConfigurationSection section) {
            for (String sectionKey : section.getKeys(false)) {
                checkKey(existingConfig, resourceConfig, key + "." + sectionKey);
            }
        } else if (currentValue == null) {
            existingConfig.set(key, newValue);
        }
    }

    public boolean isAutoUpdate() {
        return Networks.getInstance().getConfig().getBoolean("auto-update", false);
    }

    public boolean isDebug() {
        return Networks.getInstance().getConfig().getBoolean("debug", false);
    }

    /**
     * Controls whether the bundled Networks Expansion content is registered.
     * This is intentionally a startup-only setting because Slimefun items cannot
     * be safely registered or unregistered while the server is running.
     */
    public boolean isNetworksExpansionEnabled() {
        return Networks.getInstance().getConfig().getBoolean("features.networks-expansion.enabled", true);
    }

    /**
     * Enables the native topology inspector inside the classic Network Monitor.
     *
     * <p>This is a read-only view of the controller's current NetworkRoot. The manual refresh button may mark the
     * owning controller dirty so the next Slimefun tick performs a real neighbour rediscovery.</p>
     */
    public boolean isNetworkMonitorInspectorEnabled() {
        return Networks.getInstance().getConfig().getBoolean("features.network-monitor-inspector.enabled", true);
    }

    public boolean isNetworkMonitorHighlightEnabled() {
        return Networks.getInstance().getConfig().getBoolean(
            "features.network-monitor-inspector.highlight-connected-nodes", true);
    }

    public int getNetworkMonitorHighlightSeconds() {
        final int configured = Networks.getInstance().getConfig().getInt(
            "features.network-monitor-inspector.highlight-seconds", 10);
        return Math.max(1, Math.min(configured, 30));
    }

    /**
     * Returns whether one optional Networks Expansion subsystem should register.
     * The master Expansion switch always wins, and every subfeature defaults to
     * enabled so existing installations keep their current behavior after upgrade.
     */
    public boolean isNetworksExpansionFeatureEnabled(@NotNull String feature) {
        return isNetworksExpansionEnabled()
            && Networks.getInstance().getConfig().getBoolean("features.networks-expansion." + feature, true);
    }

    public @NotNull String getLanguage() {
        return "en-US";
    }

    public boolean isForceCheckLore() {
        return Networks.getInstance().getConfig().getBoolean("rpg-fix.force-check-lore", false);
    }

    public int getPersistentThreshold() {
        return Networks.getInstance().getConfig().getInt("speed-up.persistent-threshold", 15);
    }

    public int getCacheMissThreshold() {
        return Networks.getInstance().getConfig().getInt("speed-up.cache-miss-threshold", 15);
    }

    public int getReduceMs() {
        return Networks.getInstance().getConfig().getInt("speed-down.reduce-ms", 8000);
    }

    public int getTransportMissThreshold() {
        return Networks.getInstance().getConfig().getInt("speed-down.transport-miss-threshold", 120);
    }

    /**
     * Keeps dense lines from waking all of their expensive transport searches
     * on the same server tick when an interval greater than one is configured.
     * The old zero-phase behavior remains available for compatibility.
     */
    public boolean isTransferTickStaggerEnabled() {
        return Networks.getInstance().getConfig().getBoolean(
            "stability.transfer-tick-stagger.enabled", true);
    }

    public long getRecordGCThreshold() {
        return Networks.getInstance().getConfig().getLong("record-gc.threshold", 131072);
    }

    public long getRecordGCDeadline() {
        return Networks.getInstance().getConfig().getLong("record-gc.deadline", 120000);
    }

    public boolean isSoftCellBan() {
        return Networks.getInstance().getConfig().getBoolean("speed-up.soft-cell-ban", false);
    }

    public int getSoftCellBanThreshold() {
        return Networks.getInstance().getConfig().getInt("speed-up.soft-cell-ban-threshold", 0);
    }

    public boolean isBanQuantumInQuantum() {
        return Networks.getInstance().getConfig().getBoolean("ban-quantum-in-quantum", false);
    }

    public boolean useBukkitItemComparison() {
        return Networks.getInstance().getConfig().getBoolean("use-bukkit-item-comparison", false);
    }

    public int getInt(@NotNull String path) {
        return getInt(path, 0);
    }

    public int getInt(@NotNull String path, int defaultValue) {
        return Networks.getInstance().getConfig().getInt(path, defaultValue);
    }

    public long getLong(@NotNull String path) {
        return getLong(path, 0);
    }

    public long getLong(@NotNull String path, long defaultValue) {
        return Networks.getInstance().getConfig().getLong(path, defaultValue);
    }

    public void set(@NotNull String path, @NotNull Object value) {
        if (!writable) {
            throw new IllegalStateException("Networks maintenance configuration is read-only");
        }
        Networks.getInstance().getConfig().set(path, value);
    }

    public void saveAll() {
        Networks.getInstance().getLogger().info(Lang.getString("messages.save-all"));
    }

    public boolean isDisableProfileCheck() {
        return Networks.getInstance().getConfig().getBoolean("disable-profile-check", false);
    }

    public boolean isFastInteractQuantum() {
        return Networks.getInstance().getConfig().getBoolean("fast-interact-quantum", false);
    }

    /**
     * Runs inventory, entity, event, and world-facing machine ticks on the server-owned thread.
     * This is the safe default for Paper 1.21.11+ and for Slimefun Legacy's region scheduler.
     */
    public boolean useSynchronizedMachineTickers() {
        final boolean configured = Networks.getInstance().getConfig().getBoolean(
            "compatibility.synchronized-machine-tickers", true);
        if (!configured && !warnedAsyncTickerOverride) {
            warnedAsyncTickerOverride = true;
            Networks.getInstance().getLogger().warning(
                "compatibility.synchronized-machine-tickers=false is unsafe on modern Paper/Slimefun cores. "
                    + "Networks will keep inventory and world-facing tickers synchronized to prevent item loss and async API errors.");
        }
        return true;
    }
}

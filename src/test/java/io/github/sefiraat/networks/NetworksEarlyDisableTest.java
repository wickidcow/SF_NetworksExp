package io.github.sefiraat.networks;

import com.ytdd9527.networksexpansion.core.managers.ConfigManager;
import com.ytdd9527.networksexpansion.utils.databases.DrawerMaintenanceCoordinator;
import com.ytdd9527.networksexpansion.utils.databases.DrawerStartupGeneration;
import io.github.sefiraat.networks.compatibility.CompatibilityReport;
import io.github.sefiraat.networks.compatibility.CoreVariant;
import io.github.sefiraat.networks.compatibility.RuntimeCompatibility;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NetworksEarlyDisableTest {
    private Networks plugin;

    @BeforeEach
    void setup() {
        MockBukkit.mock();
        plugin = mock(Networks.class);
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        doCallRealMethod().when(plugin).onDisable();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void refusedCheckpointDisablesBeforeConfigWithoutInitializingNetworkRoot() {
        Logger logger = mock(Logger.class);
        Server server = mock(Server.class);
        PluginManager manager = mock(PluginManager.class);
        when(plugin.getLogger()).thenReturn(logger);
        when(plugin.getServer()).thenReturn(server);
        when(server.getPluginManager()).thenReturn(manager);
        doCallRealMethod().when(plugin).onEnable();
        doAnswer(invocation -> {
            assertNull(Networks.getConfigManager());
            plugin.onDisable();
            return null;
        }).when(manager).disablePlugin(plugin);

        CompatibilityReport report = mock(CompatibilityReport.class);
        when(report.isSupported()).thenReturn(true);
        when(report.getCoreVariant()).thenReturn(CoreVariant.SLIMEFUN_LEGACY);
        var unavailable = new IllegalStateException("Networks core maintenance checkpoint is unavailable");
        try (var runtime = mockStatic(RuntimeCompatibility.class);
             var drawers = mockStatic(DrawerMaintenanceCoordinator.class);
             var storage = mockStatic(NetworkStorage.class, CALLS_REAL_METHODS)) {
            runtime.when(() -> RuntimeCompatibility.inspect(plugin)).thenReturn(report);
            drawers.when(() -> DrawerMaintenanceCoordinator.enterIfNeeded(
                same(plugin), any(DrawerStartupGeneration.class), eq(false), any(Runnable.class)))
                .thenThrow(unavailable);

            plugin.onEnable();

            verify(logger).log(eq(Level.SEVERE), contains("maintenance checkpoint"), same(unavailable));
            verify(manager).disablePlugin(plugin);
            verify(plugin).getConfig();
            verify(plugin, never()).saveDefaultConfig();
            storage.verifyNoInteractions();
            assertNull(Networks.getInstance());
            assertNull(Networks.getCompatibilityReport());
            assertFalse(Networks.isDrawerRuntimeActive());
        }
    }

    @Test
    void partialStartupWithConfigStillClearsGameplayState() throws ReflectiveOperationException {
        var instance = Networks.class.getDeclaredField("instance");
        instance.setAccessible(true);
        var config = Networks.class.getDeclaredField("configManager");
        config.setAccessible(true);
        config.set(plugin, mock(ConfigManager.class));
        try (var storage = mockStatic(NetworkStorage.class, CALLS_REAL_METHODS)) {
            instance.set(null, plugin);
            plugin.onDisable();
            storage.verify(NetworkStorage::clear);
            assertNull(config.get(plugin));
            assertNull(Networks.getInstance());
        } finally {
            instance.set(null, null);
        }
    }
}

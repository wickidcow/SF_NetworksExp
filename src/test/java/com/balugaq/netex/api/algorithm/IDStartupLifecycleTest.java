package com.balugaq.netex.api.algorithm;

import com.ytdd9527.networksexpansion.core.managers.ConfigManager;
import io.github.sefiraat.networks.Networks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class IDStartupLifecycleTest {
    @AfterEach
    void resetLifecycle() {
        ID.beginStartup();
    }

    @Test
    void earlyDisableAndFailedLoadDoNotWriteConfig() {
        Networks owner = mock(Networks.class);
        ConfigManager config = mock(ConfigManager.class);
        try (MockedStatic<Networks> plugin = mockStatic(Networks.class)) {
            plugin.when(Networks::getInstance).thenReturn(owner);
            plugin.when(Networks::getConfigManager).thenReturn(config);
            ID.beginStartup();
            ID.saveId();
            verifyNoInteractions(config);
            when(config.getLong("id", 0L)).thenThrow(new IllegalStateException("read failed"));
            assertThrows(IllegalStateException.class, ID::fetchId);
            ID.saveId();
            verify(config, never()).set(anyString(), any());
        }
    }

    @Test
    void normalSaveAndSameInstanceRestartRequireFreshLoad() {
        Networks owner = mock(Networks.class);
        ConfigManager config = mock(ConfigManager.class);
        try (MockedStatic<Networks> plugin = mockStatic(Networks.class)) {
            plugin.when(Networks::getInstance).thenReturn(owner);
            plugin.when(Networks::getConfigManager).thenReturn(config);
            when(config.getLong("id", 0L)).thenReturn(847L, 848L);
            ID.beginStartup();
            ID.fetchId();
            assertEquals(848L, ID.nextId());
            ID.saveId();
            verify(config).set("id", 848L);
            ID.beginStartup();
            ID.saveId();
            verify(config, times(1)).set("id", 848L);
            ID.fetchId();
            assertEquals(849L, ID.nextId());
            ID.saveId();
            verify(config).set("id", 849L);
        }
    }

    @Test
    void replacedOrMissingOwnerAndFailedReloadCannotSavePriorCounter() {
        Networks owner = mock(Networks.class);
        Networks replacement = mock(Networks.class);
        ConfigManager config = mock(ConfigManager.class);
        try (MockedStatic<Networks> plugin = mockStatic(Networks.class)) {
            plugin.when(Networks::getInstance).thenReturn(owner);
            plugin.when(Networks::getConfigManager).thenReturn(config);
            when(config.getLong("id", 0L)).thenReturn(51L).thenThrow(new IllegalStateException("reload failed"));
            ID.beginStartup();
            ID.fetchId();
            assertEquals(52L, ID.nextId());
            plugin.when(Networks::getInstance).thenReturn(replacement);
            ID.saveId();
            plugin.when(Networks::getInstance).thenReturn((Networks) null);
            ID.saveId();
            plugin.when(Networks::getInstance).thenReturn(owner);
            assertThrows(IllegalStateException.class, ID::fetchId);
            ID.saveId();
            verify(config, never()).set(anyString(), any());
        }
    }
}

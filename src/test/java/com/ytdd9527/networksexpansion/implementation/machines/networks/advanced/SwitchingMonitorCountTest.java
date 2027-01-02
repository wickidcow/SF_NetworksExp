package com.ytdd9527.networksexpansion.implementation.machines.networks.advanced;

import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.managers.SupportedPluginManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class SwitchingMonitorCountTest {
    @Test
    void compactLabelsMustNotDiscardItemsAndOldLabelsStillComeOff() {
        try (var networks = mockStatic(Networks.class);
             var integrations = mockStatic(SupportedPluginManager.class)) {
            Networks plugin = mock(Networks.class);
            when(plugin.getName()).thenReturn("Networks");
            when(plugin.namespace()).thenReturn("networks");
            networks.when(Networks::getInstance).thenReturn(plugin);
            integrations.when(SupportedPluginManager::getInstance).thenReturn(mock(SupportedPluginManager.class));
            String prefix = "Diamond" + SwitchingMonitor.SLASH;
            for (long count : new long[]{1024, 6400, 1_600_000_000L, 2_147_483_648L, 137_438_953_536L}) {
                String label = SwitchingMonitor.addSuffixAmount("Diamond", count);
                assertEquals(prefix + count, label);
                assertEquals("Diamond", SwitchingMonitor.removeSuffixAmount(label));
            }
            assertEquals(prefix + "2b", SwitchingMonitor.addSuffixAmount("Diamond", 2_000_000_000L));
            assertEquals("Diamond", SwitchingMonitor.removeSuffixAmount(prefix + "2b"));
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTemplateCodecTest {
    @Test void onlyTheKnownLegacyAliasIsInstalledAndConflictsAreNotOverwritten() {
        String alias = DrawerTemplateCodec.LEGACY_ALIAS;
        var previous = ConfigurationSerialization.getClassByAlias(alias);
        try {
            ConfigurationSerialization.unregisterClass(alias);
            DrawerTemplateCodec.registerLegacyAlias();
            assertSame(ItemStack.class, ConfigurationSerialization.getClassByAlias(alias));
            DrawerTemplateCodec.registerLegacyAlias();
            assertSame(ItemStack.class, ConfigurationSerialization.getClassByAlias(alias));
            // Reproduce the actual native failure: the alias is already
            // registered to the exact subclass but inherited deserialization
            // cannot be discovered by Bukkit's declared-method lookup.
            ConfigurationSerialization.registerClass(SlimefunItemStack.class, alias);
            assertSame(SlimefunItemStack.class, ConfigurationSerialization.getClassByAlias(alias));
            DrawerTemplateCodec.registerLegacyAlias();
            assertSame(ItemStack.class, ConfigurationSerialization.getClassByAlias(alias));
            ConfigurationSerialization.unregisterClass(alias);
            ConfigurationSerialization.registerClass(org.bukkit.Color.class, alias);
            assertThrows(IllegalStateException.class, DrawerTemplateCodec::registerLegacyAlias);
            assertSame(org.bukkit.Color.class, ConfigurationSerialization.getClassByAlias(alias));
        } finally {
            ConfigurationSerialization.unregisterClass(alias);
            if (previous != null) ConfigurationSerialization.registerClass(previous, alias);
        }
    }
}

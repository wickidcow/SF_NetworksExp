package io.github.sefiraat.networks.utils;

import com.balugaq.netex.api.data.ItemAmountWrapper;
import com.balugaq.netex.api.data.ItemWrapper;
import com.balugaq.netex.api.enums.MinecraftVersion;
import com.balugaq.netex.utils.DataComponentsCache;
import com.ytdd9527.networksexpansion.core.managers.ConfigManager;
import com.ytdd9527.networksexpansion.utils.itemstacks.ItemStackUtil;
import io.github.sefiraat.networks.Networks;
import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModernItemComparisonTest {
    private MockedStatic<Networks> networks;

    @BeforeEach
    void start() {
        MockBukkit.mock();
        networks = mockStatic(Networks.class);
        var config = mock(ConfigManager.class);
        var plugin = mock(Networks.class);
        networks.when(Networks::getConfigManager).thenReturn(config);
        networks.when(Networks::getInstance).thenReturn(plugin);
        when(plugin.getMCVersion()).thenReturn(MinecraftVersion.UNKNOWN);
        when(plugin.getName()).thenReturn("Networks");
        when(plugin.namespace()).thenReturn("networks");
    }

    @AfterEach
    void stop() {
        networks.close();
        MockBukkit.unmock();
    }

    @Test
    void unknownModernVersionStillUsesComponentsAndKeepsQuantityAndContainerGuards() {
        try (var items = mockStatic(ItemStackUtil.class)) {
            var first = mock(ItemStack.class);
            var second = mock(ItemStack.class);
            when(first.getType()).thenReturn(Material.DIAMOND);
            when(second.getType()).thenReturn(Material.DIAMOND);
            when(first.getAmount()).thenReturn(2);
            when(second.getAmount()).thenReturn(3, 1);
            items.when(() -> ItemStackUtil.asCraftItemStack(first)).thenReturn(first);
            items.when(() -> ItemStackUtil.asCraftItemStack(second)).thenReturn(second);
            when(first.matchesWithoutData(second, DataComponentsCache.EXCLUDE_LORE_AND_CMD, true)).thenReturn(true);
            assertFalse(StackUtils.itemsMatch(first, second, true, true, false));
            assertTrue(StackUtils.itemsMatch(first, second, true, true, false));
            assertFalse(StackUtils.itemsMatch(first, second, true, true, true));
            verify(first).matchesWithoutData(second, DataComponentsCache.EXCLUDE_LORE, true);
            verify(first, never()).getItemMeta();
            verify(second, never()).getItemMeta();
            for (var material : new Material[]{Material.RED_BUNDLE, Material.BUNDLE, Material.SHULKER_BOX}) {
                when(first.getType()).thenReturn(material);
                when(second.getType()).thenReturn(material);
                assertFalse(StackUtils.itemsMatch(first, second, true, false, false));
            }
        }
    }

    @Test
    void basePotionTypesCannotCollapseToOneItem() {
        var regular = mock(PotionMeta.class);
        var extended = mock(PotionMeta.class);
        when(regular.getBasePotionType()).thenReturn(PotionType.SWIFTNESS);
        when(extended.getBasePotionType()).thenReturn(PotionType.LONG_SWIFTNESS);
        assertTrue(StackUtils.canQuickEscapeMetaVariant(regular, extended));
        assertTrue(StackUtils.canQuickEscapeMetaVariant(extended, regular));
    }

    @Test
    void damageKeepsTheUnsignedHashBitsWithoutCloningMetadata() {
        var item = mock(ItemStack.class);
        when(item.getType()).thenReturn(Material.DIAMOND_SWORD);
        when(item.getAmount()).thenReturn(1);
        when(item.getDataOrDefault(DataComponentTypes.DAMAGE, 0)).thenReturn(65537, 65537, 0);
        var wrapped = new ItemWrapper(item, null);
        var counted = new ItemAmountWrapper(item, null, 1);
        int base = ((31 + Material.DIAMOND_SWORD.hashCode()) * 31 + 1) * 31;
        assertEquals((base + 1) * 31, wrapped.hashCode());
        assertEquals((base + 1) * 31, counted.hashCode());
        assertEquals(base * 31, wrapped.hashCode());
        verify(item, never()).getItemMeta();
    }
}

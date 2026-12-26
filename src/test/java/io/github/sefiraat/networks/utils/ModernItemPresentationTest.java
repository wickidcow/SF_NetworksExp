package io.github.sefiraat.networks.utils;

import com.balugaq.netex.utils.Lang;
import com.ytdd9527.networksexpansion.utils.TextUtil;
import com.ytdd9527.networksexpansion.utils.itemstacks.ItemStackUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModernItemPresentationTest {
    @BeforeEach
    void start() {
        MockBukkit.mock();
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    @Test
    void onlyRequestedLinesChangeAndRichTextSurvives() {
        var item = new ItemStack(Material.PAPER, 17);
        var meta = item.getItemMeta();
        var key = new NamespacedKey("fixture", "stock");
        meta.getPersistentDataContainer().set(key, PersistentDataType.LONG, 918273645L);
        var translated = Component.translatable("item.minecraft.paper")
            .color(TextColor.color(0x123456)).insertion("owner");
        meta.lore(List.of(translated));
        assertTrue(item.setItemMeta(meta));

        ItemStackUtil.addLoreToFirst(item, "header");
        ItemStackUtil.addLoresToLast(item, "one", "two");
        ItemStackUtil.replaceLore(item, 2, "after");
        ItemStackUtil.setLastLore(item, "§aOK");
        assertEquals("§aOK", ItemStackUtil.getLastLore(item));
        ItemStackUtil.removeLastLore(item);
        assertEquals(List.of(Component.text("header"), translated, Component.text("after")), item.getItemMeta().lore());
        assertEquals(17, item.getAmount());
        assertEquals(918273645L, item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.LONG));
    }

    @Test
    void offsetsAndListOverloadsKeepLegacyBehavior() {
        var item = new ItemStack(Material.PAPER);
        ItemStackUtil.replaceLore(item, 2, List.of("third"));
        assertEquals(List.of(Component.empty(), Component.empty(), Component.text("third")), item.getItemMeta().lore());
        ItemStackUtil.replaceLore(item, -1, List.of("reset"));
        ItemStackUtil.addLoreToLast(item, "tail");
        assertEquals(TextUtil.components(List.of("reset", "tail")), item.getItemMeta().lore());
        var altered = item.getItemMeta();
        altered.lore(List.of(Component.text("reset").insertion("other"), Component.text("tail")));
        assertFalse(ItemStackUtil.isLoreSame(item.getItemMeta(), altered));
    }

    @Test
    void allLegacyPrefixesAndParticleColorsRemainStable() throws ReflectiveOperationException {
        try (var lang = mockStatic(Lang.class)) {
            lang.when(() -> Lang.getString(anyString())).thenAnswer(call -> call.getArgument(0));
            assertEquals("§6", Theme.GOLD.toString());
            assertEquals("§x§2§1§5§8§8§f", Theme.MAIN.getPrefix());
            var getter = Theme.class.getMethod("getColor");
            assertEquals("net.md_5.bungee.api.ChatColor", getter.getReturnType().getName());
            for (Theme theme : Theme.values()) {
                assertEquals(getter.invoke(theme).toString(), theme.getPrefix());
                assertEquals(theme.getPrefix() + "item", Theme.applyThemeToString(theme, "item"));
                assertEquals(theme.getTextColor().value(), theme.getDustOptions(1).getColor().asRGB());
            }
        }
    }
}

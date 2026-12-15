package com.ytdd9527.networksexpansion.utils.databases;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DrawerMaintenanceProtectionTest {
    @Test void rejectsPreLoginForTheEntireMaintenanceBoot() {
        var event = mock(AsyncPlayerPreLoginEvent.class);
        new DrawerMaintenanceProtection().denyLogin(event);
        verify(event).disallow(eq(AsyncPlayerPreLoginEvent.Result.KICK_OTHER), any(Component.class));
    }

    @Test void storedDrawerIdentitiesAreProtectedWithoutLoadingOrUsingTheItemRegistry() {
        var guard = new DrawerMaintenanceProtection();
        var drawer = mock(Block.class);
        var other = mock(Block.class);
        var missing = mock(Block.class);
        var drawerLocation = new Location(null, 3, 4, 5);
        var otherLocation = new Location(null, 4, 4, 5);
        var missingLocation = new Location(null, 5, 4, 5);
        when(drawer.getLocation()).thenReturn(drawerLocation);
        when(other.getLocation()).thenReturn(otherLocation);
        when(missing.getLocation()).thenReturn(missingLocation);
        var stored = mock(SlimefunBlockData.class);
        var unrelated = mock(SlimefunBlockData.class);
        when(stored.getSfId()).thenReturn("NTW_EXPANSION_CARGO_STORAGE_UNIT_14");
        when(unrelated.getSfId()).thenReturn("ELECTRIC_FURNACE");
        try (var cache = mockStatic(StorageCacheUtils.class)) {
            cache.when(() -> StorageCacheUtils.getBlock(drawerLocation)).thenReturn(stored);
            cache.when(() -> StorageCacheUtils.getBlock(otherLocation)).thenReturn(unrelated);
            cache.when(() -> StorageCacheUtils.getBlock(missingLocation)).thenThrow(new IllegalStateException("unavailable"));
            var breakEvent = mock(BlockBreakEvent.class);
            when(breakEvent.getBlock()).thenReturn(drawer);
            guard.preserveBreak(breakEvent);
            verify(breakEvent).setCancelled(true);
            var burn = mock(BlockBurnEvent.class);
            when(burn.getBlock()).thenReturn(drawer);
            guard.preserveBurn(burn);
            verify(burn).setCancelled(true);
            var change = mock(EntityChangeBlockEvent.class);
            when(change.getBlock()).thenReturn(drawer);
            guard.preserveEntityChange(change);
            verify(change).setCancelled(true);
            var explosion = mock(EntityExplodeEvent.class);
            var affected = new ArrayList<>(List.of(drawer, other, missing));
            when(explosion.blockList()).thenReturn(affected);
            guard.preserveEntityExplosion(explosion);
            assertEquals(List.of(other), affected);
            var blockExplosion = mock(BlockExplodeEvent.class);
            var second = new ArrayList<>(List.of(drawer, other, missing));
            when(blockExplosion.blockList()).thenReturn(second);
            guard.preserveBlockExplosion(blockExplosion);
            assertEquals(List.of(other), second);
        }
    }

    @Test void ordinaryIdentitiesAreNotBlockedByTheMaintenanceBlockFilter() {
        assertTrue(DrawerMaintenanceProtection.protectedIdentity(null));
        assertTrue(DrawerMaintenanceProtection.protectedIdentity("NTW_GRID"));
        assertTrue(DrawerMaintenanceProtection.protectedIdentity("NTW_EXPANSION_CARGO_STORAGE_UNIT_14"));
        assertFalse(DrawerMaintenanceProtection.protectedIdentity("ELECTRIC_FURNACE"));
    }
}

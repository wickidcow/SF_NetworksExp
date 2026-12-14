package com.ytdd9527.networksexpansion.utils.databases;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import net.kyori.adventure.text.Component;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * A protective-only listener installed for a restart-only drawer maintenance
 * boot, never ordinary gameplay. It neither loads drawer stock nor writes
 * world state. Stored Networks block identities remain protected even when
 * the corresponding sterile definition was deferred by configuration.
 * This is not an isolation guarantee against arbitrary third-party plugins
 * that bypass Bukkit events; use a stopped-server backup and isolated boot.
 */
final class DrawerMaintenanceProtection implements Listener {
    private static final Component MESSAGE =
        Component.text("Networks Doctor maintenance is active. Rejoin after the server has restarted.");

    @EventHandler(priority = EventPriority.HIGHEST)
    public void denyLogin(AsyncPlayerPreLoginEvent event) {
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, MESSAGE);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void denyLateJoin(PlayerJoinEvent event) {
        // Covers a login that was already past pre-login when the guard was installed.
        event.getPlayer().kick(MESSAGE);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void preserveBreak(BlockBreakEvent event) {
        if (protectedBlock(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void preserveBurn(BlockBurnEvent event) {
        if (protectedBlock(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void preserveEntityChange(EntityChangeBlockEvent event) {
        // Core may remove a Wither-targeted record before ordinary later handlers.
        if (protectedBlock(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void preserveEntityExplosion(EntityExplodeEvent event) {
        event.blockList().removeIf(DrawerMaintenanceProtection::protectedBlock);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void preserveBlockExplosion(BlockExplodeEvent event) {
        event.blockList().removeIf(DrawerMaintenanceProtection::protectedBlock);
    }

    private static boolean protectedBlock(Block block) {
        try {
            var data = StorageCacheUtils.getBlock(block.getLocation());
            return data != null && protectedIdentity(data.getSfId());
        } catch (RuntimeException | LinkageError unavailable) {
            // Never interpret a failed cached owner observation as permission
            // to remove a potentially private drawer's world record.
            return true;
        }
    }

    static boolean protectedIdentity(String id) {
        return id == null || id.startsWith("NTW_");
    }
}

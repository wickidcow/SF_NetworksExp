package io.github.sefiraat.networks.utils.datatypes;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.sefiraat.networks.slimefun.network.QuantumCacheLifecycle;
import io.github.sefiraat.networks.utils.Keys;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.*;
import static io.github.sefiraat.networks.utils.datatypes.PortableQuantumTextureRefresh.*;

/**
 * One loaded owner, one journal receipt. The reserve template represents a long balance,
 * never a stack to move. Output has already been debited and remains in its original slot.
 */
public final class PlacedQuantumTextureRefresh {
    private PlacedQuantumTextureRefresh() {}

    private record Owner(SlimefunBlockData data, BlockMenu menu, NetworkQuantumStorage storage,
                         QuantumCache cache, long amount, long limit, boolean voiding, BooleanSupplier ownsMenu) {
        boolean current() {
            var loc = menu.getLocation();
            var world = loc.getWorld();
            return Bukkit.isPrimaryThread() && Networks.getInstance().isEnabled()
                && !Networks.isDrawerMaintenanceOnly() && Networks.getConfigManager().useSynchronizedMachineTickers()
                && world != null && Bukkit.getWorld(world.getUID()) == world
                && world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)
                && !QuantumCacheLifecycle.isRecentlyBroken(loc) && getCaches().get(loc) == cache
                && ownsMenu.getAsBoolean() && data.isDataLoaded() && !data.isPendingRemove()
                && data.getBlockMenu() == menu && loc.equals(data.getLocation())
                && storage.getAddon() == Networks.getInstance() && !storage.isDisabled()
                && storage == SlimefunItem.getById(data.getSfId()) && storage.getId().equals(data.getSfId())
                && loc.getBlock().getType() == storage.getItem().getType()
                && !menu.hasViewer() && empty(menu.getItemInSlot(INPUT_SLOT))
                && amount >= 0 && amount <= limit && limit > 0 && limit <= storage.getMaxAmount()
                && cache.getAmountLong() == amount && cache.getLimitLong() == limit && cache.isVoidExcess() == voiding
                && Long.toString(amount).equals(data.getData(BS_AMOUNT))
                && Boolean.toString(voiding).equals(data.getData(BS_VOID))
                && cache.supportsCustomMaxAmount() == storage.supportsCustomMaxAmount()
                && (storage.supportsCustomMaxAmount()
                    ? Long.toString(limit).equals(data.getData(BS_CUSTOM_MAX_AMOUNT))
                    : limit == storage.getMaxAmount());
        }
    }

    /** The caller must force all staged originals before invoking the returned one-shot action. */
    public static BooleanSupplier prepareForDoctor(SlimefunBlockData data, UnaryOperator<ItemStack> authorize,
                                                   BiConsumer<String, ItemStack> stage,
                                                   BooleanSupplier ownsMenu) throws IOException {
        if (!Bukkit.isPrimaryThread() || !Networks.getConfigManager().useSynchronizedMachineTickers()
                || !(SlimefunItem.getById(data.getSfId()) instanceof NetworkQuantumStorage storage)) return null;
        var menu = data.getBlockMenu();
        var cache = getCaches().get(data.getLocation());
        if (menu == null || cache == null) return null;
        Owner owner;
        ItemStack template;
        ItemStack display;
        ItemStack output;
        synchronized (cache) {
            owner = new Owner(data, menu, storage, cache, cache.getAmountLong(), cache.getLimitLong(),
                cache.isVoidExcess(), ownsMenu);
            if (!owner.current() || empty(cache.getItemStack()) || empty(menu.getItemInSlot(ITEM_SLOT))) return null;
            template = cache.getItemStack().clone();
            display = menu.getItemInSlot(ITEM_SLOT).clone();
            var live = menu.getItemInSlot(OUTPUT_SLOT);
            output = empty(live) ? null : live.clone();
        }
        // Bound expensive round trips before invoking the model policy.
        if (template.serializeAsBytes().length > 32768 || display.serializeAsBytes().length > 32768
                || (output != null && output.serializeAsBytes().length > 32768)) return null;
        var meta = template.getItemMeta();
        if (template.getAmount() != 1 || meta == null || meta.isHideTooltip() || StackUtils.isBlacklisted(template)
                || SlimefunItem.getByItem(template) instanceof NetworkQuantumStorage) return null;
        var tags = meta.getPersistentDataContainer();
        if (hasMoverData(tags) || tags.has(Keys.QUANTUM_STORAGE_INSTANCE)
                || tags.has(Keys.QUANTUM_STORAGE_INSTANCE2) || tags.has(Keys.QUANTUM_STORAGE_INSTANCE3)) return null;
        if (!matchesDisplay(template, display, storage.supportsCustomMaxAmount())
                || (output != null && (output.getAmount() <= 0 || output.getAmount() > output.getMaxStackSize()
                    || !exact(template, output.asQuantity(1))))) return null;
        ItemStack proposed = authorize.apply(template.clone());
        if (proposed == null) return null;
        ItemStack next = proposed.clone();
        if (exact(template, next)) return () -> false;
        if (!onlyFirstFloatChanged(template, next)) return null;
        ItemStack shown = display.clone();
        var shownMeta = shown.getItemMeta();
        shownMeta.setCustomModelDataComponent(next.getItemMeta().getCustomModelDataComponent());
        if (!shown.setItemMeta(shownMeta) || !onlyFirstFloatChanged(display, shown)
                || !matchesDisplay(next, shown, storage.supportsCustomMaxAmount())) return null;
        ItemStack paid = output == null ? null : next.asQuantity(output.getAmount());
        if (paid != null && !onlyFirstFloatChanged(output, paid)) return null;
        for (var stack : new ItemStack[]{template, next, display, shown, output, paid}) {
            if (stack != null && verifiedImage(stack).length > 32768) return null;
        }
        String ledger = storage.getId() + ":" + owner.amount + ":" + owner.limit + ":" + owner.voiding;
        stage.accept(ledger + ":template", template.clone());
        stage.accept(ledger + ":display", display.clone());
        if (output != null) stage.accept(ledger + ":output", output.clone());
        AtomicBoolean used = new AtomicBoolean();
        return () -> {
            if (!used.compareAndSet(false, true) || !Bukkit.isPrimaryThread()) return false;
            synchronized (cache) {
                if (!owner.current() || !exact(template, cache.getItemStack())
                        || !exact(display, menu.getItemInSlot(ITEM_SLOT))
                        || !exact(output, menu.getItemInSlot(OUTPUT_SLOT))) return false;
                // Bypass item-change callbacks. Never touch the balance or save under the lock.
                try {
                    menu.replaceExistingItem(ITEM_SLOT, shown.clone(), false);
                    if (paid != null) menu.replaceExistingItem(OUTPUT_SLOT, paid.clone(), false);
                    if (!exact(shown, menu.getItemInSlot(ITEM_SLOT)) || !exact(paid, menu.getItemInSlot(OUTPUT_SLOT))) {
                        throw new IllegalStateException("Quantum menu rejected model update");
                    }
                    cache.setItemStack(next.clone());
                    return true;
                } catch (RuntimeException | LinkageError failure) {
                    if (getCaches().get(menu.getLocation()) == cache && data.getBlockMenu() == menu) {
                        if (paid != null && exact(paid, menu.getItemInSlot(OUTPUT_SLOT))) {
                            menu.replaceExistingItem(OUTPUT_SLOT, output, false);
                        }
                        if (exact(shown, menu.getItemInSlot(ITEM_SLOT))) menu.replaceExistingItem(ITEM_SLOT, display, false);
                    }
                    throw failure;
                }
            }
        };
    }

    private static boolean matchesDisplay(ItemStack template, ItemStack display, boolean custom) {
        var copy = display.clone();
        var meta = copy.getItemMeta();
        return meta != null && stripStatus(meta, custom) && copy.setItemMeta(meta) && exact(template, copy);
    }

    private static boolean empty(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    private static boolean exact(ItemStack before, ItemStack live) {
        return before == null ? empty(live) : sameExactStack(before, live)
            && Arrays.equals(before.serializeAsBytes(), live.serializeAsBytes());
    }
}

package io.github.sefiraat.networks.network.barrel;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.BiConsumer;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Both directions share one reentrancy guard, including calls through different barrel handles. */
final class IE2SlotTransfer {
    private IE2SlotTransfer() {}

    // Only active calls retain a menu. Different adapter instances may share the same menu.
    private static final Set<BlockMenu> ACTIVE = Collections.newSetFromMap(new IdentityHashMap<>());

    static void enter(BlockMenu menu) {
        synchronized (ACTIVE) {
            if (!ACTIVE.add(menu)) throw new IllegalStateException("Reentrant IE2 slot transfer");
        }
    }

    static void leave(BlockMenu menu) {
        synchronized (ACTIVE) {
            ACTIVE.remove(menu);
        }
    }

    /** The physical slot delta is the receipt. A mutated working stack alone proves nothing. */
    static void deposit(BlockMenu menu, int[] slots, ItemStack offered, BiConsumer<ItemStack, Integer> push) {
        if (empty(offered) || slots.length == 0) return;
        enter(menu);
        try {
            int[] inputs = slots.clone();
            Set<Integer> seen = new HashSet<>();
            for (int slot : inputs) {
                if (slot < 0 || slot >= menu.getSize() || !seen.add(slot)) {
                    throw new IllegalStateException("Invalid or duplicate IE2 input slot: " + slot);
                }
            }
            for (int slot : inputs) {
                if (empty(offered)) break;
                ItemStack current = menu.getItemInSlot(slot);
                if (current == offered) throw new IllegalStateException("IE2 input aliases the source");
                ItemStack before = snapshot(current);
                ItemStack original = snapshot(offered);
                if (before != null && !before.isSimilar(original)) continue;
                int initial = before == null ? 0 : before.getAmount();
                int capacity = original.getMaxStackSize() - initial;
                if (capacity <= 0) continue;
                try {
                    push.accept(snapshot(original), slot);
                } finally {
                    // A setter may accept a partial stack and then throw. Charge only what can be
                    // proved, even on this path. Never replay the request or replace an unknown slot.
                    ItemStack after = menu.getItemInSlot(slot);
                    if (!same(original, offered)) {
                        throw new IllegalStateException("IE2 source changed during deposit");
                    }
                    if (!same(before, after)) {
                        int accepted = empty(after) ? 0 : after.getAmount() - initial;
                        if (accepted <= 0 || accepted > Math.min(capacity, original.getAmount())
                            || !original.isSimilar(after)) {
                            throw new IllegalStateException("IE2 input receipt is ambiguous at slot " + slot);
                        }
                        offered.setAmount(original.getAmount() - accepted);
                    }
                }
            }
        } finally {
            leave(menu);
        }
    }

    static @Nullable ItemStack snapshot(@Nullable ItemStack source) {
        if (empty(source)) return null;
        final ItemStack cloned = source.clone();
        if (cloned != source && same(source, cloned)) return cloned;
        // Some SlimefunItemStack clone implementations rebuild a template. Only
        // accept a fallback copy when its exact original metadata survives.
        final ItemStack detached = new ItemStack(source.getType(), source.getAmount());
        if (source.hasItemMeta() && !detached.setItemMeta(source.getItemMeta())) {
            throw new IllegalStateException("IE2 transfer metadata could not be copied");
        }
        if (!same(source, detached)) {
            throw new IllegalStateException("IE2 transfer could not be snapshotted without changing identity");
        }
        return detached;
    }

    static boolean same(@Nullable ItemStack expected, @Nullable ItemStack actual) {
        if (empty(expected)) return empty(actual);
        return !empty(actual) && expected.getAmount() == actual.getAmount() && expected.isSimilar(actual);
    }

    static boolean empty(@Nullable ItemStack item) {
        return item == null || item.getType().isAir() || item.getAmount() <= 0;
    }
}

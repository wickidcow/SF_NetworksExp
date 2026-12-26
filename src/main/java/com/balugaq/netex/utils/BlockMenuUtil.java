package com.balugaq.netex.utils;

import com.ytdd9527.networksexpansion.utils.itemstacks.ItemStackUtil;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.bakedlibs.dough.items.CustomItemStack;
import lombok.experimental.UtilityClass;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.interfaces.InventoryBlock;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import me.mrCookieSlime.Slimefun.api.item_transport.ItemTransportFlow;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@SuppressWarnings("DuplicatedCode")
@UtilityClass
public class BlockMenuUtil {

    /**
     * Resolves transport slots defensively across Slimefun Legacy, United, Gugu and addon menu presets.
     *
     * <p>Some addon presets only implement the legacy one-argument method, while others throw when the
     * item-aware overload receives a null template. This adapter prefers the item-aware method, falls back
     * to the stable legacy method and removes invalid or duplicate slot indices before any caller touches
     * the live menu.</p>
     */
    public static int @NotNull [] getSafeTransportSlots(
        @NotNull final BlockMenu blockMenu,
        @NotNull final ItemTransportFlow flow,
        @Nullable final ItemStack item) {

        int[] slots;
        try {
            slots = blockMenu.getPreset().getSlotsAccessedByItemTransport(blockMenu, flow, item);
        } catch (RuntimeException | AbstractMethodError | NoSuchMethodError ignored) {
            try {
                slots = blockMenu.getPreset().getSlotsAccessedByItemTransport(flow);
            } catch (RuntimeException | AbstractMethodError | NoSuchMethodError ignoredAgain) {
                return new int[0];
            }
        }

        final int[] safeSlots = sanitizeSlots(blockMenu, slots);

        /*
         * Older Supreme builds could return no slots after filling the currently exposed matching
         * stacks, even when a large same-item recipe still needed additional physical slots. Preserve
         * that compatibility recovery only when Supreme returned no usable routing information at all.
         *
         * Newer Supreme builds deliberately return a recipe-limited slot list so multi-input recipes
         * retain capacity for every ingredient. Never broaden a valid list here or Networks can recreate
         * the equal-fill deadlock that Supreme's recipe-aware routing is designed to prevent.
         */
        if (flow == ItemTransportFlow.INSERT
            && item != null
            && item.getType() != Material.AIR
            && item.getAmount() > 0) {
            final int[] recovered = recoverSupremeInsertSlots(blockMenu, item, safeSlots);
            if (recovered.length > 0) {
                return recovered;
            }
        }

        return safeSlots;
    }

    private static int @NotNull [] sanitizeSlots(@NotNull BlockMenu blockMenu, @Nullable int[] slots) {
        if (slots == null || slots.length == 0) {
            return new int[0];
        }

        final int menuSize = blockMenu.getSize();

        /*
         * Slimefun block menus are normally at most 54 slots, so a bit mask handles the hot path without
         * allocating a stream/set. Keep a general fallback for any custom menu larger than 64 slots.
         */
        if (menuSize <= Long.SIZE) {
            long seen = 0L;
            int validCount = 0;
            boolean changed = false;

            for (int slot : slots) {
                if (slot < 0 || slot >= menuSize) {
                    changed = true;
                    continue;
                }

                final long bit = 1L << slot;
                if ((seen & bit) != 0L) {
                    changed = true;
                    continue;
                }

                seen |= bit;
                validCount++;
            }

            if (!changed && validCount == slots.length) {
                return slots;
            }

            final int[] safeSlots = new int[validCount];
            seen = 0L;
            int index = 0;

            for (int slot : slots) {
                if (slot < 0 || slot >= menuSize) {
                    continue;
                }

                final long bit = 1L << slot;
                if ((seen & bit) != 0L) {
                    continue;
                }

                seen |= bit;
                safeSlots[index++] = slot;
            }

            return safeSlots;
        }

        final boolean[] seen = new boolean[menuSize];
        int validCount = 0;
        for (int slot : slots) {
            if (slot >= 0 && slot < menuSize && !seen[slot]) {
                seen[slot] = true;
                validCount++;
            }
        }

        if (validCount == slots.length) {
            return slots;
        }

        final int[] safeSlots = new int[validCount];
        java.util.Arrays.fill(seen, false);
        int index = 0;
        for (int slot : slots) {
            if (slot >= 0 && slot < menuSize && !seen[slot]) {
                seen[slot] = true;
                safeSlots[index++] = slot;
            }
        }
        return safeSlots;
    }

    private static int @NotNull [] recoverSupremeInsertSlots(
        @NotNull BlockMenu blockMenu,
        @NotNull ItemStack item,
        int @NotNull [] normalSlots) {

        // Respect any explicit item-aware routing supplied by Supreme. Recovery is legacy-only.
        if (normalSlots.length > 0) {
            return normalSlots;
        }

        final SlimefunItem slimefunItem;
        try {
            slimefunItem = blockMenu.getPreset().getSlimefunItem();
        } catch (RuntimeException | LinkageError ignored) {
            return normalSlots;
        }

        if (slimefunItem == null
            || !slimefunItem.getClass().getName().startsWith("com.github.relativobr.supreme.")
            || !(slimefunItem instanceof InventoryBlock inventoryBlock)) {
            return normalSlots;
        }

        final int[] inputSlots;
        try {
            inputSlots = sanitizeSlots(blockMenu, inventoryBlock.getInputSlots());
        } catch (RuntimeException | LinkageError ignored) {
            return normalSlots;
        }

        boolean alreadyAccepted = false;
        for (int slot : inputSlots) {
            final ItemStack existing = blockMenu.getItemInSlot(slot);
            if (existing != null
                && existing.getType() != Material.AIR
                && StackUtils.itemsMatch(item, existing)) {
                alreadyAccepted = true;
                break;
            }
        }

        if (!alreadyAccepted) {
            return normalSlots;
        }

        final Set<Integer> merged = new LinkedHashSet<>();
        for (int slot : normalSlots) {
            merged.add(slot);
        }
        for (int slot : inputSlots) {
            final ItemStack existing = blockMenu.getItemInSlot(slot);
            if (existing == null || existing.getType() == Material.AIR) {
                merged.add(slot);
            } else if (StackUtils.itemsMatch(item, existing)
                && existing.getAmount() < existing.getMaxStackSize()) {
                merged.add(slot);
            }
        }

        return merged.stream().mapToInt(Integer::intValue).toArray();
    }

    public static int @NotNull [] getSafeTransportSlots(
        @NotNull final BlockMenu blockMenu, @NotNull final ItemTransportFlow flow) {
        return getSafeTransportSlots(blockMenu, flow, null);
    }
    @Nullable
    public static ItemStack pushItem(
        @NotNull final BlockMenu blockMenu,
        @Nullable final ItemStack item,
        @Range(from = 0, to = 53) final int @NotNull ... slots) {
        if (item == null || item.getType() == Material.AIR) {
            return null;
            // throw new IllegalArgumentException("Cannot push null or AIR");
        }

        int leftAmount = item.getAmount();

        for (final int slot : slots) {
            if (leftAmount <= 0) {
                break;
            }
            if (slot < 0 || slot >= blockMenu.getSize()) {
                continue;
            }

            final ItemStack existing = blockMenu.getItemInSlot(slot);

            if (existing == null || existing.getType() == Material.AIR) {
                final int received = Math.min(leftAmount, item.getMaxStackSize());
                blockMenu.replaceExistingItem(slot, StackUtils.getAsQuantity(item, received));
                leftAmount -= received;
                item.setAmount(Math.max(0, leftAmount));
            } else {
                final int existingAmount = existing.getAmount();
                if (existingAmount >= item.getMaxStackSize()) {
                    continue;
                }

                if (!StackUtils.itemsMatch(item, existing)) {
                    continue;
                }

                final int received = Math.max(0, Math.min(item.getMaxStackSize() - existingAmount, leftAmount));
                leftAmount -= received;
                if (received > 0) {
                    existing.setAmount(existingAmount + received);
                    // Inventory slot reads may return detached copies, so an
                    // in-memory change alone can report items moved without
                    // persisting them. Commit the merged stack explicitly.
                    // Existing-slot merges historically did not fire preset
                    // callbacks; event=false preserves that contract.
                    blockMenu.replaceExistingItem(slot, existing, false);
                }
                item.setAmount(leftAmount);
            }
        }

        // replaceExistingItem marks successful empty-slot and merged-slot
        // writes dirty already. Do not record another logical mutation here.

        if (leftAmount > 0) {
            return new CustomItemStack(item, leftAmount);
        } else {
            return null;
        }
    }

    @NotNull
    public static Map<ItemStack, Integer> pushItem(
        @NotNull final BlockMenu blockMenu,
        @Nullable final ItemStack @NotNull [] items,
        @Range(from = 0, to = 53) final int @NotNull ... slots) {
        if (items == null || items.length == 0) {
            return new HashMap<>();
            // throw new IllegalArgumentException("Cannot push null or empty array");
        }

        final List<ItemStack> listItems = new ArrayList<>();
        for (final ItemStack item : items) {
            if (item != null && item.getType() != Material.AIR) {
                listItems.add(item);
            }
        }

        return pushItem(blockMenu, listItems, slots);
    }

    @NotNull
    public static Map<ItemStack, Integer> pushItem(
        @NotNull final BlockMenu blockMenu,
        @Nullable final List<ItemStack> items,
        @Range(from = 0, to = 53) final int @NotNull ... slots) {
        if (items == null || items.isEmpty()) {
            return new HashMap<>();
            // throw new IllegalArgumentException("Cannot push null or empty list");
        }

        final Map<ItemStack, Integer> itemMap = new HashMap<>();
        for (final ItemStack item : items) {
            if (item != null && item.getType() != Material.AIR) {
                final ItemStack leftOver = pushItem(blockMenu, item, slots);
                if (leftOver != null) {
                    itemMap.put(leftOver, itemMap.getOrDefault(leftOver, 0) + leftOver.getAmount());
                }
            }
        }

        return itemMap;
    }

    public static boolean fits(
        @NotNull final BlockMenu blockMenu,
        @Nullable final ItemStack item,
        @Range(from = 0, to = 53) final int @NotNull ... slots) {
        if (item == null || item.getType() == Material.AIR) {
            return true;
        }

        int incoming = item.getAmount();
        for (final int slot : slots) {
            if (slot < 0 || slot >= blockMenu.getSize()) {
                continue;
            }
            final ItemStack stack = blockMenu.getItemInSlot(slot);

            if (stack == null || stack.getType() == Material.AIR) {
                incoming -= item.getMaxStackSize();
            } else if (stack.getMaxStackSize() > stack.getAmount() && StackUtils.itemsMatch(item, stack)) {
                incoming -= stack.getMaxStackSize() - stack.getAmount();
            }

            if (incoming <= 0) {
                return true;
            }
        }

        return false;
    }

    public static boolean fits(
        @NotNull final BlockMenu blockMenu,
        @Nullable final ItemStack @Nullable [] items,
        @Range(from = 0, to = 53) final int @NotNull ... slots) {
        if (items == null || items.length == 0) {
            return false;
        }

        final List<ItemStack> listItems = new ArrayList<>();
        for (final ItemStack item : items) {
            if (item != null && item.getType() != Material.AIR) {
                listItems.add(item.clone());
            }
        }

        return fits(blockMenu, listItems, slots);
    }

    public static boolean fits(
        @NotNull final BlockMenu blockMenu,
        @Nullable final List<ItemStack> items,
        @Range(from = 0, to = 53) final int @NotNull ... slots) {
        if (items == null || items.isEmpty()) {
            return false;
        }

        final List<ItemStack> cloneMenu = new ArrayList<>();
        for (int i = 0; i < blockMenu.getSize(); i++) {
            cloneMenu.add(null);
        }

        for (final int slot : slots) {
            if (slot < 0 || slot >= cloneMenu.size()) {
                continue;
            }
            final ItemStack stack = blockMenu.getItemInSlot(slot);
            if (stack != null && stack.getType() != Material.AIR) {
                cloneMenu.set(slot, stack.clone());
            } else {
                cloneMenu.set(slot, null);
            }
        }

        for (final ItemStack rawItem : items) {
            final ItemStack item = rawItem.clone();
            int leftAmount = item.getAmount();
            for (int slot : slots) {
                if (leftAmount <= 0) {
                    break;
                }
                if (slot < 0 || slot >= cloneMenu.size()) {
                    continue;
                }

                final ItemStack existing = cloneMenu.get(slot);

                if (existing == null || existing.getType() == Material.AIR) {
                    final int received = Math.min(leftAmount, item.getMaxStackSize());
                    cloneMenu.set(slot, StackUtils.getAsQuantity(item, received));
                    leftAmount -= received;
                    item.setAmount(Math.max(0, leftAmount));
                } else {
                    final int existingAmount = existing.getAmount();
                    if (existingAmount >= item.getMaxStackSize()) {
                        continue;
                    }

                    if (!StackUtils.itemsMatch(item, existing)) {
                        continue;
                    }

                    final int received = Math.max(0, Math.min(item.getMaxStackSize() - existingAmount, leftAmount));
                    leftAmount -= received;
                    existing.setAmount(existingAmount + received);
                    item.setAmount(leftAmount);
                }
            }

            if (leftAmount > 0) {
                return false;
            }
        }

        return true;
    }

    public static void consumeItem(@NotNull final BlockMenu blockMenu, @Range(from = 0, to = 64) final int slot) {
        consumeItem(blockMenu, slot, 1);
    }

    public static void consumeItem(
        @NotNull final BlockMenu blockMenu,
        @Range(from = 0, to = 53) final int slot,
        final boolean replaceConsumables) {
        consumeItem(blockMenu, slot, 1, replaceConsumables);
    }

    public static void consumeItem(
        @NotNull final BlockMenu blockMenu,
        @Range(from = 0, to = 53) final int slot,
        @Range(from = 0, to = 64) final int amount) {
        consumeItem(blockMenu, slot, amount, false);
    }

    public static void consumeItem(
        @NotNull final BlockMenu blockMenu,
        @Range(from = 0, to = 53) final int slot,
        @Range(from = 0, to = 64) final int amount,
        final boolean replaceConsumables) {
        if (amount <= 0 || slot < 0 || slot >= blockMenu.getSize()) {
            return;
        }

        final ItemStack item = blockMenu.getItemInSlot(slot);
        if (item == null || item.getType() == Material.AIR) {
            return;
        }
        if (replaceConsumables) {
            Material remainder = ItemStackUtil.consumableRemainder(item);
            if (remainder != null) {
                // Replacing a single bucket or bottle changes the material without reducing the count.
                blockMenu.replaceExistingItem(slot, item.withType(remainder));
                return;
            }
        }
        final int before = item.getAmount();
        ItemStackUtil.consumeItem(item, amount, false);
        if (item.getAmount() != before) {
            blockMenu.markDirty();
        }
    }
}

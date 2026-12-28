package io.github.sefiraat.networks.slimefun.network;

import com.balugaq.netex.api.algorithm.Calculator;
import com.balugaq.netex.api.enums.FeedbackType;
import com.balugaq.netex.api.helpers.Icon;
import com.balugaq.netex.utils.BlockMenuUtil;
import com.balugaq.netex.utils.Lang;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.core.items.SpecialSlimefunItem;
import com.ytdd9527.networksexpansion.utils.itemstacks.ItemStackUtil;
import io.github.sefiraat.networks.NetworkStorage;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.NodeDefinition;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.utils.Keys;
import io.github.sefiraat.networks.utils.NetworkUtils;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.sefiraat.networks.utils.datatypes.DataTypeMethods;
import io.github.sefiraat.networks.utils.datatypes.PersistentQuantumStorageType;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.attributes.DistinctiveItem;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockBreakHandler;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockPlaceHandler;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.libraries.dough.data.persistent.PersistentDataAPI;
import io.github.thebusybiscuit.slimefun4.libraries.dough.protection.Interaction;
import io.github.thebusybiscuit.slimefun4.utils.ChatUtils;
import io.github.thebusybiscuit.slimefun4.utils.ChestMenuUtils;
import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ClickAction;
import me.mrCookieSlime.Slimefun.Objects.handlers.BlockTicker;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenuPreset;
import me.mrCookieSlime.Slimefun.api.item_transport.ItemTransportFlow;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.annotation.ParametersAreNonnullByDefault;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@SuppressWarnings("DuplicatedCode")
public class NetworkQuantumStorage extends SpecialSlimefunItem implements DistinctiveItem {
    public static final long MAX_AMOUNT = 140_737_488_355_328L; // 1L << 47
    public static final String BS_AMOUNT = "stored_amount";
    public static final String BS_VOID = "void_excess";
    public static final String BS_CUSTOM_MAX_AMOUNT = "custom_max_amount";
    public static final int INPUT_SLOT = 1;
    public static final int ITEM_SLOT = 4;
    public static final int ITEM_SET_SLOT = 13;
    public static final int VOID_SLOT = 14;
    public static final int OUTPUT_SLOT = 7;
    private static final long[] SIZES =
        new long[]{
            64,
            256,
            1024,
            4096,

            32768,
            262144,
            2097152,
            16777216,

            134217728,
            1073741824,
            Integer.MAX_VALUE,
            Integer.MAX_VALUE * 16L,

            Integer.MAX_VALUE * 256L,
            Integer.MAX_VALUE * 256L * 16L,
            Integer.MAX_VALUE * 256L * 256L,
        };
    private static final String WIKI_PAGE = "network-storage/quantum-storage";
    private static final String NESTED_STORAGE_MESSAGE =
        "Network Quantum Storages cannot be stored inside another Network Quantum Storage.";

    private static final int[] INPUT_SLOTS = new int[]{0, 2};
    private static final int[] ITEM_SLOTS = new int[]{3, 5};
    private static final int[] OUTPUT_SLOTS = new int[]{6, 8};
    private static final int[] BACKGROUND_SLOTS = new int[]{9, 10, 11, 12, 15, 16, 17};

    private static final Map<Location, QuantumCache> CACHES = new ConcurrentHashMap<>();

    static {
        final ItemMeta itemMeta = Icon.QUANTUM_STORAGE_NO_ITEM.getItemMeta();
        PersistentDataAPI.setBoolean(itemMeta, Keys.newKey("display"), true);
        Icon.QUANTUM_STORAGE_NO_ITEM.setItemMeta(itemMeta);
    }

    private final List<Integer> slotsToDrop = new ArrayList<>();

    private final long maxAmount;

    private boolean supportsCustomMaxAmount = false;

    public long getMaxAmount() {
        return maxAmount;
    }

    public void setSupportsCustomMaxAmount(boolean value) {
        supportsCustomMaxAmount = value;
    }

    public NetworkQuantumStorage(
        @NotNull ItemGroup itemGroup,
        @NotNull SlimefunItemStack item,
        @NotNull RecipeType recipeType,
        ItemStack @NotNull [] recipe,
        long maxAmount) {
        super(itemGroup, item, recipeType, recipe);
        this.maxAmount = maxAmount;
        slotsToDrop.add(INPUT_SLOT);
        slotsToDrop.add(OUTPUT_SLOT);
    }

    private static boolean isNestedQuantumStorage(@Nullable ItemStack itemStack) {
        return itemStack != null
            && itemStack.getType() != Material.AIR
            && SlimefunItem.getByItem(itemStack) instanceof NetworkQuantumStorage;
    }

    public static void setItem(@NotNull BlockMenu blockMenu, @NotNull ItemStack itemStack, int amount) {
        setItem(blockMenu, itemStack, (long) amount);
    }

    public static void setItem(@NotNull BlockMenu blockMenu, @NotNull ItemStack itemStack, long amount) {
        if (StackUtils.isBlacklisted(itemStack) || isNestedQuantumStorage(itemStack)) {
            return;
        }

        final QuantumCache cache = CACHES.get(blockMenu.getLocation());
        if (cache == null) {
            return;
        }
        // Match the same monitor used by NetworkStorage.requestItem: reassignment
        // must not occur between its live-identity validation and item withdrawal.
        synchronized (cache) {
            if (CACHES.get(blockMenu.getLocation()) != cache || cache.getAmountLong() > 0
                || occupied(blockMenu.getItemInSlot(OUTPUT_SLOT))) {
                return;
            }
            final ItemStack storedTemplate = itemStack.clone();
            storedTemplate.setAmount(1);
            cache.setItemStack(storedTemplate);
            cache.setAmount(amount);
            updateDisplayItem(blockMenu, cache);
            syncBlock(blockMenu.getLocation(), cache);
        }
    }

    @ParametersAreNonnullByDefault
    public static void tryInputItem(Location location, ItemStack[] input, QuantumCache cache) {
        QuantumCacheLifecycle.withCurrent(CACHES, location, cache, current -> {
            if (current.getItemStack() == null || isNestedQuantumStorage(current.getItemStack())) {
                return;
            }

            for (ItemStack itemStack : input) {
                if (itemStack == null
                    || itemStack.getType() == Material.AIR
                    || StackUtils.isBlacklisted(itemStack)
                    || isNestedQuantumStorage(itemStack)) {
                    continue;
                }
                // The live match and quantity reservation are atomic on this cache.
                final int offered = itemStack.getAmount();
                final int leftover = current.increaseMatchingAmount(itemStack);
                if (leftover != offered) {
                    itemStack.setAmount(leftover);
                }
            }
            syncBlock(location, current);
        });
    }

    @ParametersAreNonnullByDefault
    @Nullable
    public static ItemStack getItemStack(@NotNull QuantumCache cache, @NotNull BlockMenu blockMenu) {
        if (cache.getItemStack() == null
            || isNestedQuantumStorage(cache.getItemStack())) {
            return null;
        }
        return getItemStack(cache, blockMenu, cache.getItemStack().getMaxStackSize());
    }

    @ParametersAreNonnullByDefault
    @Nullable
    public static ItemStack getItemStack(@NotNull QuantumCache cache, @NotNull BlockMenu blockMenu, int amount) {
        if (amount <= 0) {
            return null;
        }
        synchronized (cache) {
            // Callers can have a cached reference from before a block break.
            if (CACHES.get(blockMenu.getLocation()) != cache
                || cache.getItemStack() == null
                || isNestedQuantumStorage(cache.getItemStack())) {
                return null;
            }
            if (cache.getAmountLong() < amount) {
                // Storage has no content or not enough, mix and match!
                ItemStack output = blockMenu.getItemInSlot(OUTPUT_SLOT);
                ItemStack fetched = cache.withdrawItem(amount);

                if (output != null && output.getType() != Material.AIR && StackUtils.itemsMatch(cache, output)) {
                    // We have an output item we can use also
                    if (fetched == null || fetched.getType() == Material.AIR) {
                        // Storage is totally empty - just use output slot
                        fetched = output.clone();
                        if (fetched.getAmount() > amount) {
                            fetched.setAmount(amount);
                        }
                        output.setAmount(output.getAmount() - fetched.getAmount());
                    } else {
                        // Storage has content, lets add on top of it
                        int additional = Math.min(amount - fetched.getAmount(), output.getAmount());
                        output.setAmount(output.getAmount() - additional);
                        fetched.setAmount(fetched.getAmount() + additional);
                    }
                }
                if (output != null && output.getType() != Material.AIR) {
                    blockMenu.markDirty();
                }
                syncBlock(blockMenu.getLocation(), cache);
                return fetched;
            } else {
                // Netex - wtf reversed syncBlock
                // Storage has everything we need
                ItemStack fetched = cache.withdrawItem(amount);
                syncBlock(blockMenu.getLocation(), cache);
                return fetched;
            }
        }
    }

    public static void updateDisplayItem(@NotNull BlockMenu menu, @NotNull QuantumCache cache) {
        synchronized (cache) {
            menu.replaceExistingItem(ITEM_SLOT, renderDisplay(cache.getItemStack(), cache, menu));
        }
    }

    private static boolean occupied(ItemStack stack) {
        return stack != null && !stack.getType().isAir() && stack.getAmount() > 0;
    }

    // Output is physical inventory. Never write this sum to stored_amount or portable storage.
    public static long visibleAmount(QuantumCache cache, BlockMenu menu) {
        synchronized (cache) {
            ItemStack output = menu.getItemInSlot(OUTPUT_SLOT);
            return cache.getAmountLong() + (cache.getItemStack() != null && occupied(output)
                && StackUtils.itemsMatch(cache, output) ? output.getAmount() : 0);
        }
    }

    static ItemStack renderDisplay(ItemStack cachedItem, QuantumCache cache, BlockMenu menu) {
        return renderDisplay(cachedItem, cache, visibleAmount(cache, menu));
    }

    static ItemStack renderDisplay(ItemStack cachedItem, QuantumCache cache) {
        return renderDisplay(cachedItem, cache, cache.getAmountLong());
    }

    private static ItemStack renderDisplay(ItemStack cachedItem, QuantumCache cache, long total) {
        final boolean hasStoredItem = cachedItem != null && !cachedItem.getType().isAir();
        final ItemStack displayItem = hasStoredItem
            ? cachedItem.clone()
            : Icon.QUANTUM_STORAGE_NO_ITEM.clone();

        final ItemMeta itemMeta = displayItem.getItemMeta();
        if (itemMeta == null) {
            return Icon.QUANTUM_STORAGE_NO_ITEM;
        }

        // Quantum Storage status must remain visible even when the stored item originally hid its tooltip.
        itemMeta.setHideTooltip(false);

        final List<Component> lore = itemMeta.lore() == null
            ? new ArrayList<>()
            : new ArrayList<>(itemMeta.lore());

        lore.add(Component.empty());
        lore.add(
            Component.text("Stored: ", NamedTextColor.GRAY)
                .append(Component.text(String.format(Locale.US, "%,d", total), NamedTextColor.YELLOW))
                .append(Component.text("  •  Reserve limit: ", NamedTextColor.GRAY))
                .append(Component.text(String.format(Locale.US, "%,d", cache.getLimitLong()), NamedTextColor.GOLD))
        );
        lore.add(
            Component.text("Void excess: ", NamedTextColor.GRAY)
                .append(Component.text(
                    cache.isVoidExcess() ? "Enabled" : "Disabled",
                    cache.isVoidExcess() ? NamedTextColor.GREEN : NamedTextColor.RED
                ))
        );
        if (cache.supportsCustomMaxAmount()) {
            lore.add(
                Component.text("Capacity limit: ", NamedTextColor.GRAY)
                    .append(Component.text(
                        String.format(Locale.US, "%,d", cache.getLimitLong()),
                        NamedTextColor.AQUA
                    ))
            );
        }

        itemMeta.lore(lore);
        displayItem.setItemMeta(itemMeta);
        displayItem.setAmount(1);
        return displayItem;
    }

    /**
     * Bounded long-quantity integration entry point for a caller already on
     * the appropriate owner thread. Retains physical insertion matching,
     * blacklist and nesting rules without fabricating huge ItemStacks or
     * synchronizing once per Integer.MAX_VALUE-sized batch.
     *
     * Returns the unaccepted quantity. After an accepted mutation, an
     * uncertain sync propagates to the caller. This is a cache receipt,
     * NOT a durable database transaction.
     */
    public static long tryInputAmount(@NotNull Location location, @NotNull ItemStack template,
                                      long offered, @NotNull QuantumCache cache, boolean exact) {
        if (offered <= 0L) return 0L;
        if (template.getType().isAir() || template.getAmount() <= 0
            || StackUtils.isBlacklisted(template) || isNestedQuantumStorage(template)) {
            return offered;
        }
        synchronized (cache) {
            final SlimefunBlockData data = StorageCacheUtils.getBlock(location);
            if (CACHES.get(location) != cache || data == null || !data.isDataLoaded()
                || data.isPendingRemove()
                || !(SlimefunItem.getById(data.getSfId()) instanceof NetworkQuantumStorage)
                || cache.getItemStack() == null || isNestedQuantumStorage(cache.getItemStack())) {
                return offered;
            }
            final long remainder = cache.increaseMatchingAmountLong(template, offered, exact);
            if (remainder == offered) return offered;

            if (CACHES.get(location) != cache || StorageCacheUtils.getBlock(location) != data
                || !data.isDataLoaded() || data.isPendingRemove()) {
                throw new IllegalStateException("Quantum storage changed after accepting bulk output");
            }
            syncBlock(location, cache);
            if (CACHES.get(location) != cache || StorageCacheUtils.getBlock(location) != data
                || !data.isDataLoaded() || data.isPendingRemove()
                || !Long.toString(cache.getAmountLong()).equals(data.getData(BS_AMOUNT))) {
                throw new IllegalStateException("Quantum bulk output cache receipt was not synchronized");
            }
            return remainder;
        }
    }

    public static void syncBlock(@NotNull Location location, @NotNull QuantumCache cache) {
        SlimefunBlockData blockData = StorageCacheUtils.getBlock(location);
        if (blockData == null) {
            return;
        }

        blockData.setData(BS_AMOUNT, String.valueOf(cache.getAmountLong()));
        blockData.setData(BS_VOID, String.valueOf(cache.isVoidExcess()));
        if (cache.supportsCustomMaxAmount()) {
            StorageCacheUtils.setData(location, BS_CUSTOM_MAX_AMOUNT, String.valueOf(cache.getLimitLong()));
        }
    }

    public static @NotNull Map<Location, QuantumCache> getCaches() {
        return CACHES;
    }

    public static int[] getSizes() {
        return Arrays.stream(SIZES).map(a -> a > Integer.MAX_VALUE ? Integer.MAX_VALUE : a).mapToInt(i -> (int)i).toArray();
    }

    public static long[] getSizesLong() {
        return SIZES;
    }

    public static void setItem(@NotNull BlockMenu blockMenu, @NotNull Player player) {
        final ItemStack itemStack = player.getItemOnCursor().clone();

        if (StackUtils.isBlacklisted(itemStack)) {
            return;
        }
        if (isNestedQuantumStorage(itemStack)) {
            player.sendMessage(NESTED_STORAGE_MESSAGE);
            return;
        }

        final QuantumCache cache = CACHES.get(blockMenu.getLocation());
        if (cache == null) {
            player.sendMessage(
                Lang.getString("messages.unsupported-operation.quantum_storage.quantum_storage_not_empty"));
            return;
        }
        synchronized (cache) {
            if (CACHES.get(blockMenu.getLocation()) != cache || cache.getAmountLong() > 0
                || occupied(blockMenu.getItemInSlot(OUTPUT_SLOT))) {
                player.sendMessage(
                    Lang.getString("messages.unsupported-operation.quantum_storage.quantum_storage_not_empty"));
                return;
            }
            itemStack.setAmount(1);
            cache.setItemStack(itemStack);
            updateDisplayItem(blockMenu, cache);
            syncBlock(blockMenu.getLocation(), cache);
        }
    }

    @Override
    public void preRegister() {
        addItemHandler(
            new BlockTicker() {
                @Override
                public boolean isSynchronized() {
                    return io.github.sefiraat.networks.Networks.getConfigManager().useSynchronizedMachineTickers();
                }

                @Override
                public void tick(@NotNull Block b, SlimefunItem item, SlimefunBlockData data) {
                    onTick(b);
                }
            },
            new BlockBreakHandler(false, false) {
                @Override
                @ParametersAreNonnullByDefault
                public void onPlayerBreak(BlockBreakEvent event, ItemStack item, List<ItemStack> drops) {
                    onBreak(event);
                }
            },
            new BlockPlaceHandler(false) {
                @Override
                public void onPlayerPlace(@NotNull BlockPlaceEvent event) {
                    onPlace(event);
                }
            });
    }

    private void onTick(@NotNull Block block) {
        final Location location = block.getLocation();
        if (QuantumCacheLifecycle.isRecentlyBroken(location)) {
            return;
        }
        final BlockMenu blockMenu = StorageCacheUtils.getMenu(location);
        if (blockMenu == null) {
            // A tick queued before unload/break must not leave a stale cached instance.
            final QuantumCache missingMenuCache = CACHES.get(location);
            if (missingMenuCache != null) {
                synchronized (missingMenuCache) {
                    CACHES.remove(location, missingMenuCache);
                }
            }
            return;
        }

        QuantumCache cache = CACHES.get(blockMenu.getLocation());
        if (cache == null) {
            cache = addCache(blockMenu);
            if (cache == null) {
                return;
            }
        }

        // Hold this storage's monitor from first inventory read through final persisted
        // write. A concurrent block break waits, then serializes the exact final state.
        // If break already detached this cache, the queued tick is a no-op.
        QuantumCacheLifecycle.withCurrent(CACHES, blockMenu.getLocation(), cache, current -> {
            if (!QuantumCacheLifecycle.isRecentlyBroken(location)) {
                processActiveTick(blockMenu, current);
            }
        });
    }

    private void processActiveTick(@NotNull BlockMenu blockMenu, @NotNull QuantumCache cache) {
        if (isNestedQuantumStorage(cache.getItemStack())) {
            sendFeedback(blockMenu.getLocation(), FeedbackType.ERROR_OCCURRED);
            return;
        }

        // Move items from the input slot into the card
        final ItemStack input = blockMenu.getItemInSlot(INPUT_SLOT);
        final boolean incoming = occupied(input);
        boolean changed = false;
        if (incoming) {
            // Only a direct input slot may claim an empty unit. Never claim arbitrary network traffic.
            if (cache.getItemStack() == null && cache.getAmountLong() == 0
                && !occupied(blockMenu.getItemInSlot(OUTPUT_SLOT))
                && !isDisplayItem(input) && !StackUtils.isBlacklisted(input) && !isNestedQuantumStorage(input)) {
                SlimefunBlockData data = StorageCacheUtils.getBlock(blockMenu.getLocation());
                if (data == null || data.getBlockMenu() != blockMenu) return;
                String saved = data.getData(BS_AMOUNT);
                if (saved != null && !saved.isBlank() && !"0".equals(saved)) return;
                // Assign a template only. The normal admission path debits the input exactly once.
                cache.setItemStack(input.asOne());
                updateDisplayItem(blockMenu, cache);
            }
            int offered = input.getAmount();
            tryInputItem(blockMenu.getLocation(), new ItemStack[]{input}, cache);
            changed = input.getAmount() != offered;
            if (changed) blockMenu.markDirty();
        }

        // Output items. Reassignment may observe a transient zero count between
        // withdrawItem and insertion/rollback; protect the entire output transaction
        // under the same *per-Quantum-cache* monitor used by item assignment.
        synchronized (cache) {
            final ItemStack output = blockMenu.getItemInSlot(OUTPUT_SLOT);
            ItemStack fetched = null;
            if (output == null || output.getType() == Material.AIR) {
                // No item in output, try output
                fetched = cache.withdrawItem();
            } else if (output.getAmount() < output.getMaxStackSize() && StackUtils.itemsMatch(cache, output)) {
                // There is an item, but it's not filled so lets top it up if we can
                final int requestAmount = output.getMaxStackSize() - output.getAmount();
                fetched = cache.withdrawItem(requestAmount);
            }

            if (fetched != null && fetched.getType() != Material.AIR && fetched.getAmount() > 0) {
                final int withdrawn = fetched.getAmount();
                final ItemStack remainder = BlockMenuUtil.pushItem(blockMenu, fetched, OUTPUT_SLOT);
                final int remaining = remainder == null || remainder.getType() == Material.AIR
                    ? 0
                    : Math.max(0, remainder.getAmount());
                final int committed = Math.max(0, withdrawn - remaining);
                if (remainder != null && remaining > 0) {
                    final long configuredLimit = cache.getLimitLong();
                    int notRestored = cache.restoreAmount(remaining);
                    if (notRestored > 0) {
                        // These items were already counted in this cache before the withdrawal. A concurrent custom-limit
                        // change must not turn a rollback into item loss, so temporarily restore the required capacity.
                        final long requiredLimit = cache.getAmountLong() > Long.MAX_VALUE - notRestored
                            ? Long.MAX_VALUE
                            : cache.getAmountLong() + notRestored;
                        cache.setLimit(requiredLimit);
                        notRestored = cache.restoreAmount(notRestored);
                        cache.setLimit(configuredLimit);
                    }

                    if (notRestored > 0) {
                        // This is reachable only if the cache was already at Long.MAX_VALUE. Keep the live remainder
                        // intact and log loudly rather than clearing it or pretending it was restored.
                        remainder.setAmount(notRestored);
                        Networks.getInstance().getLogger().severe(
                            "Quantum Storage could not restore " + notRestored
                                + " output item(s) after a changed menu transaction at " + blockMenu.getLocation()
                                + "; the live remainder was deliberately left untouched to prevent silent loss.");
                    } else {
                        remainder.setAmount(0);
                    }
                }
                if (committed > 0) {
                    changed = true;
                    blockMenu.markDirty();
                }
                syncBlock(blockMenu.getLocation(), cache);
            }
        }
        if (blockMenu.hasViewer() || changed) {
            updateDisplayItem(blockMenu, cache);
        }
        sendFeedback(blockMenu.getLocation(), FeedbackType.WORKING);
    }

    private static ItemStack voidButton(boolean enabled) {
        ItemStack icon = new ItemStack(enabled ? Material.LIME_DYE : Material.RED_DYE);
        ItemMeta meta = icon.getItemMeta();
        meta.displayName(Component.text("Void Overflow: " + (enabled ? "Enabled" : "Disabled"),
            enabled ? NamedTextColor.GREEN : NamedTextColor.RED));
        meta.lore(List.of(Component.text("Excess matching items are permanently deleted when enabled.",
            NamedTextColor.RED), Component.text(enabled ? "Click to disable" : "Click to enable", NamedTextColor.YELLOW)));
        icon.setItemMeta(meta);
        return icon;
    }

    private void toggleVoid(@NotNull BlockMenu blockMenu) {
        final QuantumCache cache = CACHES.get(blockMenu.getLocation());
        if (cache == null) {
            return;
        }
        QuantumCacheLifecycle.withCurrent(CACHES, blockMenu.getLocation(), cache, current -> {
            if (StorageCacheUtils.getMenu(blockMenu.getLocation()) != blockMenu) return;
            current.setVoidExcess(!current.isVoidExcess());
            blockMenu.replaceExistingItem(VOID_SLOT, voidButton(current.isVoidExcess()));
            updateDisplayItem(blockMenu, current);
            syncBlock(blockMenu.getLocation(), current);
        });
    }

    private void setCustomMaxAmount(@NotNull BlockMenu blockMenu, @NotNull Player player, long newMaxAmount) {
        final QuantumCache cache = CACHES.get(blockMenu.getLocation());
        if (cache == null || !cache.supportsCustomMaxAmount()) {
            ItemStackUtil.send(
                player,
                Lang.getString("messages.unsupported-operation.quantum_storage.custom_max_amount_not_supported_new"));
            return;
        }
        final boolean changed = QuantumCacheLifecycle.withCurrent(CACHES, blockMenu.getLocation(), cache, current -> {
            current.setLimit(newMaxAmount);
            updateDisplayItem(blockMenu, current);
            syncBlock(blockMenu.getLocation(), current);
        });
        if (changed) {
            player.sendMessage(
                String.format(
                    Lang.getString("messages.completed-operation.quantum_storage.changed_custom_max_amount"),
                    cache.getLimitLong()));
        }
    }

    @Override
    public void postRegister() {
        addWikiPage(WIKI_PAGE);
        new BlockMenuPreset(this.getId(), this.getItemName()) {

            @Override
            public void init() {
                for (int i : INPUT_SLOTS) {
                    addItem(i, Icon.QUANTUM_STORAGE_BACK_INPUT, (p, slot, item, action) -> false);
                }
                for (int i : ITEM_SLOTS) {
                    addItem(i, Icon.QUANTUM_STORAGE_BACK_ITEM, (p, slot, item, action) -> false);
                }
                for (int i : OUTPUT_SLOTS) {
                    addItem(i, Icon.QUANTUM_STORAGE_BACK_OUTPUT, (p, slot, item, action) -> false);
                }
                ItemStack setItemItemstack = supportsCustomMaxAmount
                    ? Icon.QUANTUM_STORAGE_SET_ITEM_SUPPORTING_CUSTOM_MAX
                    : Icon.QUANTUM_STORAGE_SET_ITEM;
                addItem(ITEM_SET_SLOT, setItemItemstack, (p, slot, item, action) -> false);
                addMenuClickHandler(ITEM_SLOT, ChestMenuUtils.getEmptyClickHandler());
                addItem(VOID_SLOT, voidButton(false), (p, slot, item, action) -> false);
                drawBackground(BACKGROUND_SLOTS);
            }

            @Override
            public boolean canOpen(@NotNull Block block, @NotNull Player player) {
                return player.hasPermission("slimefun.inventory.bypass")
                    || (Slimefun.getProtectionManager()
                    .hasPermission(player, block.getLocation(), Interaction.INTERACT_BLOCK));
            }

            @Override
            public int[] getSlotsAccessedByItemTransport(ItemTransportFlow flow) {
                if (flow == ItemTransportFlow.INSERT) {
                    return new int[]{INPUT_SLOT};
                } else if (flow == ItemTransportFlow.WITHDRAW) {
                    return new int[]{OUTPUT_SLOT};
                }
                return new int[0];
            }

            @Override
            public void newInstance(@NotNull BlockMenu menu, @NotNull Block block) {
                menu.addMenuClickHandler(VOID_SLOT, (p, slot, item, action) -> {
                    if (!action.isShiftClicked() && !action.isRightClicked()) toggleVoid(menu);
                    return false;
                });
                menu.addMenuClickHandler(ITEM_SET_SLOT, (p, slot, item, action) -> {
                    final QuantumCache cache = CACHES.get(menu.getLocation());
                    if (action.isShiftClicked()) {
                        return false;
                    } else if (cache != null
                        && cache.supportsCustomMaxAmount()
                        && p.getItemOnCursor().getType() == Material.AIR) {
                        p.closeInventory();
                        p.sendMessage(Lang.getString(
                            "messages.normal-operation.quantum_storage.waiting_for_input_custom_max_amount_new"));
                        ChatUtils.awaitInput(p, s -> {
                            // Catching the error is cleaner than directly validating the string
                            try {
                                if (s.isBlank()) {
                                    return;
                                }
                                long newMax = Math.max(1, Math.min(Calculator.calculate(s).longValue(), maxAmount));
                                if (newMax > MAX_AMOUNT) {
                                    p.sendMessage(Lang.getString(
                                        "messages.unsupported-operation.quantum_storage.invalid_custom_max_amount_new"));
                                    return;
                                }
                                setCustomMaxAmount(menu, p, newMax);
                            } catch (NumberFormatException e) {
                                p.sendMessage(Lang.getString(
                                    "messages.unsupported-operation.quantum_storage.invalid_custom_max_amount_new"));
                                p.sendMessage(e.getMessage());
                            }
                        });
                    } else {
                        setItem(menu, p);
                    }
                    return false;
                });

                if (Networks.getConfigManager().isFastInteractQuantum()) {
                    // Insert all
                    int INSERT_ALL_SLOT = 16;
                    menu.replaceExistingItem(INSERT_ALL_SLOT, Icon.QUICK_INPUT);
                    menu.addMenuClickHandler(
                        INSERT_ALL_SLOT, (pl, slot, item, action) -> {
                            insertAll(pl, menu, block);
                            return false;
                        }
                    );

                    // Extract all
                    int EXTRACT_SLOT = 17;
                    menu.replaceExistingItem(EXTRACT_SLOT, Icon.QUICK_OUTPUT);
                    menu.addMenuClickHandler(
                        EXTRACT_SLOT, (pl, slot, item, action) -> {
                            extract(pl, menu, block, action);
                            return false;
                        }
                    );
                }

                // Cache may exist if placed with items held inside.
                QuantumCache cache = CACHES.get(block.getLocation());
                if (cache == null) {
                    cache = addCache(menu);
                }
                if (cache != null) {
                    menu.replaceExistingItem(VOID_SLOT, voidButton(cache.isVoidExcess()));
                    updateDisplayItem(menu, cache);
                }
            }
        };
    }

    /**
     * Quick Insert uses the real accepted amount, not the previously observed
     * capacity, and keeps the player's source and cache update in one monitor.
     * The explicit capacity limit preserves historical Quick Insert behavior
     * when Void Excess is enabled (it must not destroy an entire full inventory).
     */
    public synchronized void insertAll(@NotNull Player p, @NotNull BlockMenu menu, @NotNull Block b) {
        final QuantumCache cache = CACHES.get(menu.getLocation());
        if (cache == null) {
            return;
        }
        QuantumCacheLifecycle.withCurrent(CACHES, menu.getLocation(), cache, current -> {
            final ItemStack storedItem = current.getItemStack();
            if (storedItem == null || isNestedQuantumStorage(storedItem)) {
                return;
            }
            final PlayerInventory inventory = p.getInventory();
            final ItemStack[] contents = inventory.getContents();
            for (int slot = 0; slot < contents.length; slot++) {
                final ItemStack source = contents[slot];
                if (source == null || source.getType() == Material.AIR
                    || isNestedQuantumStorage(source) || !StackUtils.itemsMatch(current, source)) {
                    continue;
                }

                // Reserve only the real available capacity. The offer clone allows
                // the live cache's accepted amount to be reconciled before changing
                // the player's actual source stack.
                final long available = Math.max(0L, current.getLimitLong() - current.getAmountLong());
                final int offered = (int) Math.min((long) source.getAmount(), available);
                if (offered <= 0) {
                    continue;
                }
                final ItemStack offer = source.clone();
                offer.setAmount(offered);
                NetworkUtils.clearNearbyNetworks(menu.getLocation());
                final int remainder = current.increaseMatchingAmount(offer);
                final int moved = offered - remainder;
                if (moved > 0) {
                    source.setAmount(source.getAmount() - moved);
                    if (source.getAmount() == 0) {
                        inventory.setItem(slot, null);
                    }
                }
            }
            syncBlock(b.getLocation(), current);
            updateDisplayItem(menu, current);
        });
    }

    /**
     * Quick Extract and Extract All return exactly the items the live cache has
     * actually withdrawn. Never construct outputs from a stale stored-count snapshot
     * or use clamping reduceAmount() after already giving the player items.
     */
    public synchronized void extract(
        @NotNull Player p, @NotNull BlockMenu menu, @NotNull Block b, @NotNull ClickAction action) {
        final QuantumCache cache = CACHES.get(menu.getLocation());
        if (cache == null) {
            return;
        }
        QuantumCacheLifecycle.withCurrent(CACHES, menu.getLocation(), cache, current -> {
            final ItemStack storedItem = current.getItemStack();
            if (storedItem == null || isNestedQuantumStorage(storedItem)) {
                return;
            }
            if (action.isShiftClicked() && action.isRightClicked()) {
                final ItemStack withdrawn = current.withdrawItem(64);
                if (withdrawn != null) {
                    ItemStackUtil.giveOrDropItem(p, withdrawn);
                }
            } else if (action.isRightClicked()) {
                final ItemStack withdrawn = current.withdrawItem(1);
                if (withdrawn != null) {
                    ItemStackUtil.giveOrDropItem(p, withdrawn);
                }
            } else {
                final PlayerInventory inventory = p.getInventory();
                final ItemStack[] contents = inventory.getStorageContents();
                for (int slot = 0; slot < contents.length; slot++) {
                    if (contents[slot] != null && contents[slot].getType() != Material.AIR) {
                        continue;
                    }
                    if (current.getAmountLong() <= 0) {
                        break;
                    }
                    NetworkUtils.clearNearbyNetworks(menu.getLocation());
                    final ItemStack withdrawn = current.withdrawItem(storedItem.getMaxStackSize());
                    if (withdrawn == null || withdrawn.getAmount() <= 0) {
                        break;
                    }
                    contents[slot] = withdrawn;
                }
                inventory.setStorageContents(contents);
                updateDisplayItem(menu, current);
            }
            syncBlock(b.getLocation(), current);
        });
    }

    private @Nullable QuantumCache addCache(@NotNull BlockMenu blockMenu) {
        final Location location = blockMenu.getLocation();
        synchronized (QuantumCacheLifecycle.initializationLock(location)) {
            if (QuantumCacheLifecycle.isRecentlyBroken(location)) {
                return null;
            }
            return initializeCache(blockMenu);
        }
    }

    // Under the location initialization lock; break also uses this to recover a
    // filled storage before its first post-restart tick.
    private @NotNull QuantumCache initializeCache(@NotNull BlockMenu blockMenu) {
        final Location location = blockMenu.getLocation();
        final QuantumCache registered = CACHES.get(location);
        if (registered != null) {
            return registered;
        }
        SlimefunBlockData blockData = StorageCacheUtils.getBlock(location);
        if (blockData == null) {
            return new QuantumCache(null, 0, this.maxAmount, false, this.supportsCustomMaxAmount);
        }
        final String amountString = blockData.getData(BS_AMOUNT);
        final String voidString = blockData.getData(BS_VOID);
        final long amount = parseStoredLong(amountString, 0L, 0L, MAX_AMOUNT);
        final boolean voidExcess = Boolean.parseBoolean(voidString);
        long maxAmount = this.maxAmount;
        if (this.supportsCustomMaxAmount) {
            final String customMaxAmountString = blockData.getData(BS_CUSTOM_MAX_AMOUNT);
            maxAmount = parseStoredLong(customMaxAmountString, this.maxAmount, 1L, this.maxAmount);
        }
        final ItemStack itemStack = blockMenu.getItemInSlot(ITEM_SLOT);

        QuantumCache cache = createCache(itemStack, blockMenu, amount, maxAmount, voidExcess, supportsCustomMaxAmount);

        final QuantumCache existing = CACHES.putIfAbsent(location.clone(), cache);
        return existing == null ? cache : existing;
    }

    private @NotNull QuantumCache createCache(
        @Nullable ItemStack itemStack,
        @NotNull BlockMenu menu,
        long amount,
        long maxAmount,
        boolean voidExcess,
        boolean supportsCustomMaxAmount) {
        final boolean nestedQuantumStorage = isNestedQuantumStorage(itemStack);
        if (nestedQuantumStorage) {
            Networks.getInstance().getLogger().warning(
                "Rejected a nested Network Quantum Storage at " + menu.getLocation()
                    + ". The placed storage was reset to an empty state to prevent duplication exploits.");
            menu.addItem(ITEM_SLOT, ItemStackUtil.getCleanItem(Icon.QUANTUM_STORAGE_NO_ITEM));
            final QuantumCache safeCache =
                new QuantumCache(null, 0, maxAmount, false, this.supportsCustomMaxAmount);
            syncBlock(menu.getLocation(), safeCache);
            return safeCache;
        }

        if (itemStack == null
            || itemStack.getType() == Material.AIR
            || isDisplayItem(itemStack)
            || StackUtils.isBlacklisted(itemStack)) {
            menu.addItem(ITEM_SLOT, ItemStackUtil.getCleanItem(Icon.QUANTUM_STORAGE_NO_ITEM));
            return new QuantumCache(null, 0, maxAmount, voidExcess, this.supportsCustomMaxAmount);
        } else {
            final ItemStack clone = decodeDisplay(itemStack, supportsCustomMaxAmount);
            final QuantumCache cache =
                new QuantumCache(clone, amount, maxAmount, voidExcess, this.supportsCustomMaxAmount);

            updateDisplayItem(menu, cache);
            return cache;
        }
    }

    static ItemStack decodeDisplay(ItemStack itemStack, boolean supportsCustomMaxAmount) {
        final ItemStack clone = itemStack.clone();
        final ItemMeta itemMeta = clone.getItemMeta();
        // The display appends Adventure components. Legacy string conversion loses
        // component formatting and events even when the stored item itself never changed.
        List<Component> lore = itemMeta.lore();
        int retained = lore == null ? 0 : Math.max(0, lore.size() - (supportsCustomMaxAmount ? 4 : 3));
        itemMeta.lore(retained == 0 ? null : lore.subList(0, retained));
        clone.setItemMeta(itemMeta);
        return clone;
    }

    private boolean isDisplayItem(@NotNull ItemStack itemStack) {
        return PersistentDataAPI.getBoolean(itemStack.getItemMeta(), Keys.newKey("display"));
    }

    protected void onBreak(@NotNull BlockBreakEvent event) {
        final Location location = event.getBlock().getLocation();
        final Object breakToken;
        final BlockMenu blockMenu;

        // The striped lock protects only the absent-cache initialization race.
        // Release it *before* awaiting the active cache monitor or dropping items:
        // ordinary ticks may enter storage-specific hooks that must not deadlock.
        synchronized (QuantumCacheLifecycle.initializationLock(location)) {
            breakToken = QuantumCacheLifecycle.markRecentlyBroken(location);
            blockMenu = StorageCacheUtils.getMenu(location);
            if (blockMenu != null && CACHES.get(blockMenu.getLocation()) == null) {
                // Recover the persisted count when breaking before the first tick.
                initializeCache(blockMenu);
            }
        }

        if (blockMenu != null) {
            final boolean retired = QuantumCacheLifecycle.retireCurrent(
                CACHES, blockMenu.getLocation(), cache -> {
                    if (cache.getAmountLong() > 0 && cache.getItemStack() != null) {
                        final ItemStack itemToDrop = this.getItem().clone();
                        final ItemMeta itemMeta = itemToDrop.getItemMeta();
                        DataTypeMethods.setCustom(
                            itemMeta, Keys.QUANTUM_STORAGE_INSTANCE, PersistentQuantumStorageType.TYPE, cache);
                        cache.addMetaLore(itemMeta);
                        itemToDrop.setItemMeta(itemMeta);
                        location.getWorld().dropItem(location.clone().add(0.5, 0.5, 0.5), itemToDrop);
                        event.setDropItems(false);
                    }
                    for (int slot : this.slotsToDrop) {
                        blockMenu.dropItems(location, slot);
                    }
                });
            if (!retired) {
                for (int slot : this.slotsToDrop) {
                    blockMenu.dropItems(location, slot);
                }
            }
        } else {
            final QuantumCache stale = CACHES.get(location);
            if (stale != null) {
                synchronized (stale) {
                    CACHES.remove(location, stale);
                }
            }
        }

        // Queued async ticks must see the break marker; expire it after two seconds
        // to avoid retaining a registry entry for every broken storage indefinitely.
        try {
            Bukkit.getScheduler().runTaskLater(Networks.getInstance(),
                () -> QuantumCacheLifecycle.clearBreakMarker(location, breakToken), 40L);
        } catch (RuntimeException | LinkageError exception) {
            Networks.getInstance().getLogger().fine(
                "Quantum Storage break-marker cleanup could not be scheduled: " + exception.getMessage());
        }
    }

    protected void onPlace(@NotNull BlockPlaceEvent event) {
        if (event.isCancelled()) {
            return;
        }
        final Location location = event.getBlock().getLocation();
        synchronized (QuantumCacheLifecycle.initializationLock(location)) {
            final ItemStack itemStack = event.getItemInHand();
            final ItemMeta itemMeta = itemStack.getItemMeta();
            final QuantumCache cache = Keys.getQuantumCache(itemMeta);
            if (cache != null && cache.getItemStack() != null && isNestedQuantumStorage(cache.getItemStack())) {
                event.getPlayer().sendMessage(NESTED_STORAGE_MESSAGE);
                event.setCancelled(true);
                return;
            }
            QuantumCacheLifecycle.clearBreakMarker(location);
            if (cache == null || (cache.getItemStack() != null && StackUtils.isBlacklisted(cache.getItemStack()))) {
                return;
            }
            syncBlock(location, cache);
            CACHES.put(location.clone(), cache);
        }
    }

    private static long parseStoredLong(
        @Nullable String value, long fallback, long minimum, long maximum) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Math.max(minimum, Math.min(maximum, Long.parseLong(value)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public boolean supportsCustomMaxAmount() {
        return this.supportsCustomMaxAmount;
    }

    @Override
    public boolean canStack(@NotNull ItemMeta sfItemMeta, @NotNull ItemMeta itemMeta) {
        return sfItemMeta.getPersistentDataContainer().equals(itemMeta.getPersistentDataContainer());
    }

    // Keep here for SlimeAEPlugin used it, don't delete it
    public static boolean isBlacklisted(@NotNull ItemStack itemStack) {
        return StackUtils.isBlacklisted(itemStack) || isNestedQuantumStorage(itemStack);
    }

    // see https://b23.tv/BV1ZMXuBpEAz
    private static boolean dupeDetect(Block storage, Player player) {
        for (BlockFace face : NetworkDirectional.VALID_FACES) {
            NodeDefinition definition = NetworkStorage.getNode(storage.getRelative(face).getLocation());
            if (definition != null && definition.getNode() != null) {
                if (definition.getNode().getRoot().getCellsSize() != 0) {
                    Networks.getInstance()
                        .getLogger()
                        .warning(String.format(
                            Lang.getString("messages.unsupported-operation.quantum_storage.may_duping"),
                            player.getName(),
                            storage.getLocation()
                        ));
                    player.sendMessage(Lang.getString("messages.unsupported-operation.quantum_storage.dangerous_operation"));
                    return true;
                }
            }
        }
        return false;
    }
}

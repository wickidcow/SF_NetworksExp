package io.github.sefiraat.networks.slimefun.network;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.BS_AMOUNT;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.BS_CUSTOM_MAX_AMOUNT;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.BS_VOID;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.INPUT_SLOT;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.ITEM_SLOT;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.OUTPUT_SLOT;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.decodeDisplay;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.getCaches;
import static io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage.renderDisplay;
import static io.papermc.paper.datacomponent.DataComponentTypes.CUSTOM_MODEL_DATA;
import static io.papermc.paper.datacomponent.DataComponentTypes.LORE;

/** A console preview authorizes an exact list of loaded caches for at most one minute. */
public final class QuantumItemDoctor {
    private static final NamespacedKey ID = NamespacedKey.fromString("slimefun:slimefun_item");
    private static Preview pending;
    private static Batch active;
    private static final int MAX_BATCH = 16;
    private static final int MAX_LORE_ITEM_BYTES = 32 * 1024;
    private static final long SAVE_TIMEOUT_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
    private static final long MAX_BYTES = 4L * 1024 * 1024;

    private QuantumItemDoctor() { }

    public static void reset() {
        if (active != null) active.cancel();
        active = null;
        pending = null;
    }

    private record Entry(Location location, State state, String worldName) {
        Entry(Location location, State state) {
            this(location, state, location.getWorld().getName());
        }
    }
    private record Preview(UUID token, long created, List<Entry> entries, boolean bulk) { }

    private static void offer(CommandSender sender, List<Entry> entries, boolean bulk) {
        UUID token = UUID.randomUUID();
        Bukkit.getScheduler().runTaskLater(Networks.getInstance(), () -> {
            if (pending != null && pending.token.equals(token)) pending = null;
        }, 1200L);
        pending = new Preview(token, System.nanoTime(), List.copyOf(entries), bulk);
        sender.sendMessage("Back up first. Confirm within 60 seconds:");
        sender.sendMessage("networks doctor quantum confirm " + token);
    }

    private static String describe(Entry entry) {
        Location loc = entry.location;
        return entry.state.id + " x" + entry.state.amount + " at " + entry.worldName
            + " " + loc.getBlockX() + " " + loc.getBlockY() + " " + loc.getBlockZ() + " | " + entry.state.change;
    }

    public static void run(CommandSender sender, String[] args) {
        if (sender != Bukkit.getConsoleSender() || !Bukkit.isPrimaryThread()) {
            sender.sendMessage("Quantum updates require the local server console.");
            return;
        }
        if (active != null) {
            sender.sendMessage("Wait for the current quantum batch to finish.");
            return;
        }
        Preview previous = pending;
        pending = null;
        try {
            boolean confirm = args.length == 4 && args[2].equalsIgnoreCase("confirm");
            boolean lore = args.length == 7 && args[2].equalsIgnoreCase("lore");
            Location location;
            if (confirm) {
                if (previous == null || !previous.token.toString().equals(args[3])
                    || System.nanoTime() - previous.created >= 60_000_000_000L) {
                    sender.sendMessage("Quantum preview missing, expired or already used. Preview again.");
                    return;
                }
                new Batch(sender, null, previous, false).start();
                return;
            } else if (bulkMode(args) != null) {
                boolean scanLore = bulkMode(args) == BulkMode.LORE;
                require("Lore repair requires an empty server. Pause transfers and keep players offline.",
                    !scanLore || Bukkit.getOnlinePlayers().isEmpty());
                World world = args.length == 4 ? Bukkit.getWorld(args[3]) : null;
                require("World is not loaded.", args.length == 3 || world != null);
                new Batch(sender, world, null, scanLore).start();
                return;
            } else if (args.length == 6 || lore) {
                int offset = lore ? 3 : 2;
                var world = Bukkit.getWorld(args[offset]);
                if (world == null) throw new IllegalArgumentException();
                location = new Location(world, Integer.parseInt(args[offset + 1]), Integer.parseInt(args[offset + 2]),
                    Integer.parseInt(args[offset + 3]));
            } else {
                sender.sendMessage("Usage: networks doctor quantum [lore] <world> <x> <y> <z> or networks doctor quantum <bulk|bulk-lore> [world]");
                return;
            }

            QuantumCache cache = getCaches().get(location);
            if (cache == null) throw new IllegalStateException();
            synchronized (cache) {
                State current = inspect(location, cache, lore, null);
                Entry entry = new Entry(location, current);
                sender.sendMessage("Quantum preview (no writes): " + describe(entry));
                offer(sender, List.of(entry), false);
            }
        } catch (Refused failure) {
            sender.sendMessage("Quantum update refused: " + failure.getMessage());
        } catch (RuntimeException | LinkageError failure) {
            sender.sendMessage("Quantum update refused. Check coordinates, cache, idle slots and exact item metadata.");
        }
    }

    enum BulkMode { MODEL, LORE }

    static BulkMode bulkMode(String[] args) {
        if (args.length != 3 && args.length != 4) return null;
        if ("bulk".equalsIgnoreCase(args[2])) return BulkMode.MODEL;
        return "bulk-lore".equalsIgnoreCase(args[2]) ? BulkMode.LORE : null;
    }

    // An asynchronous read belongs to exactly one index of the immutable confirmation list.
    record SlotRead(int index, CompletableFuture<?> receipt) {
        CompletableFuture<?> forEntry(int current) {
            return index == current ? receipt : null;
        }
    }

    /** Read a rolling catalog for preview. Confirmation consumes only the frozen entries. */
    private static final class Batch extends BukkitRunnable {
        private final CommandSender sender;
        private final World world;
        private final Preview approved;
        private final Iterator<Map.Entry<Location, QuantumCache>> cursor;
        private final List<Entry> selected = new ArrayList<>();
        private int processed;
        private int deferred;
        private int skipped;
        private int updated;
        private long retained;
        private SlotRead slotRead;
        private final boolean scanLore;
        private final Map<String, Integer> reasons = new java.util.LinkedHashMap<>();
        private CompletableFuture<?> saving;
        private long submitted;

        Batch(CommandSender sender, World world, Preview approved, boolean scanLore) {
            this.scanLore = scanLore;
            this.sender = sender;
            this.world = world;
            this.approved = approved;
            cursor = approved == null ? getCaches().entrySet().iterator() : null;
        }

        void start() {
            runTaskTimer(Networks.getInstance(), 1L, 1L);
            active = this;
            if (approved != null && !approved.bulk) {
                run(); // A lore confirmation first requests the original stored bytes off-thread.
                return;
            }
            sender.sendMessage(approved == null ? "Quantum bulk preview started. No writes."
                : "Confirming " + approved.entries.size() + " quantum updates individually.");
        }

        @Override
        public void run() {
            try {
                if (approved == null) scan();
                else if (saving != null) checkSave();
                else applyOne();
            } catch (RuntimeException | LinkageError failure) {
                reset();
                Networks.getInstance().getLogger().log(java.util.logging.Level.SEVERE,
                    "Quantum batch stopped after " + updated + " verified updates", failure);
                sender.sendMessage("Quantum batch stopped. Verified updates: " + updated
                    + ". Stop transfers and check logs and storage before retrying.");
            }
        }

        private void scan() {
            if (scanLore && !Bukkit.getOnlinePlayers().isEmpty()) {
                reset();
                sender.sendMessage("Quantum lore preview cancelled. Keep players offline.");
                return;
            }
            long start = System.nanoTime();
            for (int i = 0; i < 4 && (i == 0 || System.nanoTime() - start < 2_000_000L); i++) {
                if (!cursor.hasNext() || selected.size() == MAX_BATCH) {
                    boolean more = cursor.hasNext();
                    reset();
                    sender.sendMessage("Quantum bulk preview: " + selected.size() + " eligible, " + skipped
                        + " skipped, " + deferred + " over byte budget." + (more ? " Batch full. Preview again for remaining caches." : ""));
                    reasons.forEach((reason, count) -> sender.sendMessage("Quantum skipped x" + count + " | " + reason));
                    for (Entry entry : selected) sender.sendMessage(describe(entry));
                    if (!selected.isEmpty()) offer(sender, selected, true);
                    return;
                }
                var item = cursor.next();
                Location loc = item.getKey().clone();
                if (!loc.isWorldLoaded() || (world != null && loc.getWorld() != world)) continue;
                QuantumCache cache = item.getValue();
                try {
                    synchronized (cache) {
                        boolean replaced = getCaches().get(loc) != cache;
                        if (replaced || cache.getAmountLong() <= 0) {
                            String reason = replaced ? "Cache replaced." : reserveIssue(cache.getAmountLong());
                            reasons.merge(reason, 1, Integer::sum);
                            skipped++;
                            continue;
                        }
                        State state = inspect(loc, cache, scanLore, null);
                        long size = state.payloadBytes();
                        if (size > MAX_BYTES - retained) {
                            deferred++;
                            continue;
                        }
                        selected.add(new Entry(loc, state));
                        retained += size;
                    }
                } catch (Refused failure) {
                    reasons.merge(failure.getMessage(), 1, Integer::sum);
                    skipped++;
                }
            }
        }

        // Poll from the server thread. Never carry a cache monitor over a database read.
        private byte[][] originalSlots(State state) {
            require("Storage changed. Preview again.", Bukkit.getOnlinePlayers().isEmpty() && state.revisionsMatch(0, 0));
            CompletableFuture<?> reading = slotRead == null ? null : slotRead.forEntry(processed);
            if (reading == null) {
                try {
                    var controller = Slimefun.getDatabaseManager().getBlockDataController();
                    Method read = controller.getClass().getMethod("readQuantumLoreAsync", SlimefunBlockData.class);
                    reading = (CompletableFuture<?>) read.invoke(controller, state.data);
                    require("No inventory read receipt.", reading != null);
                    slotRead = new SlotRead(processed, reading);
                    submitted = System.nanoTime();
                    return null;
                } catch (ReflectiveOperationException failure) {
                    throw new Refused("Original Quantum inventory unavailable. Check the Legacy build.");
                }
            }
            if (!reading.isDone()) {
                require("Inventory read timed out. Nothing written.", System.nanoTime() - submitted < SAVE_TIMEOUT_NANOS);
                return null;
            }
            require("Inventory read failed. Nothing written.", !reading.isCompletedExceptionally());
            if (reading.resultNow() instanceof byte[][] slots && slots.length == 2
                && slots[0] != null && slots[1] != null) return slots;
            throw new Refused("Incomplete Quantum inventory. Nothing written.");
        }

        private void applyOne() {
            Entry entry = approved.entries.get(processed);
            State state = entry.state;
            try {
                byte[][] saved = state.lore ? originalSlots(state) : null;
                if (state.lore && saved == null) return;
                synchronized (state.cache) {
                    require("Cache changed.", entry.location.isWorldLoaded() && getCaches().get(entry.location) == state.cache);
                    State current = inspect(entry.location, state.cache, state.lore, saved);
                    require(approved.bulk ? "Storage changed." : "Quantum storage changed. Preview again.",
                        current.matches(state));
                    // Resolve the optional Legacy contract before touching either live copy.
                    var controller = Slimefun.getDatabaseManager().getBlockDataController();
                    Method save = requireSaveSupport(controller, entry.location, state.lore);
                    publish(entry.location, current);
                    // After submission we must never restore a snapshot over a later transfer.
                    try {
                        saving = (CompletableFuture<?>) (state.lore
                            ? save.invoke(controller, current.data, saved)
                            : save.invoke(controller, current.data));
                        processed++;
                        if (saving == null) throw new IllegalStateException("Missing save receipt");
                        submitted = System.nanoTime();
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                        throw new UncertainWrite(entry.location, failure);
                    }
                }
            } catch (Refused failure) {
                processed++;
                skipped++;
                if (!approved.bulk) {
                    reset();
                    sender.sendMessage("Quantum update refused: " + failure.getMessage());
                    return;
                }
                sender.sendMessage("Quantum skipped: " + describe(entry) + " | " + failure.getMessage());
                finishIfLast();
            }
        }

        private void checkSave() {
            Entry entry = approved.entries.get(processed - 1);
            State state = entry.state;
            try {
                if (!saving.isDone()) {
                    if (System.nanoTime() - submitted < SAVE_TIMEOUT_NANOS) return;
                    throw new IllegalStateException("Inventory save timed out. A queued save may still complete.");
                }
                if (saving.isCompletedExceptionally()) {
                    if (saving.isCancelled()) throw new IllegalStateException("Inventory save cancelled");
                    throw new IllegalStateException("Inventory save failed", saving.exceptionNow());
                }
                synchronized (state.cache) {
                    require("Storage changed during save.", published(entry.location, state));
                    var machine = SlimefunItem.getById(state.data.getSfId());
                    require("Quantum block changed during save.", machine instanceof NetworkQuantumStorage
                        && !machine.isDisabled() && entry.location.getBlock().getType() == machine.getItem().getType());
                    requireSaveSupport(Slimefun.getDatabaseManager().getBlockDataController(), entry.location, state.lore);
                }
            } catch (RuntimeException | LinkageError failure) {
                throw new UncertainWrite(entry.location, failure);
            }
            saving = null;
            updated++;
            if (!approved.bulk) {
                reset();
                sender.sendMessage("Quantum " + (state.lore ? "lore" : "model") + " updated and read back: " + state.id + " x" + state.amount
                    + ". Save queue completed. Verify again after a normal restart.");
                return;
            }
            sender.sendMessage("Quantum updated: " + describe(entry));
            finishIfLast();
        }

        private void finishIfLast() {
            if (processed == approved.entries.size()) {
                reset();
                sender.sendMessage("Quantum bulk complete: " + updated + " verified, " + skipped
                    + " skipped. Verify again after a normal restart.");
            }
        }
    }

    private record State(QuantumCache cache, SlimefunBlockData data, BlockMenu menu, String id, boolean lore, String change,
                         long cacheRevision, long menuRevision,
                         long amount, long limit, boolean voiding, byte[] before, byte[] after,
                         byte[] display, byte[] replacement, byte[] output) {
        long payloadBytes() {
            return (long) before.length + after.length + display.length + replacement.length
                + (output == null ? 0 : output.length);
        }

        boolean revisionsMatch(long cacheWrites, long menuWrites) {
            return cache.getMutationRevision() == cacheRevision + cacheWrites
                && changeSequence(menu) == menuRevision + menuWrites;
        }

        boolean matches(State other) {
            return cache == other.cache && data == other.data && menu == other.menu && id.equals(other.id) && lore == other.lore
                && cacheRevision == other.cacheRevision && menuRevision == other.menuRevision
                && amount == other.amount && limit == other.limit && voiding == other.voiding
                && Arrays.equals(before, other.before) && Arrays.equals(after, other.after)
                && Arrays.equals(display, other.display) && Arrays.equals(replacement, other.replacement)
                && Arrays.equals(output, other.output);
        }
    }

    private static final class Refused extends IllegalStateException {
        Refused(String reason) { super(reason); }
    }

    private static void require(String reason, boolean ok) {
        if (!ok) throw new Refused(reason);
    }

    private static byte[] bytes(ItemStack item) {
        return item == null || item.getType().isAir() ? null : item.serializeAsBytes();
    }

    private static ItemStack detached(byte[] bytes) {
        ItemStack item = ItemStack.deserializeBytes(bytes);
        require("Native item bytes changed on decode.", Arrays.equals(bytes, item.serializeAsBytes()));
        return item;
    }

    private static boolean owned(Location loc, State s) {
        return !Networks.isDrawerMaintenanceOnly() && !DataSource.isGameplayQuarantined()
            && loc.isWorldLoaded() && loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)
            && getCaches().get(loc) == s.cache && !QuantumCacheLifecycle.isRecentlyBroken(loc)
            && StorageCacheUtils.getBlock(loc) == s.data && s.data.isDataLoaded() && !s.data.isPendingRemove()
            && s.data.getBlockMenu() == s.menu && loc.equals(s.menu.getLocation()) && !s.menu.hasViewer()
            && s.cache.getAmountLong() == s.amount && s.cache.getLimitLong() == s.limit
            && s.cache.isVoidExcess() == s.voiding
            && Long.toString(s.amount).equals(s.data.getData(BS_AMOUNT))
            && Boolean.toString(s.voiding).equals(s.data.getData(BS_VOID))
            && (!s.cache.supportsCustomMaxAmount() || Long.toString(s.limit).equals(s.data.getData(BS_CUSTOM_MAX_AMOUNT)))
            && bytes(s.menu.getItemInSlot(INPUT_SLOT)) == null
            && Arrays.equals(s.output, bytes(s.menu.getItemInSlot(OUTPUT_SLOT)));
    }

    @SuppressWarnings("UnstableApiUsage")
    static String reserveIssue(long amount) {
        return amount == 0 ? "Zero reserve. Check physical outputs with networks doctor items."
            : "Invalid reserve. Check the saved balance.";
    }

    private static State inspect(Location loc, QuantumCache cache, boolean lore, byte[][] saved) {
        if (lore) require("Lore repair requires an empty server. Pause transfers and keep players offline.",
            Bukkit.getOnlinePlayers().isEmpty());
        require("Chunk is not loaded.", loc.isWorldLoaded() && loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4));
        var data = StorageCacheUtils.getBlock(loc);
        require("Block data unavailable.", data != null && data.isDataLoaded() && !data.isPendingRemove());
        var menu = data.getBlockMenu();
        var machine = SlimefunItem.getById(data.getSfId());
        if (cache.getAmountLong() <= 0) throw new Refused(reserveIssue(cache.getAmountLong()));
        require("Machine identity or capacity mismatch.", menu != null && machine instanceof NetworkQuantumStorage && !machine.isDisabled()
            && loc.getBlock().getType() == machine.getItem().getType()
            && cache.getAmountLong() > 0 && cache.getAmountLong() <= cache.getLimitLong()
            && cache.getLimitLong() <= ((NetworkQuantumStorage) machine).getMaxAmount());
        long cacheRevision = cache.getMutationRevision();
        long menuRevision = changeSequence(menu);
        require("Change counter exhausted.", cacheRevision < Long.MAX_VALUE - 1
            && menuRevision >= 0 && menuRevision < Long.MAX_VALUE - 1);
        if (lore) {
            ItemStack input = menu.getItemInSlot(INPUT_SLOT);
            require("Close viewers and clear the input before a lore preview.", !menu.hasViewer()
                && (input == null || input.getType().isAir()));
            require("No buffered item to verify.", menu.getItemInSlot(OUTPUT_SLOT) != null);
        }
        byte[] before = bytes(cache.getItemStack());
        require("No stored item.", before != null);
        require("Stored item exceeds the lore preview budget.", !lore || before.length <= MAX_LORE_ITEM_BYTES);
        ItemStack old = detached(before);
        String id = old.getItemMeta().getPersistentDataContainer().get(ID, PersistentDataType.STRING);
        require("Unsupported or private item.", id != null && id.matches("[A-Z0-9_]{1,120}") && old.getAmount() == 1
            && !StackUtils.isBlacklisted(old) && !id.contains("QUANTUM_STORAGE") && !id.contains("BACKPACK")
            && !id.startsWith("DK2_") && !id.startsWith("IE_MOB_DATA_CARD") && !id.startsWith("NTW_REMOTE"));
        var definition = SlimefunItem.getById(id);
        require("Item is unavailable.", definition != null && !definition.isDisabled() && id.equals(definition.getId())
            && !(definition instanceof NetworkQuantumStorage));
        ItemStack fresh = detached(definition.getItem().serializeAsBytes());
        ItemStack output = definition.getRecipeOutput();
        require("No recipe output to verify.", output != null);
        ItemStack recipe = detached(output.serializeAsBytes());
        fresh.setAmount(1);
        recipe.setAmount(1);
        byte[] reference = fresh.serializeAsBytes();
        require("Recipe differs from the registered item.", Arrays.equals(reference, recipe.serializeAsBytes()));
        require("Already matches the registered item.", !Arrays.equals(before, reference));
        ItemStack candidate = old.clone();
        String change;
        if (lore) {
            ItemStack witness = menu.getItemInSlot(OUTPUT_SLOT);
            require("An unchanged, stackable recipe output is required.",
                verifiedOutput(old, fresh, recipe, witness, reference));
            candidate.copyDataFrom(fresh, key -> key.equals(LORE));
            change = "historical lore only, preserving output x" + witness.getAmount();
        } else {
            var prior = old.getData(CUSTOM_MODEL_DATA);
            var target = fresh.getData(CUSTOM_MODEL_DATA);
            require("Target model is not a single positive integer.", target != null && target.colors().isEmpty() && target.flags().isEmpty() && target.strings().isEmpty()
                && target.floats().size() == 1 && validTarget(target.floats().getFirst()));
            require("Model is not an approved same-ID source.", prior == null ? !old.isDataOverridden(CUSTOM_MODEL_DATA)
                : prior.colors().isEmpty() && prior.flags().isEmpty() && prior.strings().isEmpty()
                    && prior.floats().size() == 1 && (Float.compare(prior.floats().getFirst(), 0F) == 0
                        || QuantumModelAliases.allows(id, prior.floats().getFirst(), target.floats().getFirst())));
            candidate.copyDataFrom(fresh, key -> key.equals(CUSTOM_MODEL_DATA));
            change = "model " + (prior == null ? "absent" : Integer.toString(prior.floats().getFirst().intValue())) + " -> "
            + target.floats().getFirst().intValue();
        }
        byte[] after = candidate.serializeAsBytes();
        require("Additional metadata differs. Item protected.", Arrays.equals(after, reference) && candidate.isSimilar(fresh)
            && fresh.isSimilar(candidate) && !Arrays.equals(before, after));
        byte[] display = renderDisplay(old, cache, menu).serializeAsBytes();
        ItemStack nextDisplay = renderDisplay(candidate, cache, menu);
        byte[] replacement = nextDisplay.serializeAsBytes();
        require("The menu cannot restore the exact item.", Arrays.equals(after, decodeDisplay(detached(replacement), cache.supportsCustomMaxAmount()).serializeAsBytes()));
        State s = new State(cache, data, menu, id, lore, change, cacheRevision, menuRevision, cache.getAmountLong(), cache.getLimitLong(),
            cache.isVoidExcess(), before, after, display, replacement, bytes(menu.getItemInSlot(OUTPUT_SLOT)));
        require("Storage changed or busy. Close viewers and check the display.", owned(loc, s) && Arrays.equals(before, bytes(cache.getItemStack()))
            && Arrays.equals(display, bytes(menu.getItemInSlot(ITEM_SLOT))) && s.revisionsMatch(0, 0));
        if (lore) {
            require("Quantum item exceeds the lore preview budget.", s.payloadBytes() <= 256 * 1024L);
            var controller = Slimefun.getDatabaseManager().getBlockDataController();
            requireSaveSupport(controller, loc, true);
            try {
                var check = controller.getClass().getMethod("canRepairQuantumLore", SlimefunBlockData.class, ItemStack.class, byte[][].class);
                require("Saved display is unsettled or does not match the historical lore conversion.",
                    Boolean.TRUE.equals(check.invoke(controller, data, nextDisplay, saved)));
            } catch (ReflectiveOperationException failure) {
                throw new Refused("Verified lore repairs unavailable. Check the Legacy build and saved inventory.");
            }
        }
        if (!lore) {
            require("Existing output would stop stacking with the reserve. Check slot 7. Nothing changed.",
                preservesOutput(old, candidate, menu.getItemInSlot(OUTPUT_SLOT)));
            requireSettledModel(Slimefun.getDatabaseManager().getBlockDataController(), data, nextDisplay);
        }
        return s;
    }

    // An already stackable buffer must not be stranded by publishing a new reserve model.
    static boolean preservesOutput(ItemStack old, ItemStack candidate, ItemStack output) {
        return output == null || output.getType().isAir()
            || (!old.isSimilar(output) && !output.isSimilar(old))
            || (candidate.isSimilar(output) && output.isSimilar(candidate));
    }

    // An older Legacy build has only the final verified save. New builds can additionally
    // reject a changed display baseline during preview and again before live publication.
    static void requireSettledModel(Object controller, SlimefunBlockData data, ItemStack display) {
        try {
            Method check = controller.getClass().getMethod("canRepairQuantumModel", SlimefunBlockData.class, ItemStack.class);
            require("Saved display or buffers differ. Let the unit settle, save and restart before review.",
                Boolean.TRUE.equals(check.invoke(controller, data, display)));
        } catch (NoSuchMethodException legacy) {
            // Preserve the v85/v86 model contract. The output check above is independent of core.
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new Refused("Could not verify the saved Quantum display. Nothing changed.");
        }
    }

    // A same-ID item or a matching plain-text tooltip is not evidence of interchangeability.
    static boolean verifiedOutput(ItemStack old, ItemStack fresh, ItemStack recipe, ItemStack witness, byte[] reference) {
        return witness != null && witness.getMaxStackSize() > 1
            && witness.getAmount() > 0 && witness.getAmount() <= witness.getMaxStackSize()
            && old.getType() == fresh.getType() && !old.isSimilar(fresh) && !fresh.isSimilar(old)
            && fresh.isSimilar(recipe) && recipe.isSimilar(fresh)
            && fresh.isSimilar(witness) && witness.isSimilar(fresh)
            && Arrays.equals(witness.asOne().serializeAsBytes(), reference);
    }

    static boolean validTarget(float value) {
        return value > 0 && value <= 16_777_216 && value == Math.rint(value);
    }

    private static final class UncertainWrite extends IllegalStateException {
        UncertainWrite(Location location, Throwable cause) {
            super(location.toString(), cause);
        }
    }

    // Other supported cores may lack these Legacy-only APIs. Never substitute a best-effort save.
    private static long changeSequence(BlockMenu menu) {
        try {
            if (menu.getClass().getMethod("captureChangeSequence").invoke(menu) instanceof Long sequence) {
                return sequence;
            }
        } catch (ReflectiveOperationException failure) {
            throw new Refused("Menu change tracking unavailable. Check the installed core.");
        }
        throw new Refused("Unsupported menu change sequence.");
    }

    private static Method requireSaveSupport(Object controller, Location loc, boolean lore) {
        try {
            Class<?> type = controller.getClass();
            Method save = lore ? type.getMethod("saveQuantumLoreAsync", SlimefunBlockData.class, byte[][].class)
                : type.getMethod("saveCurrentBlockInventoryAsync", SlimefunBlockData.class);
            require("Unsupported save receipt.", save.getReturnType() == CompletableFuture.class);
            require("Inventory recovery is pending.",
                Boolean.FALSE.equals(type.getMethod("isInventoryMutationBlocked", Location.class).invoke(controller, loc)));
            return save;
        } catch (ReflectiveOperationException failure) {
            throw new Refused("Current-owner inventory saves unavailable. Check the installed core.");
        }
    }

    private static boolean published(Location loc, State s) {
        return owned(loc, s) && Arrays.equals(s.after, bytes(s.cache.getItemStack()))
            && Arrays.equals(s.replacement, bytes(s.menu.getItemInSlot(ITEM_SLOT)))
            && s.revisionsMatch(1, 1);
    }

    private static void publish(Location loc, State s) {
        ItemStack original = s.cache.getItemStack();
        ItemStack candidate = detached(s.after);
        ItemStack display = detached(s.replacement);
        require("Storage changed before writing.", owned(loc, s) && original == s.cache.getItemStack()
            && Arrays.equals(s.before, bytes(original)) && Arrays.equals(s.display, bytes(s.menu.getItemInSlot(ITEM_SLOT)))
            && s.revisionsMatch(0, 0));
        try {
            // No slot callback between the ownership check and readback. The menu still marks itself dirty.
            s.menu.replaceExistingItem(ITEM_SLOT, display, false);
            require("Display readback failed.", owned(loc, s) && Arrays.equals(s.replacement, bytes(s.menu.getItemInSlot(ITEM_SLOT)))
                && Arrays.equals(s.before, bytes(s.cache.getItemStack())) && s.revisionsMatch(0, 1));
            s.cache.setItemStack(candidate);
            require("Template readback failed.", published(loc, s));
        } catch (RuntimeException | LinkageError failure) {
            try {
                // Never undo a newer transfer, even if the old bytes have returned.
                boolean wroteTemplate = s.cache.getItemStack() == candidate;
                boolean wroteDisplay = Arrays.equals(s.replacement, bytes(s.menu.getItemInSlot(ITEM_SLOT)));
                require("Ownership lost.", owned(loc, s) && s.revisionsMatch(wroteTemplate ? 1 : 0, wroteDisplay ? 1 : 0));
                if (s.cache.getItemStack() == candidate && Arrays.equals(s.after, bytes(candidate))) {
                    s.cache.setItemStack(original);
                }
                require("Template changed during rollback.", Arrays.equals(s.before, bytes(s.cache.getItemStack())));
                if (Arrays.equals(s.replacement, bytes(s.menu.getItemInSlot(ITEM_SLOT)))) {
                    s.menu.replaceExistingItem(ITEM_SLOT, detached(s.display), false);
                }
                require("Rollback could not be verified.", owned(loc, s) && Arrays.equals(s.display, bytes(s.menu.getItemInSlot(ITEM_SLOT)))
                    && Arrays.equals(s.before, bytes(s.cache.getItemStack())));
            } catch (RuntimeException | LinkageError rollback) {
                if (failure != rollback) failure.addSuppressed(rollback);
                throw new UncertainWrite(loc, failure);
            }
            throw new Refused("Write failed. Original display and cache verified.");
        }
    }
}

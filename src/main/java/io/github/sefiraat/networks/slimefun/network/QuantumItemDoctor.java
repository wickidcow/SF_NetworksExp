package io.github.sefiraat.networks.slimefun.network;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitRunnable;
import java.util.UUID;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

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

/** A console preview authorizes an exact list of loaded caches for at most one minute. */
public final class QuantumItemDoctor {
    private static final NamespacedKey ID = NamespacedKey.fromString("slimefun:slimefun_item");
    private static Preview pending;
    private static Batch active;
    private static final int MAX_BATCH = 16;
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
            + " " + loc.getBlockX() + " " + loc.getBlockY() + " " + loc.getBlockZ() + " | model " + entry.state.change;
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
            Location location;
            if (confirm) {
                if (previous == null || !previous.token.toString().equals(args[3])
                    || System.nanoTime() - previous.created >= 60_000_000_000L) {
                    sender.sendMessage("Quantum preview missing, expired or already used. Preview again.");
                    return;
                }
                if (previous.bulk) {
                    new Batch(sender, null, previous).start();
                    return;
                }
                location = previous.entries.getFirst().location;
            } else if ((args.length == 3 || args.length == 4) && args[2].equalsIgnoreCase("bulk")) {
                World world = args.length == 4 ? Bukkit.getWorld(args[3]) : null;
                require("World is not loaded.", args.length == 3 || world != null);
                new Batch(sender, world, null).start();
                return;
            } else if (args.length == 6) {
                var world = Bukkit.getWorld(args[2]);
                if (world == null) throw new IllegalArgumentException();
                location = new Location(world, Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                    Integer.parseInt(args[5]));
            } else {
                sender.sendMessage("Usage: networks doctor quantum <world> <x> <y> <z> or networks doctor quantum bulk [world]");
                return;
            }

            QuantumCache cache = getCaches().get(location);
            if (cache == null) throw new IllegalStateException();
            synchronized (cache) {
                State current = inspect(location, cache);
                if (confirm) {
                    if (!current.matches(previous.entries.getFirst().state)) {
                        sender.sendMessage("Quantum storage changed. Preview again.");
                        return;
                    }
                    publish(location, current);
                    sender.sendMessage("Quantum model updated and read back: " + current.id + " x" + current.amount
                        + ". Verify again after a normal restart.");
                } else {
                    Entry entry = new Entry(location, current);
                    sender.sendMessage("Quantum preview (no writes): " + describe(entry));
                    offer(sender, List.of(entry), false);
                }
            }
        } catch (Refused failure) {
            sender.sendMessage("Quantum update refused: " + failure.getMessage());
        } catch (UncertainWrite failure) {
            Networks.getInstance().getLogger().log(java.util.logging.Level.SEVERE,
                "Quantum write could not be verified. Stop transfers and inspect " + failure.getMessage(), failure);
            sender.sendMessage("Quantum state uncertain. Stop transfers and inspect the server log before retrying.");
        } catch (RuntimeException | LinkageError failure) {
            sender.sendMessage("Quantum update refused. Check coordinates, cache, idle slots and exact item metadata.");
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

        Batch(CommandSender sender, World world, Preview approved) {
            this.sender = sender;
            this.world = world;
            this.approved = approved;
            cursor = approved == null ? getCaches().entrySet().iterator() : null;
        }

        void start() {
            runTaskTimer(Networks.getInstance(), 1L, 1L);
            active = this;
            sender.sendMessage(approved == null ? "Quantum bulk preview started. No writes."
                : "Confirming " + approved.entries.size() + " quantum updates individually.");
        }

        @Override
        public void run() {
            try {
                if (approved == null) scan();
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
            long start = System.nanoTime();
            for (int i = 0; i < 4 && (i == 0 || System.nanoTime() - start < 2_000_000L); i++) {
                if (!cursor.hasNext() || selected.size() == MAX_BATCH) {
                    boolean more = cursor.hasNext();
                    reset();
                    sender.sendMessage("Quantum bulk preview: " + selected.size() + " eligible, " + skipped
                        + " skipped, " + deferred + " over byte budget." + (more ? " Batch full. Preview again for remaining caches." : ""));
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
                        if (getCaches().get(loc) != cache || cache.getAmountLong() <= 0) {
                            skipped++;
                            continue;
                        }
                        State state = inspect(loc, cache);
                        long size = state.payloadBytes();
                        if (size > MAX_BYTES - retained) {
                            deferred++;
                            continue;
                        }
                        selected.add(new Entry(loc, state));
                        retained += size;
                    }
                } catch (Refused failure) {
                    skipped++;
                }
            }
        }

        private void applyOne() {
            Entry entry = approved.entries.get(processed++);
            State state = entry.state;
            try {
                synchronized (state.cache) {
                    require("Cache changed.", entry.location.isWorldLoaded() && getCaches().get(entry.location) == state.cache);
                    State current = inspect(entry.location, state.cache);
                    require("Storage changed.", current.matches(state));
                    publish(entry.location, current);
                    updated++;
                }
                sender.sendMessage("Quantum updated: " + describe(entry));
            } catch (Refused failure) {
                skipped++;
                sender.sendMessage("Quantum skipped: " + describe(entry) + " | " + failure.getMessage());
            }
            if (processed == approved.entries.size()) {
                reset();
                sender.sendMessage("Quantum bulk complete: " + updated + " verified, " + skipped
                    + " skipped. Verify again after a normal restart.");
            }
        }
    }

    private record State(QuantumCache cache, SlimefunBlockData data, BlockMenu menu, String id, String change,
                         long amount, long limit, boolean voiding, byte[] before, byte[] after,
                         byte[] display, byte[] replacement, byte[] output) {
        long payloadBytes() {
            return (long) before.length + after.length + display.length + replacement.length
                + (output == null ? 0 : output.length);
        }

        boolean matches(State other) {
            return cache == other.cache && data == other.data && menu == other.menu && id.equals(other.id)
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
    private static State inspect(Location loc, QuantumCache cache) {
        require("Chunk is not loaded.", loc.isWorldLoaded() && loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4));
        var data = StorageCacheUtils.getBlock(loc);
        require("Block data unavailable.", data != null && data.isDataLoaded() && !data.isPendingRemove());
        var menu = data.getBlockMenu();
        var machine = SlimefunItem.getById(data.getSfId());
        require("Machine identity or capacity mismatch.", menu != null && machine instanceof NetworkQuantumStorage && !machine.isDisabled()
            && loc.getBlock().getType() == machine.getItem().getType()
            && cache.getAmountLong() > 0 && cache.getAmountLong() <= cache.getLimitLong()
            && cache.getLimitLong() <= ((NetworkQuantumStorage) machine).getMaxAmount());
        byte[] before = bytes(cache.getItemStack());
        require("No stored item.", before != null);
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
        require("Recipe differs from the registered item.", Arrays.equals(fresh.serializeAsBytes(), recipe.serializeAsBytes()));
        var prior = old.getData(CUSTOM_MODEL_DATA);
        var target = fresh.getData(CUSTOM_MODEL_DATA);
        require("Target model is not a single positive integer.", target != null && target.colors().isEmpty() && target.flags().isEmpty() && target.strings().isEmpty()
            && target.floats().size() == 1 && validTarget(target.floats().getFirst()));
        require("Model is not an approved same-ID source.", prior == null ? !old.isDataOverridden(CUSTOM_MODEL_DATA)
            : prior.colors().isEmpty() && prior.flags().isEmpty() && prior.strings().isEmpty()
                && prior.floats().size() == 1 && (Float.compare(prior.floats().getFirst(), 0F) == 0
                    || QuantumModelAliases.allows(id, prior.floats().getFirst(), target.floats().getFirst())));
        ItemStack candidate = detached(before);
        candidate.copyDataFrom(fresh, key -> key.equals(CUSTOM_MODEL_DATA));
        byte[] after = candidate.serializeAsBytes();
        require("Additional metadata differs. Item protected.", Arrays.equals(after, fresh.serializeAsBytes()) && candidate.isSimilar(fresh)
            && fresh.isSimilar(candidate) && !Arrays.equals(before, after));
        byte[] display = renderDisplay(old, cache).serializeAsBytes();
        ItemStack nextDisplay = renderDisplay(candidate, cache);
        byte[] replacement = nextDisplay.serializeAsBytes();
        require("The menu cannot restore the exact item.", Arrays.equals(after, decodeDisplay(detached(replacement), cache.supportsCustomMaxAmount()).serializeAsBytes()));
        State s = new State(cache, data, menu, id, (prior == null ? "absent" : Integer.toString(prior.floats().getFirst().intValue())) + " -> "
            + target.floats().getFirst().intValue(), cache.getAmountLong(), cache.getLimitLong(),
            cache.isVoidExcess(), before, after, display, replacement, bytes(menu.getItemInSlot(OUTPUT_SLOT)));
        require("Storage changed or busy. Close viewers and check the display.", owned(loc, s) && Arrays.equals(before, bytes(cache.getItemStack()))
            && Arrays.equals(display, bytes(menu.getItemInSlot(ITEM_SLOT))));
        return s;
    }

    static boolean validTarget(float value) {
        return value > 0 && value <= 16_777_216 && value == Math.rint(value);
    }

    private static final class UncertainWrite extends IllegalStateException {
        UncertainWrite(Location location, Throwable cause) {
            super(location.toString(), cause);
        }
    }

    private static void publish(Location loc, State s) {
        ItemStack original = s.cache.getItemStack();
        ItemStack candidate = detached(s.after);
        ItemStack display = detached(s.replacement);
        require("Storage changed before writing.", owned(loc, s) && original == s.cache.getItemStack()
            && Arrays.equals(s.before, bytes(original)) && Arrays.equals(s.display, bytes(s.menu.getItemInSlot(ITEM_SLOT))));
        try {
            // No slot callback between the ownership check and readback. The menu still marks itself dirty.
            s.menu.replaceExistingItem(ITEM_SLOT, display, false);
            require("Display readback failed.", owned(loc, s) && Arrays.equals(s.replacement, bytes(s.menu.getItemInSlot(ITEM_SLOT)))
                && Arrays.equals(s.before, bytes(s.cache.getItemStack())));
            s.cache.setItemStack(candidate);
            require("Template readback failed.", owned(loc, s) && Arrays.equals(s.after, bytes(s.cache.getItemStack()))
                && Arrays.equals(s.replacement, bytes(s.menu.getItemInSlot(ITEM_SLOT))));
        } catch (RuntimeException | LinkageError failure) {
            try {
                require("Ownership lost.", owned(loc, s));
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

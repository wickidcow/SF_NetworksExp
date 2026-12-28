package io.github.sefiraat.networks.diagnostics;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.integrations.infinityexpansion2.IE2StorageInspection;
import io.github.sefiraat.networks.integrations.infinityexpansion2.InfinityExpansion2Integration;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import static io.papermc.paper.datacomponent.DataComponentTypes.CUSTOM_MODEL_DATA;
import static io.papermc.paper.datacomponent.DataComponentTypes.CUSTOM_NAME;
import static io.papermc.paper.datacomponent.DataComponentTypes.ITEM_NAME;
import static io.papermc.paper.datacomponent.DataComponentTypes.LORE;

/** Manual observation only. A difference is never a grant to rewrite stored items. */
public final class StorageItemScan extends BukkitRunnable {
    private static final NamespacedKey ID = NamespacedKey.fromString("slimefun:slimefun_item");
    private static StorageItemScan active;
    private final CommandSender sender;
    private final Iterator<Map.Entry<Location, QuantumCache>> caches =
        NetworkQuantumStorage.getCaches().entrySet().iterator();
    private final DataSource source = DataSource.isDrawerStorageUnavailable() ? null : Networks.getDataSource();
    private final Iterator<Integer> catalog = source == null ? java.util.Collections.emptyIterator()
        : source.doctorTemplateIds();
    private final Counts quantum = new Counts("Quantum caches");
    private final Counts outputs = new Counts("Quantum physical outputs");
    private int zeroReserve, emptyOutput, unavailable, replaced;
    private final Counts drawers = new Counts("Drawer templates");

    private final Counts ie2Templates = new Counts("IE2 stored templates");
    private final Counts ie2Buffers = new Counts("IE2 physical buffers");
    private final IE2StorageInspection ie2;
    private int held;
    private int ie2Failures;

    private StorageItemScan(CommandSender sender) {
        this.sender = sender;
        var manager = Networks.getSupportedPluginManager();
        var adapter = manager == null ? null : manager.getInfinityExpansion2Integration();
        ie2 = adapter == null ? null : new IE2StorageInspection(adapter);
    }

    public static void start(CommandSender sender) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Storage scan requires the server thread");
        if (active != null) {
            sender.sendMessage("A Networks storage scan is already running.");
            return;
        }
        var scan = new StorageItemScan(sender);
        scan.runTaskTimer(Networks.getInstance(), 1L, 1L);
        active = scan;
        sender.sendMessage("Networks storage scan started (read-only, loaded quantum caches and outputs, drawer catalog and available IE2 storage).");
    }

    static void reset() {
        if (active != null) active.cancel();
        active = null;
    }

    @Override
    public void run() {
        try {
            long start = System.nanoTime();
            for (int i = 0; i < 8 && (i == 0 || System.nanoTime() - start < 2_000_000L); i++) {
                if (caches.hasNext()) {
                    inspectCache(caches.next());
                } else if (catalog.hasNext() && available()) {
                    int id = catalog.next();
                    try {
                        drawers.inspect("template #" + id, source.doctorTemplateBytes(id));
                    } catch (RuntimeException | LinkageError failure) {
                        drawers.failed++;
                    }
                } else if (ie2 != null && ie2.hasNext()) {
                    inspectIE2();
                } else {
                    reset();
                    quantum.send(sender);
                    outputs.send(sender);
                    sender.sendMessage("Quantum details | zero reserve " + zeroReserve + " | empty output " + emptyOutput
                        + " | unloaded " + unavailable + " | replaced " + replaced
                        + ". Slot 7 is physical stock. Model previews cover only reserves.");
                    if (quantum.presentation > 0) {
                        sender.sendMessage("Quantum differences require separate review. Console previews: "
                            + "networks doctor quantum bulk (models) or networks doctor quantum bulk-lore "
                            + "(historical lore, empty server). Pause transfers and back up first.");
                    }
                    if (available()) drawers.send(sender);
                    else sender.sendMessage("Drawer catalog unavailable or retired. Drawer coverage incomplete.");
                    if (ie2 != null) {
                        ie2Templates.send(sender);
                        ie2Buffers.send(sender);
                        sender.sendMessage("IE2 held or unassigned: " + held + " | inspection failures: " + ie2Failures + "."
                            + (ie2Failures + ie2Templates.failed + ie2Buffers.failed > 0 ? " IE2 coverage incomplete." : ""));
                    } else if (Bukkit.getPluginManager().isPluginEnabled(InfinityExpansion2Integration.PLUGIN_NAME)) {
                        sender.sendMessage("IE2 adapter unavailable. IE2 coverage incomplete.");
                    }
                    sender.sendMessage("Networks storage scan finished. No writes. Differences require review.");
                    return;
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            reset();
            sender.sendMessage("Networks storage scan incomplete. No writes. " + failure.getClass().getSimpleName());
        }
    }

    private boolean available() {
        return source != null && Networks.getDataSource() == source && !DataSource.isDrawerStorageUnavailable();
    }

    private void inspectIE2() {
        IE2StorageInspection.Observation observation;
        try {
            observation = ie2.step();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (++ie2Failures <= 6) {
                Location location = ie2.currentLocation();
                sender.sendMessage("IE2 inspection failed for tier " + ie2.tier()
                    + (location == null ? "" : " at " + NetworksDoctor.format(location))
                    + " (" + failure.getClass().getSimpleName() + ").");
            }
            return;
        }
        if (observation == null) return; // Advanced to the next storage tier.
        if (observation.held()) {
            held++;
            if (held <= 6) sender.sendMessage("IE2 hold at " + NetworksDoctor.format(observation.location())
                + ". Contents skipped. Check the owning addon before moving items.");
        } else if (observation.samples().isEmpty()) {
            ie2Templates.skipped++;
        }
        for (var sample : observation.samples()) {
            var counts = sample.source() == IE2StorageInspection.Source.CACHE ? ie2Templates : ie2Buffers;
            try {
                counts.inspect(NetworksDoctor.format(observation.location()) + " " + sample.source().name().toLowerCase(Locale.ROOT)
                    + " x" + sample.amount(), sample.bytes());
            } catch (RuntimeException | LinkageError failure) {
                counts.failed++;
            }
        }
    }

    private void inspectCache(Map.Entry<Location, QuantumCache> entry) {
        Location location = entry.getKey();
        QuantumCache cache = entry.getValue();
        try {
            if (!NetworksDoctor.isLoaded(location)) {
                unavailable++;
                quantum.skipped++;
                outputs.skipped++;
                return;
            }
            long amount;
            byte[] bytes = null;
            synchronized (cache) {
                if (NetworkQuantumStorage.getCaches().get(location) != cache) {
                    replaced++;
                    quantum.skipped++;
                    outputs.skipped++;
                    return;
                }
                amount = cache.getAmountLong();
                if (amount == 0) {
                    zeroReserve++;
                    quantum.skipped++;
                } else {
                    ItemStack stack = cache.getItemStack();
                    if (amount < 0 || stack == null || stack.getType().isAir()) {
                        quantum.failed++;
                    } else {
                        bytes = stack.serializeAsBytes();
                    }
                }
            }
            // The last withdrawal into slot 7 can leave zero in the cache. Never count the
            // status icon, or hold a transfer lock while resolving templates and comparing.
            inspectOutput(location, cache);
            if (bytes != null) quantum.inspect(NetworksDoctor.format(location) + " x" + amount, bytes);
        } catch (RuntimeException | LinkageError failure) {
            quantum.failed++;
        }
    }

    private void inspectOutput(Location location, QuantumCache cache) {
        try {
            var data = StorageCacheUtils.getBlock(location);
            if (NetworkQuantumStorage.getCaches().get(location) != cache
                || data == null || !data.isDataLoaded() || data.isPendingRemove()
                || !(SlimefunItem.getById(data.getSfId()) instanceof NetworkQuantumStorage storage)
                || storage.isDisabled() || data.getBlockMenu() == null) {
                outputs.skipped++;
                return;
            }
            var output = data.getBlockMenu().getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
            if (output == null || output.getType().isAir()) {
                emptyOutput++;
                outputs.skipped++;
                return;
            }
            outputs.inspect(NetworksDoctor.format(location) + " output x" + output.getAmount(), output.serializeAsBytes());
        } catch (RuntimeException | LinkageError failure) {
            outputs.failed++;
        }
    }

    enum Difference { MATCH, PRESENTATION, OTHER }

    /** Both inputs must be detached native snapshots. Ignore stack count, never the storage ledger. */
    @SuppressWarnings("UnstableApiUsage")
    static Difference compare(ItemStack stored, ItemStack fresh) {
        if (stored == fresh || stored.getType() != fresh.getType()) return Difference.OTHER;
        fresh.setAmount(stored.getAmount());
        if (same(stored, fresh)) return Difference.MATCH;
        fresh.copyDataFrom(stored, key -> key.equals(CUSTOM_NAME) || key.equals(ITEM_NAME)
            || key.equals(LORE) || key.equals(CUSTOM_MODEL_DATA));
        return same(stored, fresh) ? Difference.PRESENTATION : Difference.OTHER;
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return a.isSimilar(b) && b.isSimilar(a) && Arrays.equals(a.serializeAsBytes(), b.serializeAsBytes());
    }

    private static final class Counts {
        final String name;
        final List<String> samples = new ArrayList<>();
        int matched, presentation, other, unknown, untagged, skipped, failed, aliases;
        final java.util.Set<String> sampledIds = new java.util.HashSet<>();

        Counts(String name) {
            this.name = name;
        }

        void inspect(String where, byte[] bytes) {
            ItemStack stored = ItemStack.deserializeBytes(bytes);
            if (stored.getType().isAir() || !Arrays.equals(bytes, stored.serializeAsBytes())) {
                failed++;
                return;
            }
            var data = stored.getItemMeta().getPersistentDataContainer();
            if (!data.has(ID)) {
                untagged++;
                return;
            }
            String id = data.get(ID, PersistentDataType.STRING);
            if (id == null || !id.matches("[A-Z0-9_]{1,120}")) {
                unknown++;
                return;
            }
            var definition = SlimefunItem.getById(id);
            // IE2 can register an old IE1 key and its current ID against the same
            // definition. Report the live relationship without inferring item equivalence.
            if (definition != null && !definition.isDisabled() && !id.equals(definition.getId())
                && definition.getId().matches("[A-Z0-9_]{1,120}")
                && SlimefunItem.getById(definition.getId()) == definition) {
                aliases++;
                sample(where, id, "live alias to " + definition.getId() + ", protected");
                return;
            }
            if (definition == null || definition.isDisabled() || !id.equals(definition.getId())) {
                unknown++;
                sample(where, id, "unavailable");
                return;
            }
            ItemStack fresh = ItemStack.deserializeBytes(definition.getItem().serializeAsBytes());
            switch (compare(stored, fresh)) {
                case MATCH -> matched++;
                case PRESENTATION -> {
                    presentation++;
                    sample(where, id, "presentation differs");
                }
                case OTHER -> {
                    other++;
                    sample(where, id, "other metadata or material differs");
                }
            }
        }

        void sample(String where, String id, String reason) {
            if (samples.size() < 6 && sampledIds.add(id)) samples.add(where + " " + id + " (" + reason + ")");
        }

        void send(CommandSender sender) {
            sender.sendMessage(name + " | match " + matched + " | presentation " + presentation
                + " | other " + other + " | unknown " + unknown + " | untagged " + untagged
                + " | skipped " + skipped + " | failed " + failed + (aliases == 0 ? "" : " | protected aliases " + aliases));
            samples.forEach(sender::sendMessage);
        }
    }
}

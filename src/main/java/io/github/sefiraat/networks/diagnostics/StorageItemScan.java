package io.github.sefiraat.networks.diagnostics;

import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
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
    private final Counts drawers = new Counts("Drawer templates");

    private StorageItemScan(CommandSender sender) {
        this.sender = sender;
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
        sender.sendMessage("Networks storage scan started (read-only, loaded quantum caches and drawer catalog).");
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
                } else {
                    reset();
                    quantum.send(sender);
                    if (available()) drawers.send(sender);
                    else sender.sendMessage("Drawer catalog unavailable or retired. Drawer coverage incomplete.");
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

    private void inspectCache(Map.Entry<Location, QuantumCache> entry) {
        try {
            Location location = entry.getKey();
            QuantumCache cache = entry.getValue();
            if (!NetworksDoctor.isLoaded(location)) {
                quantum.skipped++;
                return;
            }
            byte[] bytes;
            long amount;
            synchronized (cache) {
                if (NetworkQuantumStorage.getCaches().get(location) != cache) {
                    quantum.skipped++;
                    return;
                }
                amount = cache.getAmountLong();
                if (amount == 0) {
                    quantum.skipped++;
                    return;
                }
                ItemStack stack = cache.getItemStack();
                if (amount < 0 || stack == null || stack.getType().isAir()) {
                    quantum.failed++;
                    return;
                }
                bytes = stack.serializeAsBytes();
            }
            quantum.inspect(NetworksDoctor.format(location) + " x" + amount, bytes);
        } catch (RuntimeException | LinkageError failure) {
            quantum.failed++;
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
        int matched, presentation, other, unknown, untagged, skipped, failed;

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
            if (samples.size() < 6) samples.add(where + " " + id + " (" + reason + ")");
        }

        void send(CommandSender sender) {
            sender.sendMessage(name + " | match " + matched + " | presentation " + presentation
                + " | other " + other + " | unknown " + unknown + " | untagged " + untagged
                + " | skipped " + skipped + " | failed " + failed);
            samples.forEach(sender::sendMessage);
        }
    }
}

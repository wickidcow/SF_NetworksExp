package io.github.sefiraat.networks.integrations.infinityexpansion2;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

/** Primary-thread, one cache at a time. Never expose live IE2 item objects to the scanner. */
public final class IE2StorageInspection {
    private static final PositionAccessorCache POSITIONS = new PositionAccessorCache();
    private static final int ORIGINAL_TIERS = 6;
    private static final int MAX_TIERS = 10;

    public enum Source { CACHE, INPUT, OUTPUT }

    public record Sample(Source source, long amount, byte[] bytes) { }
    public record Observation(Location location, boolean held, List<Sample> samples) { }

    private final InfinityExpansion2Integration adapter;
    private int tier;
    private Location current;
    private SlimefunItem unit;
    private Map<?, ?> catalog;
    private Iterator<? extends Map.Entry<?, ?>> entries = Collections.emptyIterator();

    public IE2StorageInspection(InfinityExpansion2Integration adapter) {
        this.adapter = adapter;
    }

    /** Visit the original tiers and any registered expansion tiers, one step at a time. */
    public boolean hasNext() {
        return entries.hasNext() || tier < MAX_TIERS;
    }

    public int tier() {
        return tier;
    }

    public Location currentLocation() {
        return current == null ? null : current.clone();
    }

    /** A null result advances the tier. An empty, unheld observation is an unloaded or empty unit. */
    public Observation step() throws ReflectiveOperationException {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("IE2 inspection requires the server thread");
        current = null;
        if (!entries.hasNext()) {
            unit = SlimefunItem.getById("IE_STORAGE_UNIT_" + ++tier);
            if (unit == null && tier > ORIGINAL_TIERS) return null;
            if (unit == null || !adapter.isStorageUnit(unit)) {
                throw new IllegalStateException("Missing IE2 storage tier " + tier);
            }
            catalog = adapter.doctorCaches(unit);
            entries = catalog.entrySet().iterator();
            return null;
        }
        Map.Entry<?, ?> entry;
        try {
            entry = entries.next();
        } catch (RuntimeException | LinkageError changed) {
            // IE2 owns a mutable map. Mark this tier incomplete and continue with the next tier.
            entries = Collections.emptyIterator();
            throw changed;
        }
        Object key = entry.getKey();
        Location location = locationOf(key);
        current = location;
        World world = location.getWorld();
        if (world == null || Bukkit.getWorld(world.getUID()) != world
            || !world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            return new Observation(location, false, List.of());
        }
        Object cache = entry.getValue();
        var data = StorageCacheUtils.getBlock(location);
        if (data == null || !data.isDataLoaded() || data.isPendingRemove()
            || !unit.getId().equals(data.getSfId()) || SlimefunItem.getById(data.getSfId()) != unit) {
            throw new IllegalStateException("Stale IE2 storage entry");
        }
        synchronized (cache) {
            verifyOwner(key, cache);
            if (IE2CacheTransferHold.isBlocked(cache, true)) return new Observation(location, true, List.of());
            BlockMenu menu = data.getBlockMenu();
            if (menu == null || !location.equals(menu.getLocation())) {
                throw new IllegalStateException("IE2 storage menu unavailable");
            }
            List<Sample> samples = new ArrayList<>();
            Sample template = adapter.doctorTemplate(cache);
            if (template != null) samples.add(template);
            int[] input = adapter.getInputSlots(unit);
            int[] output = adapter.getOutputSlots(unit);
            if (input.length != 1 || output.length != 1 || input[0] == output[0]) {
                throw new IllegalStateException("Unknown IE2 storage layout");
            }
            addBuffer(samples, Source.INPUT, menu.getItemInSlot(input[0]));
            addBuffer(samples, Source.OUTPUT, menu.getItemInSlot(output[0]));
            verifyOwner(key, cache);
            if (IE2CacheTransferHold.isBlocked(cache, true) || StorageCacheUtils.getBlock(location) != data
                || data.isPendingRemove() || data.getBlockMenu() != menu) {
                throw new IllegalStateException("IE2 storage changed during inspection");
            }
            return new Observation(location, false, List.copyOf(samples));
        }
    }

    private void verifyOwner(Object key, Object cache) throws ReflectiveOperationException {
        if (adapter.doctorCaches(unit) != catalog || catalog.get(key) != cache) {
            throw new IllegalStateException("IE2 storage owner changed");
        }
    }

    static void addBuffer(List<Sample> samples, Source source, ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return;
        if (stack.getAmount() < 1) throw new IllegalStateException("Invalid IE2 buffer quantity");
        samples.add(new Sample(source, stack.getAmount(), stack.serializeAsBytes()));
    }

    // Calling BlockPosition.getBlock() here could load an offline chunk.
    static Location locationOf(Object key) {
        if (key instanceof Location location) return location.clone();
        if (POSITIONS.invoke(key, "getWorld") instanceof World world
            && POSITIONS.invoke(key, "getX") instanceof Integer x
            && POSITIONS.invoke(key, "getY") instanceof Integer y
            && POSITIONS.invoke(key, "getZ") instanceof Integer z) {
            return new Location(world, x, y, z);
        }
        throw new IllegalStateException("Unsupported IE2 position");
    }
}

package networksprobe;

import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.Arrays;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Destructive disposable server test. Each phase runs in a new JVM and stops the server.
 * Compile against Paper 26.3, Legacy 4.1.83 and Networks 1.0.70. Depend on Slimefun and Networks.
 * Use an empty loopback world named drawer-doctor-disposable, no Translation and no players.
 * Run -Dlore.probe=seed then old with those releases. Keep that database, world and configuration.
 * Run upgrade with 4.1.85 and 1.0.72. On separate copies run unsupported (only Networks patched),
 * then repair and verify (both patched). Require the successful database readback log in repair.
 */
public final class QuantumLoreProbe extends JavaPlugin {
    private static final String WORLD = "drawer-doctor-disposable";
    private static final String PREVIEW = "lore " + WORLD + " 8 104 7";
    private static final String ID = "NTW_QUANTUM_STORAGE_1";
    private final String phase = System.getProperty("lore.probe", "");
    private Location location;

    @Override
    public void onEnable() {
        check(Set.of("seed", "old", "upgrade", "before", "unsupported", "repair", "verify").contains(phase)
            && Bukkit.getIp().equals("127.0.0.1") && Bukkit.getWorlds().getFirst().getName().equals(WORLD)
            && Bukkit.getOnlinePlayers().isEmpty(), "disposable fixture required");
        later(() -> {
            location = new Location(Bukkit.getWorlds().getFirst(), 8, 104, 7);
            location.getChunk().addPluginChunkTicket(this);
            Slimefun.getDatabaseManager().getBlockDataController().getChunkData(location.getChunk());
            later(this::start, 50);
        }, 60);
    }

    private void start() {
        var db = Slimefun.getDatabaseManager().getBlockDataController();
        if (!phase.equals("seed")) {
            inspect();
            return;
        }
        check(location.getBlock().isEmpty() && db.getBlockDataFromCache(location) == null, "occupied");
        location.getBlock().setType(SlimefunItem.getById(ID).getItem().getType(), false);
        db.createBlock(location, ID);
        later(() -> {
            NetworkQuantumStorage.setItem(db.getBlockDataFromCache(location).getBlockMenu(), fresh(), 80L);
            later(this::inspect, 70);
        }, 30);
    }

    private static ItemStack fresh() {
        return SlimefunItem.getById("SYNTHETIC_DIAMOND").getItem().clone().asOne();
    }

    private static boolean exact(ItemStack a, ItemStack b) {
        return a.isSimilar(b) && b.isSimilar(a) && Arrays.equals(a.serializeAsBytes(), b.serializeAsBytes());
    }

    private void inspect() {
        var data = Slimefun.getDatabaseManager().getBlockDataController().getBlockDataFromCache(location);
        check(ID.equals(data.getSfId()), "wrong owner");
        var menu = data.getBlockMenu();
        var cache = NetworkQuantumStorage.getCaches().get(location);
        var output = menu.getItemInSlot(7);
        var item = cache.getItemStack();
        var test = Bukkit.createInventory(null, 9);
        test.addItem(item.clone(), fresh());
        var expected = fresh().asQuantity(64);
        int merged = test.getItem(0).getAmount();
        getLogger().info("LORE " + phase + " reserve=" + cache.getAmountLong() + " output=" + output.getAmount()
            + " similar=" + item.isSimilar(fresh()) + " merged=" + merged);
        check(exact(expected, output) && cache.getAmountLong() == 16 && menu.getItemInSlot(1) == null, "stock");
        boolean good = phase.equals("seed") || phase.equals("verify");
        check(good == exact(item, fresh()) && merged == (good ? 2 : 1), "unexpected stackability");

        if (phase.equals("verify")) {
            var taken = cache.withdrawItem(3);
            check(exact(taken, fresh().asQuantity(3)) && cache.getAmountLong() == 13, "withdraw");
            var items = new ItemStack[]{taken};
            NetworkQuantumStorage.tryInputItem(location, items, cache);
            check(cache.getAmountLong() == 16 && items[0].getAmount() == 0 && exact(expected, menu.getItemInSlot(7))
                && exact(fresh(), cache.getItemStack()), "redeposit");
            NetworkQuantumStorage.syncBlock(location, cache);
            getLogger().info("LORE cycle 16->13->16 and 64 unchanged");
        }
        if (!phase.equals("repair") && !phase.equals("unsupported")) {
            done();
            return;
        }

        var original = item.clone();
        var display = menu.getItemInSlot(4).clone();
        command(PREVIEW);
        String stale = token();
        check(exact(original, cache.getItemStack()) && exact(display, menu.getItemInSlot(4)), "preview wrote");
        if (phase.equals("unsupported")) {
            check(stale == null, "preview issued without core support");
            done();
            return;
        }

        check(stale != null, "no preview");
        menu.replaceExistingItem(7, expected.asQuantity(63));
        menu.replaceExistingItem(7, expected.clone());
        command("confirm " + stale);
        check(exact(original, cache.getItemStack()) && token() == null, "changed and restored count accepted");
        command("confirm " + stale);
        check(exact(original, cache.getItemStack()), "token reused");

        var custom = expected.clone();
        custom.editMeta(meta -> meta.getPersistentDataContainer().set(
            new NamespacedKey(this, "owner"), PersistentDataType.INTEGER, 17));
        menu.replaceExistingItem(7, custom);
        refused("custom output");
        menu.replaceExistingItem(7, null);
        refused("missing output");
        menu.replaceExistingItem(7, expected.clone());
        menu.replaceExistingItem(1, fresh());
        refused("busy input");
        menu.replaceExistingItem(1, null);
        var personal = original.clone();
        personal.editMeta(meta -> meta.lore(java.util.List.of(Component.text("private"))));
        cache.setItemStack(personal);
        NetworkQuantumStorage.updateDisplayItem(menu, cache);
        refused("custom lore");
        cache.setItemStack(original.clone());
        NetworkQuantumStorage.updateDisplayItem(menu, cache);
        check(exact(display, menu.getItemInSlot(4)), "refusal changed display");

        command(PREVIEW);
        String ok = token();
        check(ok != null && !ok.equals(stale), "second preview");
        command("confirm " + ok);
        later(() -> {
            check(token() == null && exact(fresh(), cache.getItemStack()) && cache.getAmountLong() == 16
                && exact(expected, menu.getItemInSlot(7)), "repair balance");
            command("confirm " + ok);
            refused("already repaired");
            done();
        }, 60);
    }

    private void refused(String reason) {
        command(PREVIEW);
        check(token() == null, reason);
    }

    private static String token() {
        try {
            var type = Class.forName("io.github.sefiraat.networks.slimefun.network.QuantumItemDoctor");
            var field = type.getDeclaredField("pending");
            field.setAccessible(true);
            var preview = field.get(null);
            if (preview == null) return null;
            var method = preview.getClass().getDeclaredMethod("token");
            method.setAccessible(true);
            return method.invoke(preview).toString();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private void command(String args) {
        long start = System.nanoTime();
        check(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "sf doctor update quantum " + args), "dispatch");
        getLogger().info("LORE command " + args.split(" ")[0] + " us=" + (System.nanoTime() - start) / 1000);
    }

    private static void check(boolean pass, String label) {
        if (!pass) throw new IllegalStateException("LORE FAIL " + label);
    }

    private void later(Runnable task, int delay) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                task.run();
            } catch (Throwable failure) {
                getLogger().log(java.util.logging.Level.SEVERE, "LORE FAIL " + phase, failure);
                Bukkit.shutdown();
            }
        }, delay);
    }

    private void done() {
        getLogger().info("LORE PASS " + phase);
        later(Bukkit::shutdown, 30);
    }
}

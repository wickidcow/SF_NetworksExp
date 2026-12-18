package networksprobe;

import com.balugaq.netex.api.data.StorageUnitData;
import com.balugaq.netex.api.enums.StorageUnitType;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.implementation.machines.unit.NetworksDrawer;
import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import com.ytdd9527.networksexpansion.utils.databases.DataStorage;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.api.SlimefunAddon;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Disposable native core/Networks pairing fixture. The model update is
 * performed only by the ordinary Doctor command and actual owner
 * callback. No test grant, substitute database, direct UPDATE or cache rewrite.
 */
public final class NativeDrawerDoctorProbe extends JavaPlugin implements SlimefunAddon {
    @Override public JavaPlugin getJavaPlugin() { return this; }
    @Override public String getBugTrackerURL() { return null; }

    private static final boolean REAL_IE2 = Boolean.getBoolean("networks.native.drawer.ie2");
    private static final String LEGACY = "IE_ENDER_ESSENCE";
    private static final float FROM = 2305060F;
    private static final float TO = 2302034F;
    private int bulkPhase;
    private final CompletableFuture<Void> saveGate = new CompletableFuture<>();
    private String singleToken;
    private int ie2Phase;
    private Location bulkLocation(int index) { return machine().clone().add(0, 0, index); }

    private static final boolean ITEM_UPDATE = Boolean.getBoolean("networks.native.drawer.itemUpdate");
    private static final String VERIFIED = "Networks private drawer " + (ITEM_UPDATE ? "item update" : "numeric")
        + " Doctor verified 1 template(s).";
    // The item update must agree with the unmodified recipe. Only numeric sync accepts extra lanes.
    private static final List<Float> HISTORICAL = ITEM_UPDATE ? List.of(0F) : List.of(0F, 19F);
    private static final String DRAWER = "NTW_EXPANSION_CARGO_STORAGE_UNIT_13";
    private static final String WIRE = "COPPER_WIRE";
    private static final String STEEL = "STEEL_INGOT";
    private static final float WIRE_MODEL = 2200308F;
    private static final float STEEL_MODEL = 2200080F;
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000084");
    private static final int BIG = Integer.MAX_VALUE;
    private static final int SECOND = 19;
    private static final int CONTROL = 7;
    private static final int PLAIN = 13;
    private final Properties ids = new Properties();
    private boolean created;
    private boolean machineCreated;
    private static final long STOCK = (long) BIG + SECOND;
    private static final String MACHINE = "NTW_QUANTUM_STORAGE_11";
    private Location machine() { return placed().clone().add(7, 0, 0); }
    private boolean seeded;
    private boolean started;
    private boolean inventoryUpdateStarted;
    private QuantumCache quantum;
    private QuantumCache privateQuantum;
    private byte[] drawerBefore;
    private byte[] chestBefore;
    private boolean requested;
    private boolean legacyCodecChecked;
    private String phase;
    private final java.util.concurrent.atomic.AtomicInteger ownerVerified = new java.util.concurrent.atomic.AtomicInteger();
    private java.util.logging.Handler ownerProof;

    private Path file(String name) {
        return getDataFolder().toPath().getParent().resolve("native-drawer-doctor-" + name);
    }

    private Location placed() { return new Location(Bukkit.getWorlds().getFirst(), 160, 100, 160); }
    private Location portable() { return placed().clone().add(3, 0, 0); }

    @Override public void onEnable() {
        if (!"disposable".equals(System.getProperty("networks.native.drawer.doctor"))) {
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        try {
            if (REAL_IE2) {
                var owner = Bukkit.getPluginManager().getPlugin("InfinityExpansion2");
                var definition = SlimefunItem.getById(LEGACY);
                require(ITEM_UPDATE && owner != null && owner.isEnabled() && definition != null
                    && definition.getAddon().getJavaPlugin() == owner && !definition.isDisabled(),
                    "Missing live IE2 item");
                getLogger().info("Verified IE2 registration: " + LEGACY);
            } else if (ITEM_UPDATE) {
                require(SlimefunItem.getById(LEGACY) == null, "Disposable alias must not replace an addon");
                var group = new ItemGroup(new NamespacedKey(this, "probe"), new ItemStack(Material.DIAMOND));
                var stack = new SlimefunItemStack(LEGACY, Material.ENDER_PEARL, "Probe essence");
                new SlimefunItem(group, stack, RecipeType.NULL, new ItemStack[9]).register(this);
            }
            phase = Files.readString(file("phase.txt")).strip();
            require(List.of("seed", "repair", "verify").contains(phase), "Unknown fixture phase");
            if (!phase.equals("seed")) {
                try (var in = Files.newInputStream(file("ids.properties"))) { ids.load(in); }
            }
            if (phase.equals("repair")) {
                ownerProof = new java.util.logging.Handler() {
                    @Override public void publish(java.util.logging.LogRecord record) {
                        if (record.getMessage().contains(VERIFIED)) {
                            ownerVerified.incrementAndGet();
                        }
                    }
                    @Override public void flush() { }
                    @Override public void close() { }
                };
                Networks.getInstance().getLogger().addHandler(ownerProof);
            }
        } catch (Exception failure) {
            fail(failure);
            return;
        }
        new BukkitRunnable() {
            private int attempts;
            @Override public void run() {
                try {
                    require(++attempts < 2200, "Drawer Doctor phase deadline");
                    require(Bukkit.isPrimaryThread() && Bukkit.getOnlinePlayers().isEmpty(),
                        "Fixture requires a player-free owning thread");
                    if (!Slimefun.getRegistryRuntimeService().getSnapshot().isInitialRegistrationFinalized()) return;
                    if (!legacyCodecChecked) {
                        verifyHistoricalCodec();
                        legacyCodecChecked = true;
                    }
                    boolean done = switch (phase) {
                        case "seed" -> seed();
                        case "repair" -> repair();
                        case "verify" -> verify();
                        default -> throw new AssertionError("Unknown fixture phase");
                    };
                    if (done) {
                        cancel();
                        Files.writeString(file("result.txt"), "PASS " + phase + "\n");
                        getLogger().info("NATIVE_DRAWER_DOCTOR_PASS " + phase);
                        Bukkit.shutdown();
                    }
                } catch (Exception | LinkageError | AssertionError failure) {
                    cancel();
                    fail(failure);
                }
            }
        }.runTaskTimer(this, 40L, 5L);
    }

    private ItemStack chestItem(int slot) {
        var block = placed().clone().add(5, 0, 0).getBlock();
        require(block.getState() instanceof org.bukkit.block.Chest, "Scan control chest missing");
        return ((org.bukkit.block.Chest) block.getState()).getBlockInventory().getItem(slot);
    }

    private void verifyProtectedItem() throws Exception {
        require(Arrays.equals(Files.readAllBytes(file("protected.bin")), chestItem(1).serializeAsBytes()),
            "Server scan or maintenance changed an owner-bound item");
    }

    private void verifyChest() throws Exception {
        verifyProtectedItem();
        ItemStack expected = registered(WIRE, WIRE_MODEL);
        expected.setAmount(17);
        require(Arrays.equals(expected.serializeAsBytes(), chestItem(0).serializeAsBytes()),
            "Ordinary inventory update did not preserve all 17 items and approved metadata");
    }

    private boolean seed() throws Exception {
        require(!DataSource.isDrawerStorageUnavailable(), "Normal startup did not admit storage");
        var definition = SlimefunItem.getById(DRAWER);
        require(definition instanceof NetworksDrawer, "Native drawer definition absent");
        if (!created) {
            placed().getChunk().load();
            require(StorageCacheUtils.getBlock(placed()) == null, "Seed would replace existing block");
            placed().getBlock().setType(definition.getItem().getType());
            var controller = Slimefun.getDatabaseManager().getBlockDataController();
            var data = controller.createBlock(placed(), DRAWER);
            if (!data.isDataLoaded()) controller.loadBlockData(data);
            created = true;
        }
        if (StorageCacheUtils.getMenu(placed()) == null) return false;
        if (!seeded) {
            if (REAL_IE2) verifyIE2Models();
            ItemStack old = registered(WIRE, WIRE_MODEL);
            var meta = old.getItemMeta();
            var model = meta.getCustomModelDataComponent();
            model.setFloats(HISTORICAL);
            meta.setCustomModelDataComponent(model);
            require(old.setItemMeta(meta), "Could not make historical numeric fixture");
            require(DataSource.getItemStack(DataSource.getBase64String(old)).getItemMeta()
                    .getCustomModelDataComponent().getFloats().equals(HISTORICAL),
                "Historical model already normalized before database seed");
            if (ITEM_UPDATE) {
                var block = placed().clone().add(5, 0, 0).getBlock();
                require(block.getType().isAir(), "Scan control would replace an existing block");
                block.setType(Material.CHEST);
                ItemStack control = old.asQuantity(17);
                chestBefore = control.serializeAsBytes();
                var inventory = ((org.bukkit.block.Chest) block.getState()).getBlockInventory();
                inventory.setItem(0, control);
                ItemStack protectedItem = old.asQuantity(11);
                protectedItem.editMeta(data -> data.getPersistentDataContainer().set(
                    new NamespacedKey(this, "private_owner"), PersistentDataType.STRING, OWNER.toString()));
                Files.write(file("protected.bin"), protectedItem.serializeAsBytes());
                inventory.setItem(1, protectedItem);
            }
            ItemStack canonical = registered(STEEL, STEEL_MODEL);
            ItemStack vanilla = new ItemStack(Material.DIAMOND);
            var owner = Bukkit.getOfflinePlayer(OWNER);
            var first = DataStorage.createStorageUnitData(owner, StorageUnitType.END_GAME_MAX, placed());
            NetworksDrawer.addBlockInfo(placed(), first.getId(), false, false);
            NetworksDrawer.requestData(placed(), first.getId());
            var second = DataStorage.createStorageUnitData(owner, StorageUnitType.END_GAME_MAX, portable());
            second.setPlaced(false);
            require(!second.isPlaced(), "Portable seed did not persist unplaced state");
            int wireId = DataStorage.getItemId(old);
            int steelId = DataStorage.getItemId(canonical);
            int vanillaId = DataStorage.getItemId(vanilla);
            require(wireId != steelId && wireId != vanillaId && steelId != vanillaId, "Template IDs collided");
            require(first.addStoredItem0(placed(), old, BIG, false, true) == BIG, "Maximum drawer amount seed");
            require(second.addStoredItem0(portable(), old, SECOND, false, true) == SECOND, "Portable amount seed");
            require(first.addStoredItem0(placed(), canonical, CONTROL, false, true) == CONTROL, "Canonical seed");
            require(second.addStoredItem0(portable(), vanilla, PLAIN, false, true) == PLAIN, "Vanilla seed");
            require(first.getTotalAmountLong() == (long) BIG + CONTROL, "Placed long ledger overflow");
            require(second.getTotalAmountLong() == SECOND + PLAIN, "Portable seed ledger differs");
            ids.setProperty("placed", Integer.toString(first.getId()));
            ids.setProperty("portable", Integer.toString(second.getId()));
            ids.setProperty("wire", Integer.toString(wireId));
            ids.setProperty("steel", Integer.toString(steelId));
            ids.setProperty("vanilla", Integer.toString(vanillaId));
            try (var out = Files.newOutputStream(file("ids.properties"))) { ids.store(out, "disposable fixture"); }
            DataStorage.saveAmountChange();
            seeded = true;
        }
        if (Networks.getQueryQueue().getTaskAmount() != 0 || DataStorage.isSaveInFlight()
                || DataStorage.getPendingAmountChangeCount() != 0) return false;
        if (ITEM_UPDATE) {
            var doctor = Slimefun.getItemDoctorService().getResourcePackDoctor();
            // Synthetic cache entries exercise the real read-only command without placing a machine.
            var caches = NetworkQuantumStorage.getCaches();
            var a = placed().clone().add(0, 2, 0);
            var b = placed().clone().add(0, 3, 0);
            long stock = (long) BIG + SECOND;
            if (quantum == null) {
                quantum = new QuantumCache(chestItem(0), stock, stock, false, true);
                privateQuantum = new QuantumCache(chestItem(1), 11, 64, false, false);
                require(caches.putIfAbsent(a, quantum) == null && caches.putIfAbsent(b, privateQuantum) == null,
                    "Unexpected cache in disposable fixture");
                drawerBefore = Networks.getDataSource().doctorTemplateBytes(id("wire"));
                require(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "networks doctor items"),
                    "Storage scan unavailable");
                return false;
            }
            if (!started) {
                require(caches.remove(a, quantum) && caches.remove(b, privateQuantum), "Cache identity changed");
                require(quantum.getAmountLong() == stock && privateQuantum.getAmountLong() == 11
                    && Arrays.equals(quantum.getItemStack().serializeAsBytes(), chestBefore)
                    && Arrays.equals(privateQuantum.getItemStack().serializeAsBytes(), Files.readAllBytes(file("protected.bin")))
                    && Arrays.equals(drawerBefore, Networks.getDataSource().doctorTemplateBytes(id("wire"))),
                    "Storage preview changed bytes or quantities");
                require(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "sf doctor update scan"),
                    "Preview command unavailable");
                started = true;
                return false;
            }
            if (doctor.isSweepActive()) return false;
            if (!inventoryUpdateStarted) {
                verifyProtectedItem();
                require(Arrays.equals(chestBefore, chestItem(0).serializeAsBytes()), "Preview changed chest contents");
                require(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "sf doctor update auto"),
                    "Inventory repair command unavailable");
                inventoryUpdateStarted = true;
                return false;
            }
            verifyChest();
            if (!machineCreated) {
                for (int index = 0; index <= 4; index++) {
                    var location = bulkLocation(index);
                    require(StorageCacheUtils.getBlock(location) == null && location.getBlock().getType().isAir(),
                        "Quantum probe would replace existing data");
                    location.getBlock().setType(SlimefunItem.getById(MACHINE).getItem().getType());
                    var controller = Slimefun.getDatabaseManager().getBlockDataController();
                    var data = controller.createBlock(location, MACHINE);
                    if (!data.isDataLoaded()) controller.loadBlockData(data);
                }
                machineCreated = true;
                return false;
            }
            if (bulkPhase == 0) {
                for (int i = 1; i <= 4; i++) {
                    if (StorageCacheUtils.getMenu(bulkLocation(i)) == null
                        || NetworkQuantumStorage.getCaches().get(bulkLocation(i)) == null) return false;
                }
                if (!exerciseQuantum()) return false;
                bulkPhase = 1;
                return false;
            }
            if (bulkPhase == 1) {
                if (!saveGate.isDone()) {
                    try {
                        require(quantumBusy(), "Single confirmation completed before the save queue");
                        verifyQuantum(NetworkQuantumStorage.getCaches().get(machine()));
                        getLogger().info("Releasing delayed Quantum inventory save");
                    } finally {
                        saveGate.complete(null);
                    }
                    return false;
                }
                if (quantumBusy()) return false;
                console("confirm " + singleToken);
                verifyQuantum(NetworkQuantumStorage.getCaches().get(machine()));
                for (int i = 1; i <= 4; i++) {
                    var menu = StorageCacheUtils.getMenu(bulkLocation(i));
                    menu.replaceExistingItem(NetworkQuantumStorage.OUTPUT_SLOT, new ItemStack(Material.DIAMOND, 64));
                    NetworkQuantumStorage.setItem(menu, bulkTemplate(i, false), STOCK + i);
                }
                console("bulk " + machine().getWorld().getName());
                bulkPhase = 2;
                return false;
            }
            if (bulkPhase == 2) {
                if (token() == null) return false;
                verifyBulk(false);
                StorageCacheUtils.getMenu(bulkLocation(3)).replaceExistingItem(
                    NetworkQuantumStorage.OUTPUT_SLOT, new ItemStack(Material.GOLD_INGOT, 64));
                console("confirm " + token());
                require(token() == null, "Bulk confirmation not consumed");
                bulkPhase = 3;
                return false;
            }
            if (quantumBusy()) return false;
            verifyBulk(true);
            if (REAL_IE2 && !exerciseIE2(false)) return false;
        }
        require(!Networks.getDataSource().isQuarantined(), "Seed SQL quarantined");
        return true;
    }

    private void verifyIE2Models() throws Exception {
        var aliases = new Properties();
        try (var in = SlimefunItem.class.getResourceAsStream("/item-model-refresh-aliases.properties")) {
            aliases.load(in);
        }
        var owner = Bukkit.getPluginManager().getPlugin("InfinityExpansion2");
        var mismatches = new java.util.TreeSet<String>();
        for (String id : aliases.stringPropertyNames()) {
            var definition = SlimefunItem.getById(id);
            var target = Float.valueOf(aliases.getProperty(id).split(",")[1]);
            if (definition == null || definition.isDisabled() || !id.equals(definition.getId())
                || definition.getAddon().getJavaPlugin() != owner
                || !definition.getItem().getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(target))) {
                mismatches.add(id);
            }
        }
        require(aliases.size() == 106 && mismatches.isEmpty(), "Unexpected live IE2 model mappings " + mismatches);
        getLogger().info("Verified 106 historical model targets against IE2 registrations");
    }

    // Let the real owner assign and persist its own template and quantities.
    private boolean exerciseIE2(boolean restart) throws Exception {
        for (int tier = 1; tier <= 6; tier++) {
            var loc = placed().clone().add(10, 0, tier - 1);
            var unit = SlimefunItem.getById("IE_STORAGE_UNIT_" + tier);
            require(unit != null, "IE2 tier unavailable " + tier);
            if (!restart && ie2Phase == 0) {
                require(StorageCacheUtils.getBlock(loc) == null && loc.getBlock().getType().isAir(),
                    "IE2 fixture would replace existing data");
                loc.getBlock().setType(unit.getItem().getType());
                var controller = Slimefun.getDatabaseManager().getBlockDataController();
                var data = controller.createBlock(loc, unit.getId());
                if (!data.isDataLoaded()) controller.loadBlockData(data);
            } else if (StorageCacheUtils.getMenu(loc) == null
                || ((java.util.Map<?, ?>) unit.getClass().getMethod("getCaches").invoke(unit)).isEmpty()) {
                return false; // Wait for all tiers before seeding any of them.
            }
        }
        if (!restart && ie2Phase == 0) {
            ie2Phase++;
            return false;
        }
        for (int tier = 1; tier <= 6; tier++) {
            checkIE2Unit(tier, !restart && ie2Phase == 1);
        }
        if (!restart && ie2Phase++ == 1) {
            require(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "networks doctor items"),
                "Missing IE2 storage scan");
            return false;
        }
        if (!restart && ie2Phase < 7) return false;
        getLogger().info("Verified all six IE2 tiers and protected buffers in " + phase);
        return true;
    }

    private void checkIE2Unit(int tier, boolean fill) throws Exception {
        var loc = placed().clone().add(10, 0, tier - 1);
        var unit = SlimefunItem.getById("IE_STORAGE_UNIT_" + tier);
        var adapter = Networks.getSupportedPluginManager().getInfinityExpansion2Integration();
        require(adapter != null && adapter.isStorageUnit(unit), "Missing live IE2 adapter");
        var menu = StorageCacheUtils.getMenu(loc);
        var caches = (java.util.Map<?, ?>) unit.getClass().getMethod("getCaches").invoke(unit);
        require(caches.size() == 1 && !menu.hasViewer(), "Expected one unattended IE2 storage unit");
        var cache = caches.values().iterator().next();
        int input = adapter.getInputSlots(unit)[0];
        int output = adapter.getOutputSlots(unit)[0];
        ItemStack historical = bulkTemplate(1, false);
        byte[] protectedBytes = Files.readAllBytes(file("protected.bin"));
        if (tier == 1) {
            require(SlimefunItem.getById("END_ESSENCE") == SlimefunItem.getById(LEGACY),
                "IE2 did not install the historical ID");
            var alias = historical.asQuantity(11);
            alias.editMeta(meta -> {
                var pdc = meta.getPersistentDataContainer();
                pdc.set(NamespacedKey.fromString("slimefun:slimefun_item"), PersistentDataType.STRING, "END_ESSENCE");
                pdc.set(new NamespacedKey(this, "private_owner"), PersistentDataType.STRING, OWNER.toString());
            });
            protectedBytes = alias.serializeAsBytes();
        }
        if (fill) {
            var tick = unit.getClass().getDeclaredMethod("tick", org.bukkit.block.Block.class);
            tick.setAccessible(true);
            for (int count : new int[] {64, 37}) {
                menu.replaceExistingItem(input, historical.asQuantity(count));
                tick.invoke(unit, loc.getBlock());
            }
            menu.replaceExistingItem(input, ItemStack.deserializeBytes(protectedBytes));
            menu.markDirty();
        }
        var template = (ItemStack) cache.getClass().getMethod("getItemStack").invoke(cache);
        require(Integer.valueOf(37).equals(cache.getClass().getMethod("getAmount").invoke(cache))
            && "37".equals(StorageCacheUtils.getBlock(loc).getData("stored_amount")),
            "IE2 stored balance changed");
        require(template != null && Arrays.equals(historical.serializeAsBytes(), template.serializeAsBytes()),
            "IE2 stored identity changed");
        require(Arrays.equals(historical.asQuantity(64).serializeAsBytes(), menu.getItemInSlot(output).serializeAsBytes())
            && Arrays.equals(protectedBytes, menu.getItemInSlot(input).serializeAsBytes()),
            "IE2 physical buffers changed");
        var view = adapter.getBarrel(loc, unit, false);
        require(view != null && view.getAmount() == 101
            && Arrays.equals(historical.serializeAsBytes(), view.getItemStack().serializeAsBytes()),
            "Network view must include the 37 cached and 64 output items only");
    }

    private ItemStack bulkTemplate(int index, boolean updated) {
        ItemStack item = index == 1 ? registered(LEGACY, TO) : registered(WIRE, WIRE_MODEL);
        if (!updated || index > 2) {
            var meta = item.getItemMeta();
            var model = meta.getCustomModelDataComponent();
            model.setFloats(List.of(index == 1 || index == 4 ? FROM : 0F));
            meta.setCustomModelDataComponent(model);
            require(item.setItemMeta(meta), "Cannot seed bulk model");
        }
        return item;
    }

    private void verifyBulk(boolean updated) {
        for (int i = 1; i <= 4; i++) {
            var loc = bulkLocation(i);
            var cache = NetworkQuantumStorage.getCaches().get(loc);
            var output = StorageCacheUtils.getMenu(loc).getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
            require(cache.getAmountLong() == STOCK + i && !cache.isVoidExcess()
                && Long.toString(STOCK + i).equals(StorageCacheUtils.getBlock(loc).getData(NetworkQuantumStorage.BS_AMOUNT))
                && output != null && output.getAmount() == 64
                && output.getType() == (updated && i == 3 ? Material.GOLD_INGOT : Material.DIAMOND)
                && Arrays.equals(cache.getItemStack().serializeAsBytes(), bulkTemplate(i, updated).serializeAsBytes()),
                "Bulk template or ledger mismatch at index " + i);
        }
    }

    private static String token() throws Exception {
        var type = Class.forName("io.github.sefiraat.networks.slimefun.network.QuantumItemDoctor");
        var field = type.getDeclaredField("pending");
        field.setAccessible(true);
        var preview = field.get(null);
        if (preview == null) return null;
        var method = preview.getClass().getDeclaredMethod("token");
        method.setAccessible(true);
        return method.invoke(preview).toString();
    }

    private static void console(String args) {
        require(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "networks doctor quantum " + args),
            "Quantum command unavailable");
    }

    private static boolean quantumBusy() throws Exception {
        var type = Class.forName("io.github.sefiraat.networks.slimefun.network.QuantumItemDoctor");
        var field = type.getDeclaredField("active");
        field.setAccessible(true);
        return field.get(null) != null;
    }

    private void delayInventorySave(Location loc) throws Exception {
        // Queue a predecessor on the fixture's own block. Never hold a server thread or perform a write.
        var controller = Slimefun.getDatabaseManager().getBlockDataController();
        var chain = controller.getClass().getDeclaredMethod("chainInventorySave", String.class, Supplier.class);
        chain.setAccessible(true);
        chain.invoke(controller, "block:" + StorageCacheUtils.getBlock(loc).getKey(),
            (Supplier<CompletableFuture<Void>>) () -> saveGate);
    }

    private boolean exerciseQuantum() throws Exception {
        var loc = machine();
        var menu = StorageCacheUtils.getMenu(loc);
        var cache = NetworkQuantumStorage.getCaches().get(loc);
        if (menu == null || cache == null) return false;
        String args = loc.getWorld().getName() + " " + loc.getBlockX() + " " + loc.getBlockY() + " " + loc.getBlockZ();
        synchronized (cache) {
            menu.replaceExistingItem(NetworkQuantumStorage.OUTPUT_SLOT, new ItemStack(Material.DIAMOND, 64));
            NetworkQuantumStorage.setItem(menu, chestItem(1), STOCK);
            byte[] protectedBytes = cache.getItemStack().serializeAsBytes();
            console(args);
            require(token() == null && Arrays.equals(protectedBytes, cache.getItemStack().serializeAsBytes()),
                "Private template was admitted");
            cache.setItemStack(ItemStack.deserializeBytes(chestBefore).asQuantity(1));
            NetworkQuantumStorage.updateDisplayItem(menu, cache);
            byte[] historical = cache.getItemStack().serializeAsBytes();
            console(args);
            String stale = token();
            require(stale != null, "No quantum preview");
            cache.setAmount(STOCK + 1);
            NetworkQuantumStorage.syncBlock(loc, cache);
            NetworkQuantumStorage.updateDisplayItem(menu, cache);
            console("confirm " + stale);
            require(token() == null && cache.getAmountLong() == STOCK + 1
                && Arrays.equals(historical, cache.getItemStack().serializeAsBytes()), "Stale preview wrote data");
            cache.setAmount(STOCK);
            NetworkQuantumStorage.syncBlock(loc, cache);
            NetworkQuantumStorage.updateDisplayItem(menu, cache);
            console(args);
            String outputPreview = token();
            require(outputPreview != null, "Missing output preview");
            menu.replaceExistingItem(NetworkQuantumStorage.OUTPUT_SLOT, new ItemStack(Material.GOLD_INGOT, 64));
            console("confirm " + outputPreview);
            require(token() == null && Arrays.equals(historical, cache.getItemStack().serializeAsBytes())
                && menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT).getType() == Material.GOLD_INGOT,
                "Changed output was overwritten or stale confirmation accepted");
            menu.replaceExistingItem(NetworkQuantumStorage.OUTPUT_SLOT, new ItemStack(Material.DIAMOND, 64));
            console(args);
            String withdrawal = token();
            require(withdrawal != null, "Missing withdrawal preview");
            var drawn = cache.withdrawItem(1);
            require(drawn != null && drawn.getAmount() == 1 && cache.getAmountLong() == STOCK - 1
                && cache.restoreAmount(1) == 0, "Failed to return withdrawal");
            drawn.setAmount(0);
            console("confirm " + withdrawal);
            require(token() == null && !quantumBusy() && cache.getAmountLong() == STOCK
                && Arrays.equals(historical, cache.getItemStack().serializeAsBytes()),
                "Returned withdrawal revived stale Quantum approval");
            console(args);
            String restoredOutput = token();
            require(restoredOutput != null, "Missing restored output preview");
            int slot = NetworkQuantumStorage.OUTPUT_SLOT;
            var original = menu.getItemInSlot(slot).clone();
            menu.replaceExistingItem(slot, new ItemStack(Material.AIR));
            menu.replaceExistingItem(slot, original);
            console("confirm " + restoredOutput);
            require(token() == null && !quantumBusy() && original.equals(menu.getItemInSlot(slot))
                && Arrays.equals(historical, cache.getItemStack().serializeAsBytes()),
                "Restored output revived stale Quantum approval");
            console(args);
            String live = token();
            require(live != null && !live.equals(stale), "Missing fresh quantum preview");
            singleToken = live;
            delayInventorySave(loc);
            console("confirm " + live);
            require(token() == null && quantumBusy(), "Confirmation did not await its save");
            verifyQuantum(cache);
        }
        return true;
    }

    private void verifyQuantum(QuantumCache cache) {
        var output = StorageCacheUtils.getMenu(machine()).getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
        require(cache.getAmountLong() == STOCK && !cache.isVoidExcess()
            && Long.toString(STOCK).equals(StorageCacheUtils.getBlock(machine()).getData(NetworkQuantumStorage.BS_AMOUNT))
            && output != null && output.getType() == Material.DIAMOND && output.getAmount() == 64
            && Arrays.equals(cache.getItemStack().serializeAsBytes(), registered(WIRE, WIRE_MODEL).serializeAsBytes()),
            "Quantum model, output or stock mismatch");
    }

    private boolean repair() throws Exception {
        require(Networks.isDrawerMaintenanceOnly() && !Networks.isDrawerRuntimeActive()
                && Networks.getDataSource() == null && Networks.getQueryQueue() == null,
            "Maintenance must not hydrate ordinary Networks storage");
        var definition = SlimefunItem.getById(DRAWER);
        require(definition != null && !(definition instanceof NetworksDrawer)
                && definition.getBlockTicker() == null
                && !Slimefun.getRegistry().getMenuPresets().containsKey(DRAWER),
            "Expected the actual sterile maintenance definition");
        var doctor = Slimefun.getItemDoctorService().getResourcePackDoctor();
        if (!started) {
            require(Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    ITEM_UPDATE ? "sf doctor update networks" : "sf doctor rp sync confirm"),
                "Actual confirmed Doctor command unavailable");
            started = true;
        }
        if (doctor.isSweepActive()) return false;
        var status = doctor.statusLines();
        Files.write(file("doctor-status.txt"), status);
        if (status.stream().noneMatch(line -> line.contains("Networks owner reported verified drawer maintenance."))) {
            if (status.stream().anyMatch(line -> line.contains("Last pass")
                    && (line.contains("failures") || line.contains("Incomplete") || line.contains("Interrupted")))
                    || status.stream().anyMatch(line -> line.contains("Networks drawers unverified"))) {
                throw new AssertionError("Doctor explicitly refused the native migration: " + status);
            }
            return false;
        }
        require(status.stream().anyMatch(line -> line.contains("Last pass") && line.contains("Complete")),
            "Core did not report a complete pass");
        require(doctor.getNetworksMaintenanceStatus(Networks.getInstance()).name().equals("NO_PENDING_CHECKPOINT"),
            "Core retirement not observed");
        // Core acknowledgement precedes the addon's independent ledger readback.
        // Do not stop the server in that window; wait for the actual owner proof.
        require(ownerVerified.get() <= 1, "Duplicate maintenance worker proof");
        return ownerVerified.get() == 1;
    }

    private boolean verify() throws Exception {
        require(!DataSource.isDrawerStorageUnavailable() && !Networks.isDrawerMaintenanceOnly(),
            "Independent ordinary restart did not admit storage");
        require(SlimefunItem.getById(DRAWER) instanceof NetworksDrawer, "Real drawer definition not restored");
        placed().getChunk().load();
        if (!requested) {
            DataStorage.requestStorageData(id("placed"));
            DataStorage.requestStorageData(id("portable"));
            requested = true;
        }
        if (!DataStorage.isContainerLoaded(id("placed")) || !DataStorage.isContainerLoaded(id("portable"))) return false;
        StorageUnitData first = DataStorage.getCachedStorageData(id("placed")).orElseThrow();
        StorageUnitData second = DataStorage.getCachedStorageData(id("portable")).orElseThrow();
        var block = StorageCacheUtils.getBlock(placed());
        require(block != null && DRAWER.equals(block.getSfId()), "Placed drawer world record changed");
        require(first.isPlaced() && !second.isPlaced(), "Placed/portable identities changed");
        require(first.getOwner().getUniqueId().equals(OWNER) && second.getOwner().getUniqueId().equals(OWNER),
            "Drawer owners changed");
        require(first.getSizeType() == StorageUnitType.END_GAME_MAX
                && second.getSizeType() == StorageUnitType.END_GAME_MAX, "Drawer tier changed");
        require(first.getStoredItemsMap().size() == 2 && second.getStoredItemsMap().size() == 2,
            "Stored item IDs changed");
        if (ITEM_UPDATE) {
            verifyChest();
            var cache = NetworkQuantumStorage.getCaches().get(machine());
            if (cache == null || StorageCacheUtils.getMenu(machine()) == null) return false;
            verifyQuantum(cache);
            for (int i = 1; i <= 4; i++) {
                if (NetworkQuantumStorage.getCaches().get(bulkLocation(i)) == null
                    || StorageCacheUtils.getMenu(bulkLocation(i)) == null) return false;
            }
            verifyBulk(true);
            if (REAL_IE2 && !exerciseIE2(true)) return false;
            getLogger().info("Verified quantum model and stock after restart");
        }
        require(first.getStoredItemsMap().get(id("wire")).getAmount() == BIG, "Maximum balance changed");
        require(second.getStoredItemsMap().get(id("wire")).getAmount() == SECOND, "Portable balance changed");
        require(first.getStoredItemsMap().get(id("steel")).getAmount() == CONTROL, "Canonical balance changed");
        require(second.getStoredItemsMap().get(id("vanilla")).getAmount() == PLAIN, "Vanilla balance changed");
        require(first.getTotalAmountLong() == (long) BIG + CONTROL, "Long aggregate changed");
        require(second.getTotalAmountLong() == SECOND + PLAIN, "Portable aggregate changed");
        require(first.getStoredItemsMap().get(id("wire")).isSimilar(registered(WIRE, WIRE_MODEL)),
            "Hydrated drawer no longer matches registered item");

        // Python obtains these exact raw templates from the closed SQLite
        // snapshots. Runtime samples alone would hide historic model drift.
        ItemStack before = DataSource.getItemStack(Files.readString(file("wire-before.txt")));
        ItemStack after = DataSource.getItemStack(Files.readString(file("wire-after.txt")));
        require(before.getItemMeta().getCustomModelDataComponent().getFloats().equals(HISTORICAL),
            "Saved historic model bytes differ");
        var meta = before.getItemMeta();
        var model = meta.getCustomModelDataComponent();
        model.setFloats(ITEM_UPDATE ? List.of(WIRE_MODEL) : List.of(WIRE_MODEL, 19F));
        meta.setCustomModelDataComponent(model);
        require(before.setItemMeta(meta) && Arrays.equals(before.serializeAsBytes(), after.serializeAsBytes()),
            "Persisted repair changed something other than the first numeric model");
        return true;
    }

    private void verifyHistoricalCodec() throws Exception {
        Properties saved = new Properties();
        try (var in = Files.newInputStream(file("legacy-alias.properties"))) { saved.load(in); }
        var mapped = org.bukkit.configuration.serialization.ConfigurationSerialization.getClassByAlias(
            "io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack");
        require(mapped == ItemStack.class, "Historical alias must resolve to Bukkit ItemStack, found " + mapped);
        ItemStack wire = DataSource.getItemStack(saved.getProperty("wire"));
        ItemStack steel = DataSource.getItemStack(saved.getProperty("steel"));
        require(Slimefun.getItemDataService().getItemData(wire).orElse("").equals(WIRE)
                && wire.getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(WIRE_MODEL, 19F)),
            "Exact earlier wire alias did not recover its stored metadata");
        require(Slimefun.getItemDataService().getItemData(steel).orElse("").equals(STEEL)
                && steel.getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(STEEL_MODEL)),
            "Exact earlier steel alias did not recover its stored metadata");
        require(Arrays.equals(wire.serializeAsBytes(), DataSource.getItemStack(DataSource.getBase64String(wire)).serializeAsBytes()),
            "Legacy alias roundtrip changed native wire bytes");
        // Exercise the production subclass codec independently of the native
        // seed's detached ItemStack. A legacy numeric value must survive both
        // the subclass's serialization and its unsafe clone normalization.
        var original = new io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack(WIRE, wire);
        var meta = original.getItemMeta();
        var model = meta.getCustomModelDataComponent();
        model.setFloats(List.of(0F, 19F));
        meta.setCustomModelDataComponent(model);
        require(original.setItemMeta(meta), "Subclass fixture model setup failed");
        var detached = DataSource.getItemStack(DataSource.getBase64String(original));
        require(!(detached instanceof io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack)
                && Arrays.equals(original.serializeAsBytes(), detached.serializeAsBytes())
                && detached.getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(0F, 19F)),
            "Subclass serializer did not preserve the actual historical bytes");
    }

    @Override public void onDisable() {
        saveGate.complete(null);
        if (ownerProof != null && Networks.getInstance() != null) {
            Networks.getInstance().getLogger().removeHandler(ownerProof);
        }
    }

    private int id(String key) { return Integer.parseInt(ids.getProperty(key)); }

    private static ItemStack registered(String id, float expected) {
        var definition = SlimefunItem.getById(id);
        require(definition != null, "Missing registered item " + id);
        ItemStack item = ItemStack.deserializeBytes(definition.getItem().serializeAsBytes());
        item.setAmount(1);
        require(!item.getItemMeta().getCustomModelDataComponent().getFloats().isEmpty()
                && item.getItemMeta().getCustomModelDataComponent().getFloats().getFirst() == expected,
            "Configured v84 model does not match " + id);
        return item;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private void fail(Throwable failure) {
        getLogger().log(java.util.logging.Level.SEVERE, "NATIVE_DRAWER_DOCTOR_FAIL " + phase, failure);
        try { Files.writeString(file("result.txt"), "FAIL " + phase + ": " + failure + "\n"); }
        catch (Exception ignored) { }
        Bukkit.shutdown();
    }
}

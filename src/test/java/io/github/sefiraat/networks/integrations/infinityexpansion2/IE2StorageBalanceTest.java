package io.github.sefiraat.networks.integrations.infinityexpansion2;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.thebusybiscuit.slimefun4.api.SlimefunAddon;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.util.Map;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IE2StorageBalanceTest {
    public interface StorageUnit {
        int getCapacity();
        int[] getInputSlots();
        int[] getOutputSlots();
    }

    public interface ExpandedUnit extends StorageUnit {
        long getCapacityLong();
        Map<Location, Object> getCaches();
    }

    // The compatibility getters deliberately saturate on the ten-tier Legacy build.
    public record Cache(ItemStack getItemStack, long getAmountLong, long getLimitLong) {
        public int getAmount() { return (int) Math.min(Integer.MAX_VALUE, getAmountLong); }
        public int getLimit() { return (int) Math.min(Integer.MAX_VALUE, getLimitLong); }
    }

    public record PlainCache(ItemStack getItemStack, long getAmount, long getLimit) { }

    private final Location location = new Location(null, 12, 64, 34);
    private InfinityExpansion2Integration adapter;
    private MockedStatic<StorageCacheUtils> storage;
    private SlimefunItem item;
    private ExpandedUnit unit;
    private BlockMenu menu;

    @BeforeEach
    void setUp() throws Exception {
        MockBukkit.mock();
        JavaPlugin plugin = mock(JavaPlugin.class);
        SlimefunAddon addon = mock(SlimefunAddon.class);
        when(plugin.isEnabled()).thenReturn(true);
        when(addon.getJavaPlugin()).thenReturn(plugin);
        adapter = new InfinityExpansion2Integration(plugin);
        item = mock(SlimefunItem.class, withSettings().extraInterfaces(ExpandedUnit.class));
        when(item.getAddon()).thenReturn(addon);
        when(item.getId()).thenReturn("IE_STORAGE_UNIT_10");
        unit = (ExpandedUnit) item;
        when(unit.getInputSlots()).thenReturn(new int[]{10});
        when(unit.getOutputSlots()).thenReturn(new int[]{16, 16});
        menu = mock(BlockMenu.class);
        storage = mockStatic(StorageCacheUtils.class);
        storage.when(() -> StorageCacheUtils.getMenu(location)).thenReturn(menu);
    }

    @AfterEach
    void tearDown() {
        storage.close();
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(longs = {1024, 6400, 25600, 102400, 409600, 1_600_000_000L, 2_147_483_648L,
        4_294_967_296L, 8_589_934_592L, 137_438_953_472L})
    void fullReservePlusOneMatchingOutputExcludesPendingInput(long capacity) throws Exception {
        var cache = new Cache(new ItemStack(Material.DIAMOND), capacity, capacity);
        when(unit.getCapacity()).thenReturn(cache.getLimit());
        when(unit.getCapacityLong()).thenReturn(capacity);
        when(unit.getCaches()).thenReturn(Map.of(location, cache));
        when(menu.getItemInSlot(10)).thenReturn(new ItemStack(Material.DIAMOND, 23));
        when(menu.getItemInSlot(16)).thenReturn(new ItemStack(Material.DIAMOND, 64));

        var barrel = adapter.getBarrel(location, item, false);
        assertNotNull(barrel);
        assertEquals(capacity, barrel.getLimit());
        assertEquals(capacity + 64, barrel.getAmount());
        assertEquals(1, barrel.getItemStack().getAmount());
        assertEquals(capacity, adapter.doctorTemplate(cache).amount());
    }

    @Test
    void ordinaryLongGettersKeepOutputSeparateUntilTheReserveDrains() throws Exception {
        var template = new ItemStack(Material.EMERALD);
        var output = new ItemStack(Material.DIAMOND, 17);
        when(unit.getCapacityLong()).thenReturn(137_438_953_472L);
        when(unit.getCaches()).thenReturn(Map.of(location, new PlainCache(template, 4_294_967_301L, 137_438_953_472L)));
        when(menu.getItemInSlot(16)).thenReturn(output);
        var barrel = adapter.getBarrel(location, item, false);
        assertEquals(4_294_967_301L, barrel.getAmount());
        assertTrue(template.isSimilar(barrel.getItemStack()));

        when(unit.getCaches()).thenReturn(Map.of(location, new PlainCache(template, 0L, 137_438_953_472L)));
        barrel = adapter.getBarrel(location, item, false);
        assertEquals(17, barrel.getAmount());
        assertTrue(output.isSimilar(barrel.getItemStack()));
    }

    @ParameterizedTest
    @ValueSource(ints = {6, 10})
    void doctorVisitsEveryRegisteredTierOnBothLegacyBuilds(int tiers) throws Exception {
        when(unit.getCaches()).thenReturn(Map.of());
        try (var registry = mockStatic(SlimefunItem.class)) {
            for (int tier = 1; tier <= tiers; tier++) {
                String id = "IE_STORAGE_UNIT_" + tier;
                registry.when(() -> SlimefunItem.getById(id)).thenReturn(item);
            }
            var scan = new IE2StorageInspection(adapter);
            while (scan.hasNext()) assertNull(scan.step());
            verify(unit, times(tiers)).getCaches();
        }
    }

    @Test
    void persistedReserveAndUnitCapacityAreNotTruncatedWhenCacheGettersAreAbsent() throws Exception {
        when(unit.getCapacity()).thenReturn(Integer.MAX_VALUE);
        when(unit.getCapacityLong()).thenReturn(137_438_953_472L);
        when(unit.getCaches()).thenReturn(Map.of(location, new Object()));
        var data = mock(SlimefunBlockData.class);
        storage.when(() -> StorageCacheUtils.getBlock(location)).thenReturn(data);
        when(data.getData("stored_amount")).thenReturn("137438953408", "invalid", Long.toString(Long.MAX_VALUE));
        when(menu.getItemInSlot(16)).thenReturn(new ItemStack(Material.DIAMOND, 64));
        var barrel = adapter.getBarrel(location, item, false);
        assertEquals(137_438_953_472L, barrel.getLimit());
        assertEquals(137_438_953_472L, barrel.getAmount());
        assertEquals(64L, adapter.getBarrel(location, item, false).getAmount());
        assertNull(adapter.getBarrel(location, item, false));
    }
}

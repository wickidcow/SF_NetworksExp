package com.balugaq.netex.api.data;

import com.balugaq.netex.api.enums.MinecraftVersion;
import com.balugaq.netex.api.enums.StorageUnitType;
import com.balugaq.netex.utils.Lang;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.core.managers.ConfigManager;
import com.ytdd9527.networksexpansion.implementation.machines.unit.NetworksDrawer;
import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import com.ytdd9527.networksexpansion.utils.databases.DataStorage;
import com.ytdd9527.networksexpansion.utils.databases.DrawerGameplayFixture;
import com.ytdd9527.networksexpansion.utils.databases.DrawerStartupGeneration;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.stackcaches.ItemRequest;
import io.github.sefiraat.networks.managers.SupportedPluginManager;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real stored quantities and physical deposit remainders, including intentional valid Void Excess. */
class DrawerInvalidBalanceTest {
    private final List<MockedStatic<?>> mocks = new ArrayList<>();
    private final Location location = new Location(null, 14, 64, 14);
    private MockedStatic<DataStorage> persistence;
    private MockedStatic<Networks> networks;
    private DrawerStartupGeneration generation;
    private ItemStack template;

    @BeforeEach
    void setUp() throws Exception {
        MockBukkit.mock();
        networks = keep(mockStatic(Networks.class));
        var integrations = keep(mockStatic(SupportedPluginManager.class));
        Networks plugin = mock(Networks.class);
        ConfigManager config = mock(ConfigManager.class);
        SupportedPluginManager supported = mock(SupportedPluginManager.class);
        networks.when(Networks::getInstance).thenReturn(plugin);
        generation = DrawerGameplayFixture.admit(networks);
        networks.when(Networks::getConfigManager).thenReturn(config);
        networks.when(Networks::getSupportedPluginManager).thenReturn(supported);
        integrations.when(SupportedPluginManager::getInstance).thenReturn(supported);
        when(plugin.getName()).thenReturn("Networks");
        when(plugin.namespace()).thenReturn("networks");
        when(plugin.getMCVersion()).thenReturn(MinecraftVersion.UNKNOWN);
        when(config.useBukkitItemComparison()).thenReturn(true);
        keep(mockStatic(Lang.class, call -> switch (call.getMethod().getName()) {
            case "getString" -> (String) call.getArgument(0);
            case "getStringArray" -> new String[0];
            case "getIcon" -> new ItemStack((Material) call.getArgument(1));
            default -> RETURNS_DEFAULTS.answer(call);
        }));
        Class.forName("io.github.sefiraat.networks.utils.StackUtils");
        Class.forName("io.github.sefiraat.networks.network.NetworkRoot");
        Class.forName(NetworksDrawer.class.getName());
        keep(mockStatic(SlimefunItem.class));
        persistence = keep(mockStatic(DataStorage.class));
        template = new ItemStack(Material.DIAMOND);
        template.editMeta(meta -> meta.getPersistentDataContainer().set(
            new NamespacedKey("drawer_balance", "identity"), PersistentDataType.STRING, "preserve-exact"));
        StorageUnitData.clearAllAccessHistory();
    }

    @AfterEach
    void tearDown() throws Exception {
        try { voidExcesses().remove(location); }
        finally {
            StorageUnitData.clearAllAccessHistory();
            for (int i = mocks.size() - 1; i >= 0; i--) mocks.get(i).close();
            MockBukkit.unmock();
        }
    }

    @ParameterizedTest
    @CsvSource({"300,false", "300,true", "-7,false", "-7,true",
        "2147483647,false", "2147483647,true", "-2147483648,false", "-2147483648,true"})
    void invalidStoredBalanceNeverConsumesInputOrRepairsOriginalStock(int original, boolean voidExcess) throws Exception {
        StorageUnitData drawer = drawer(original);
        if (voidExcess) voidExcesses().add(location);
        ItemContainer canonical = drawer.getStoredItemsMap().get(3);
        ItemStack identity = canonical.getSample();
        ItemStack incoming = template.asQuantity(13);
        ItemStack sourceBefore = incoming.clone();
        drawer.depositItemStack0(location, incoming, true);
        assertAll(
            () -> assertEquals(original, canonical.getAmount(), "Invalid saved stock must be preserved without guessing"),
            () -> assertSame(canonical, drawer.getStoredItemsMap().get(3)),
            () -> assertEquals(identity, canonical.getSample()),
            () -> assertEquals(sourceBefore, incoming, "Void Excess is not permission to delete input on invalid storage"),
            persistence::verifyNoInteractions);
    }

    @ParameterizedTest
    @ValueSource(ints = {300, -7, Integer.MAX_VALUE, Integer.MIN_VALUE})
    void directAdditionRefusesInvalidStockWithThePublicZeroAcceptanceContract(int original) {
        StorageUnitData drawer = drawer(original);
        ItemStack incoming = template.asQuantity(13);
        assertEquals(0, drawer.addStoredItem0(location, incoming, 13, true, false));
        assertEquals(original, drawer.getStoredItemsMap().get(3).getAmount());
        assertEquals(13, incoming.getAmount());
        persistence.verifyNoInteractions();
    }

    @ParameterizedTest
    @CsvSource({"-7,false", "-7,true", "-2147483648,false", "-2147483648,true"})
    void withdrawalMustNotForgetAnInvalidNegativeRecord(int original, boolean contentLocked) {
        StorageUnitData drawer = drawer(original);
        ItemContainer canonical = drawer.getStoredItemsMap().get(3);
        ItemStack requested = template.clone();
        assertNull(drawer.requestItem0(location, new ItemRequest(requested, 1), contentLocked));
        assertSame(canonical, drawer.getStoredItemsMap().get(3), "Invalid negative stock is not an empty entry");
        assertEquals(original, canonical.getAmount());
        assertEquals(template, requested);
        persistence.verifyNoInteractions();
    }

    @ParameterizedTest
    @CsvSource({"249,false,6", "249,true,0", "256,false,13", "256,true,0"})
    void validFullAndPartialBalancesRetainTheirConfiguredOverflowBehavior(
        int original, boolean voidExcess, int expectedRemainder) throws Exception {
        StorageUnitData drawer = drawer(original);
        if (voidExcess) voidExcesses().add(location);
        ItemStack incoming = template.asQuantity(13);
        drawer.depositItemStack0(location, incoming, true);
        assertEquals(256, drawer.getStoredItemsMap().get(3).getAmount());
        assertEquals(expectedRemainder, incoming.getAmount());
        if (original < 256) persistence.verify(() -> DataStorage.setStoredAmount(7, 3, 256));
        else persistence.verifyNoInteractions();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void quarantinedCacheRejectsEveryNewTransferWithoutVoidingInput(boolean voidExcess) throws Exception {
        StorageUnitData drawer = drawer(16);
        if (voidExcess) voidExcesses().add(location);
        ItemContainer stored = drawer.getStoredItemsMap().get(3);
        ItemStack incoming = template.asQuantity(13);
        ItemStack before = incoming.clone();
        {
            DataSource source = DrawerGameplayFixture.readySource(networks);
            when(source.isQuarantined()).thenReturn(true);
            drawer.depositItemStack0(location, incoming, false);
            assertEquals(0, drawer.addStoredItem0(location, incoming, 13, false, false));
            assertNull(drawer.requestItem0(location, new ItemRequest(template.clone(), 3), false));
            assertEquals(0, drawer.depositFromVerifiedSource(location, stored, incoming, 13,
                (amount, unchanged) -> { fail("Quarantine must not call a physical debit"); return false; }));
            assertEquals(0, drawer.depositFromVerifiedSource(location, incoming, false, false,
                (amount, unchanged) -> { fail("Quarantine must not call a physical debit"); return false; }));
            assertEquals(0, drawer.withdrawToVerifiedDestination(location, stored, 3, false,
                (offered, unchanged) -> { fail("Quarantine must not call a physical credit"); return 0; }));
            assertEquals(before, incoming);
            assertEquals(16, stored.getAmount());
            assertSame(stored, drawer.getStoredItemsMap().get(3));
            persistence.verifyNoInteractions();
        }
    }

    @Test
    void quarantineInsideVerifiedDepositCompletesOnlyAdmittedReceipt() {
        StorageUnitData drawer = drawer(16);
        ItemContainer stored = drawer.getStoredItemsMap().get(3);
        ItemStack incoming = template.asQuantity(13);
        {
            DataSource source = DrawerGameplayFixture.readySource(networks);
            var fault = new java.util.concurrent.atomic.AtomicBoolean();
            when(source.isQuarantined()).thenAnswer(call -> fault.get());
            int consumed = drawer.depositFromVerifiedSource(location, stored, incoming, 13,
                (amount, unchanged) -> {
                    assertTrue(unchanged.getAsBoolean());
                    assertEquals(13, amount);
                    fault.set(true);
                    return true;
                });
            assertEquals(13, consumed);
            assertEquals(29, stored.getAmount());
            assertFalse(drawer.hasUnverifiedSourceTransfer());
            assertEquals(0, drawer.depositFromVerifiedSource(location, stored, incoming, 13,
                (amount, unchanged) -> { fail("New deposit must be refused"); return false; }));
            persistence.verify(() -> DataStorage.setStoredAmount(7, 3, 29));
            persistence.verifyNoMoreInteractions();
        }
    }

    @Test
    void quarantineInsideVerifiedWithdrawalCompletesOnlyAdmittedReceipt() {
        StorageUnitData drawer = drawer(16);
        ItemContainer stored = drawer.getStoredItemsMap().get(3);
        {
            DataSource source = DrawerGameplayFixture.readySource(networks);
            var fault = new java.util.concurrent.atomic.AtomicBoolean();
            when(source.isQuarantined()).thenAnswer(call -> fault.get());
            int credited = drawer.withdrawToVerifiedDestination(location, stored, 16, true,
                (offered, unchanged) -> {
                    assertTrue(unchanged.getAsBoolean());
                    assertEquals(16, offered.getAmount());
                    fault.set(true);
                    return 16;
                });
            assertEquals(16, credited);
            assertEquals(0, stored.getAmount());
            assertSame(stored, drawer.getStoredItemsMap().get(3));
            assertFalse(drawer.hasUnverifiedSourceTransfer());
            assertEquals(0, drawer.withdrawToVerifiedDestination(location, stored, 1, false,
                (offered, unchanged) -> { fail("New withdrawal must be refused"); return 0; }));
            persistence.verify(() -> DataStorage.setStoredAmount(7, 3, 0));
            persistence.verifyNoMoreInteractions();
        }
    }

    @Test
    void quarantinedBreakCancelsBeforeAccessingBlockMenuOrStorage() {
        DataSource source = DrawerGameplayFixture.readySource(networks);
        when(source.isQuarantined()).thenReturn(true);
        NetworksDrawer machine = mock(NetworksDrawer.class, CALLS_REAL_METHODS);
        BlockBreakEvent event = mock(BlockBreakEvent.class);

        machine.onBreak(event);

        verify(event).setCancelled(true);
        verifyNoMoreInteractions(event);
        persistence.verifyNoInteractions();
    }

    @Test
    void quarantinedTickerDoesNotCleanZeroStockOrReadBlockAndNormalTickerStillCleans() throws Exception {
        DataSource source = DrawerGameplayFixture.readySource(networks);
        when(source.isQuarantined()).thenReturn(true);
        NetworksDrawer machine = mock(NetworksDrawer.class, CALLS_REAL_METHODS);
        Block block = mock(Block.class);
        when(block.getLocation()).thenReturn(location);
        StorageUnitData drawer = drawer(0);
        ItemContainer original = drawer.getStoredItemsMap().get(3);
        var storage = NetworksDrawer.getAllStorageData();
        var prior = storage.put(location, drawer);
        var tick = NetworksDrawer.class.getDeclaredMethod("onTick", Block.class);
        tick.setAccessible(true);

        try (var menus = mockStatic(StorageCacheUtils.class)) {
            tick.invoke(machine, block);
            verifyNoInteractions(block);
            menus.verifyNoInteractions();
            assertSame(drawer, storage.get(location));
            assertSame(original, drawer.getStoredItemsMap().get(3));
            assertEquals(0, original.getAmount());
            persistence.verifyNoInteractions();

            when(source.isQuarantined()).thenReturn(false);
            tick.invoke(machine, block);
            verify(block).getLocation();
            assertNull(drawer.getStoredItemsMap().get(3));
            persistence.verify(() -> DataStorage.deleteStoredItem(7, 3));
        } finally {
            if (prior == null) storage.remove(location, drawer);
            else storage.replace(location, drawer, prior);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void activeOrUnverifiedReceiptPreservesPhysicalDrawerAndMode(boolean ambiguous) throws Exception {
        StorageUnitData drawer = drawer(16);
        ItemContainer stored = drawer.getStoredItemsMap().get(3);
        var storage = NetworksDrawer.getAllStorageData();
        var prior = storage.put(location, drawer);
        NetworksDrawer machine = mock(NetworksDrawer.class, CALLS_REAL_METHODS);
        Block block = mock(Block.class);
        when(block.getLocation()).thenReturn(location);
        BlockBreakEvent activeBreak = mock(BlockBreakEvent.class);
        when(activeBreak.getBlock()).thenReturn(block);
        BlockMenu menu = mock(BlockMenu.class);
        var switchLock = NetworksDrawer.class.getDeclaredMethod("switchLock", BlockMenu.class, Location.class);
        var switchVoid = NetworksDrawer.class.getDeclaredMethod("switchVoidExcess", BlockMenu.class, Location.class);
        var switchQuick = NetworksDrawer.class.getDeclaredMethod("switchQuickTransferMode", BlockMenu.class, Location.class);
        var tick = NetworksDrawer.class.getDeclaredMethod("onTick", Block.class);
        switchLock.setAccessible(true);
        switchVoid.setAccessible(true);
        switchQuick.setAccessible(true);
        tick.setAccessible(true);

        try (var menus = mockStatic(StorageCacheUtils.class)) {
            menus.when(() -> StorageCacheUtils.getMenu(location)).thenReturn(menu);
            StorageUnitData.DestinationCredit credit = (offered, unchanged) -> {
                assertTrue(drawer.hasPendingOrUnverifiedTransfer());
                machine.onBreak(activeBreak);
                verify(activeBreak).setCancelled(true);
                assertSame(drawer, storage.get(location));
                assertSame(stored, drawer.getStoredItemsMap().get(3));
                assertTrue(drawer.isPlaced());
                assertEquals(16, stored.getAmount());
                if (ambiguous) throw new IllegalStateException("Uncertain destination receipt");
                return 3;
            };
            if (ambiguous) {
                assertThrows(IllegalStateException.class,
                    () -> drawer.withdrawToVerifiedDestination(location, stored, 3, false, credit));
                assertTrue(drawer.hasUnverifiedSourceTransfer());
                BlockBreakEvent retry = mock(BlockBreakEvent.class);
                when(retry.getBlock()).thenReturn(block);
                machine.onBreak(retry);
                verify(retry).setCancelled(true);
                tick.invoke(machine, block);
                switchLock.invoke(machine, menu, location);
                switchVoid.invoke(machine, menu, location);
                switchQuick.invoke(null, menu, location);
                assertSame(drawer, storage.get(location));
                assertSame(stored, drawer.getStoredItemsMap().get(3));
                assertEquals(16, stored.getAmount());
                assertTrue(drawer.isPlaced());
                verifyNoInteractions(menu);
                menus.verify(() -> StorageCacheUtils.getMenu(location), times(3));
                menus.verifyNoMoreInteractions();
                persistence.verifyNoInteractions();
            } else {
                assertEquals(3, drawer.withdrawToVerifiedDestination(location, stored, 3, false, credit));
                assertFalse(drawer.hasPendingOrUnverifiedTransfer());
                assertEquals(13, stored.getAmount());
                persistence.verify(() -> DataStorage.setStoredAmount(7, 3, 13));
                persistence.verifyNoMoreInteractions();
                menus.verifyNoInteractions();
            }
            verify(block, times(ambiguous ? 3 : 1)).getLocation();
            verifyNoMoreInteractions(block);
        } finally {
            if (prior == null) storage.remove(location, drawer);
            else storage.replace(location, drawer, prior);
        }
    }

    @Test
    void quarantinedHydrationAndModeChangesDoNotAccessStorageOrMenu() throws Exception {
        DataSource source = DrawerGameplayFixture.readySource(networks);
        when(source.isQuarantined()).thenReturn(true);
        NetworksDrawer machine = mock(NetworksDrawer.class, CALLS_REAL_METHODS);
        BlockMenu menu = mock(BlockMenu.class);

        try (var menus = mockStatic(StorageCacheUtils.class)) {
            NetworksDrawer.requestData(location, 7);
            for (String name : List.of("switchLock", "switchVoidExcess", "switchQuickTransferMode")) {
                var method = NetworksDrawer.class.getDeclaredMethod(name, BlockMenu.class, Location.class);
                method.setAccessible(true);
                method.invoke(name.equals("switchQuickTransferMode") ? null : machine, menu, location);
            }
            verifyNoInteractions(menu);
            menus.verifyNoInteractions();
            persistence.verifyNoInteractions();
        }
    }

    @Test
    void retiredStartupGenerationRejectsPreviouslyHydratedDrawerBeforeWorldAccess() throws Exception {
        assertFalse(DataSource.isDrawerStorageUnavailable());
        generation.retireStopping();
        assertTrue(DataSource.isDrawerStorageUnavailable());
        NetworksDrawer machine = mock(NetworksDrawer.class, CALLS_REAL_METHODS);
        BlockBreakEvent event = mock(BlockBreakEvent.class);
        machine.onBreak(event);
        verify(event).setCancelled(true);
        verifyNoMoreInteractions(event);
        var tick = NetworksDrawer.class.getDeclaredMethod("onTick", Block.class);
        tick.setAccessible(true);
        Block block = mock(Block.class);
        tick.invoke(machine, block);
        verifyNoInteractions(block);
        persistence.verifyNoInteractions();
    }

    @Test
    void modeAdmissionAllowsCurrentHydratedMenuButRejectsStaleOrUnhydratedOwner() throws Exception {
        StorageUnitData drawer = drawer(16);
        var storage = NetworksDrawer.getAllStorageData();
        var prior = storage.put(location, drawer);
        BlockMenu current = mock(BlockMenu.class);
        BlockMenu stale = mock(BlockMenu.class);
        var admission = NetworksDrawer.class.getDeclaredMethod("canChangeDrawerMode", BlockMenu.class, Location.class);
        admission.setAccessible(true);

        try (var menus = mockStatic(StorageCacheUtils.class)) {
            menus.when(() -> StorageCacheUtils.getMenu(location)).thenReturn(current);
            assertEquals(true, admission.invoke(null, current, location));
            assertEquals(false, admission.invoke(null, stale, location));
            storage.remove(location, drawer);
            assertEquals(false, admission.invoke(null, current, location));
            persistence.verifyNoInteractions();
            verifyNoInteractions(current, stale);
        } finally {
            if (prior == null) storage.remove(location, drawer);
            else storage.put(location, prior);
        }
    }

    @Test
    void unverifiedGlobalCacheOwnerPreventsBreakWhenLocationCacheIsMissing() {
        StorageUnitData drawer = drawer(16);
        ItemContainer stored = drawer.getStoredItemsMap().get(3);
        assertThrows(IllegalStateException.class, () ->
            drawer.withdrawToVerifiedDestination(location, stored, 3, false, (offered, unchanged) -> {
                throw new IllegalStateException("Uncertain destination receipt");
            }));
        var storage = NetworksDrawer.getAllStorageData();
        var prior = storage.remove(location);
        NetworksDrawer machine = mock(NetworksDrawer.class, CALLS_REAL_METHODS);
        Block block = mock(Block.class);
        BlockBreakEvent event = mock(BlockBreakEvent.class);
        when(block.getLocation()).thenReturn(location);
        when(event.getBlock()).thenReturn(block);
        persistence.when(() -> DataStorage.getCachedStorageData(7)).thenReturn(java.util.Optional.of(drawer));

        try (var menus = mockStatic(StorageCacheUtils.class)) {
            menus.when(() -> StorageCacheUtils.getData(location, "containerId")).thenReturn("7");
            machine.onBreak(event);
            verify(event).setCancelled(true);
            verify(block).getLocation();
            verifyNoMoreInteractions(block);
            menus.verify(() -> StorageCacheUtils.getData(location, "containerId"));
            menus.verifyNoMoreInteractions();
            persistence.verify(() -> DataStorage.getCachedStorageData(7));
            persistence.verifyNoMoreInteractions();
            assertNull(storage.get(location));
            assertTrue(drawer.isPlaced());
            assertTrue(drawer.hasUnverifiedSourceTransfer());
            assertEquals(16, stored.getAmount());
            assertSame(stored, drawer.getStoredItemsMap().get(3));
        } finally {
            if (prior != null) storage.put(location, prior);
        }
    }

    @Test
    void directMutatorsAndNewTransfersRejectSqlQuarantine() {
        StorageUnitData drawer = drawer(16);
        DataSource source = DrawerGameplayFixture.readySource(networks);
        when(source.isQuarantined()).thenReturn(true);
        assertNewMutationsRefused(drawer);
        when(source.isQuarantined()).thenReturn(false);
        drawer.setPlaced(false);
        drawer.setSizeType(StorageUnitType.MINI);
        Location next = location.clone().add(1, 0, 0);
        drawer.setLastLocation(next);
        drawer.setItemAmount(3, 5);
        drawer.removeAmount(3, 2);
        drawer.removeItem(3);
        assertFalse(drawer.isPlaced());
        assertEquals(StorageUnitType.MINI, drawer.getSizeType());
        assertEquals(next, drawer.getLastLocation());
        assertFalse(drawer.getStoredItemsMap().containsKey(3));
        persistence.verify(() -> DataStorage.persistContainerStatus(drawer, false));
        persistence.verify(() -> DataStorage.persistContainerSizeType(drawer, StorageUnitType.MINI));
        persistence.verify(() -> DataStorage.persistContainerLocation(drawer, next));
        persistence.verify(() -> DataStorage.setStoredAmount(7, 3, 5));
        persistence.verify(() -> DataStorage.setStoredAmount(7, 3, 3));
        persistence.verify(() -> DataStorage.deleteStoredItem(7, 3));
        persistence.verifyNoMoreInteractions();
    }

    @Test
    void withdrawalPreparationRefusesNewMutationButOrdinaryWithdrawalStillDeletesEmptyEntry() throws Exception {
        StorageUnitData drawer = drawer(16);
        // Inject the precise preparation state; separate normal-path control below.
        Field preparing = StorageUnitData.class.getDeclaredField("withdrawalPreparing");
        preparing.setAccessible(true);
        try {
            preparing.setBoolean(drawer, true);
            assertNewMutationsRefused(drawer);
        } finally {
            preparing.setBoolean(drawer, false);
        }
        ItemStack result = drawer.requestItem0(location, new ItemRequest(template.clone(), 16), false);
        assertNotNull(result);
        assertEquals(template.asQuantity(16), result);
        assertFalse(drawer.getStoredItemsMap().containsKey(3));
        persistence.verify(() -> DataStorage.deleteStoredItem(7, 3));
        persistence.verifyNoMoreInteractions();
    }

    @Test
    void actualVerifiedWithdrawalCallbackCannotMutateDrawerThroughPublicSetters() {
        StorageUnitData drawer = drawer(16);
        ItemContainer original = drawer.getStoredItemsMap().get(3);
        assertEquals(3, drawer.withdrawToVerifiedDestination(location, original, 3, false,
            (offered, unchanged) -> {
                assertNewMutationsRefused(drawer);
                assertTrue(unchanged.getAsBoolean());
                return 3;
            }));
        assertEquals(13, original.getAmount());
        assertFalse(drawer.hasPendingOrUnverifiedTransfer());
        persistence.verify(() -> DataStorage.setStoredAmount(7, 3, 13));
        persistence.verifyNoMoreInteractions();
    }

    private void assertNewMutationsRefused(StorageUnitData drawer) {
        ItemContainer original = drawer.getStoredItemsMap().get(3);
        drawer.setPlaced(false);
        drawer.setSizeType(StorageUnitType.MINI);
        drawer.setLastLocation(location.clone().add(1, 0, 0));
        drawer.setItemAmount(3, -1);
        drawer.setItemAmount(3, 2);
        drawer.removeAmount(3, 2);
        drawer.removeItem(3);
        ItemStack incoming = template.asQuantity(13);
        drawer.depositItemStack0(location, incoming, true);
        assertEquals(0, drawer.addStoredItem0(location, incoming, 13, true, false));
        assertNull(drawer.requestItem0(location, new ItemRequest(template.clone(), 3), false));
        assertEquals(0, drawer.depositFromVerifiedSource(location, original, incoming, 13,
            (amount, unchanged) -> { fail("Unexpected physical debit"); return false; }));
        assertEquals(0, drawer.depositFromVerifiedSource(location, incoming, false, false,
            (amount, unchanged) -> { fail("Unexpected physical debit"); return false; }));
        assertEquals(0, drawer.withdrawToVerifiedDestination(location, original, 3, false,
            (offered, unchanged) -> { fail("Unexpected physical credit"); return 0; }));
        assertTrue(drawer.isPlaced());
        assertEquals(StorageUnitType.TINY, drawer.getSizeType());
        assertEquals(location, drawer.getLastLocation());
        assertSame(original, drawer.getStoredItemsMap().get(3));
        assertEquals(16, original.getAmount());
        assertEquals(template.asQuantity(13), incoming);
        persistence.verifyNoInteractions();
    }

    private StorageUnitData drawer(int amount) {
        var entries = new ConcurrentHashMap<Integer, ItemContainer>();
        entries.put(3, new ItemContainer(3, template, amount));
        return new StorageUnitData(7, mock(OfflinePlayer.class), StorageUnitType.TINY, true, location, entries);
    }

    private <T> MockedStatic<T> keep(MockedStatic<T> value) { mocks.add(value); return value; }

    @SuppressWarnings("unchecked")
    private static Set<Location> voidExcesses() throws Exception {
        Field field = NetworksDrawer.class.getDeclaredField("voidExcesses");
        field.setAccessible(true);
        return (Set<Location>) field.get(null);
    }
}

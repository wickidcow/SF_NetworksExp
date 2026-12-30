package io.github.sefiraat.networks.slimefun.network;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.sefiraat.networks.NetworkStorage;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.util.List;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NetworkBlockDropTest {
    private MockedStatic<Slimefun> slimefun;
    private MockedStatic<StorageCacheUtils> storage;
    private MockedStatic<NetworkStorage> nodes;
    private Location location;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        location = new Location(server.addSimpleWorld("network-break"), 8, 74, 9);
        slimefun = mockStatic(Slimefun.class, RETURNS_DEEP_STUBS);
        storage = mockStatic(StorageCacheUtils.class);
        nodes = mockStatic(NetworkStorage.class);
    }

    @AfterEach
    void tearDown() {
        nodes.close();
        storage.close();
        slimefun.close();
        MockBukkit.unmock();
    }

    @Test
    void bridgeLeavesGlassAndBlockRecordUntilSlimefunCommitsTheBreak() {
        var bridge = mock(NetworkBridge.class, CALLS_REAL_METHODS);
        var event = breakEvent(Material.WHITE_STAINED_GLASS);
        bridge.onBreak(event);
        bridge.postBreak(event);
        assertAwaitingCore(event, Material.WHITE_STAINED_GLASS);
    }

    @Test
    void cellReleasesEachOccupiedSlotOnceWithoutDeletingTheBlockRecord() {
        var cell = mock(NetworkCell.class, CALLS_REAL_METHODS);
        doReturn(List.of(0, 53)).when(cell).getSlotsToDrop();
        var menu = mock(BlockMenu.class);
        storage.when(() -> StorageCacheUtils.getMenu(location)).thenReturn(menu);
        var event = breakEvent(Material.HONEYCOMB_BLOCK);
        cell.onBreak(event);
        verify(menu).dropItems(location, 0);
        verify(menu).dropItems(location, 53);
        verifyNoMoreInteractions(menu);
        assertAwaitingCore(event, Material.HONEYCOMB_BLOCK);
    }

    @Test
    void cancelledPlacementStillClearsTheProvisionalRecord() {
        var bridge = mock(NetworkBridge.class, CALLS_REAL_METHODS);
        var controller = Slimefun.getDatabaseManager().getBlockDataController();
        bridge.cleanupCancelledPlacement(location);
        nodes.verify(() -> NetworkStorage.removeNode(location));
        verify(controller).removeBlock(location);
    }

    private BlockBreakEvent breakEvent(Material material) {
        location.getBlock().setType(material);
        return new BlockBreakEvent(location.getBlock(), mock(Player.class));
    }

    private void assertAwaitingCore(BlockBreakEvent event, Material material) {
        assertFalse(event.isCancelled());
        assertTrue(event.isDropItems());
        assertEquals(material, event.getBlock().getType());
        nodes.verify(() -> NetworkStorage.removeNode(location));
        slimefun.verify(Slimefun::getDatabaseManager, never());
    }
}

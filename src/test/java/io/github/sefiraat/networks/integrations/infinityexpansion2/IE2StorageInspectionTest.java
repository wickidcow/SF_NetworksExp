package io.github.sefiraat.networks.integrations.infinityexpansion2;

import io.github.sefiraat.networks.integrations.infinityexpansion2.IE2StorageInspection.Source;
import java.util.ArrayList;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IE2StorageInspectionTest {
    public record Position(World world) {
        public World getWorld() { return world; }
        public int getX() { return -19; }
        public int getY() { return 61; }
        public int getZ() { return 78; }
        public Object getBlock() { throw new AssertionError("Must never load a block"); }
    }

    public record Cache(int amount, int limit, ItemStack item) {
        public int getAmount() { return amount; }
        public int getLimit() { return limit; }
        public ItemStack getItemStack() { return item; }
    }

    @Test
    void readsCoordinatesWithoutResolvingBlocksOrChunks() {
        var world = mock(World.class);
        var result = IE2StorageInspection.locationOf(new Position(world));
        assertSame(world, result.getWorld());
        assertEquals(-19, result.getBlockX());
        assertEquals(61, result.getBlockY());
        assertEquals(78, result.getBlockZ());
        verifyNoInteractions(world);
        var detached = IE2StorageInspection.locationOf(result);
        detached.setZ(0);
        assertEquals(78, result.getBlockZ());
        assertThrows(IllegalStateException.class, () -> IE2StorageInspection.locationOf(new Object()));
    }

    @Test
    void rejectsUnreadableOrInvalidBalancesWithoutUsingBuffersAsIdentity() throws Exception {
        var adapter = new InfinityExpansion2Integration(mock(Plugin.class));
        assertNull(adapter.doctorTemplate(new Cache(0, 64, null)));
        for (Object cache : new Object[] {new Object(), new Cache(-1, 64, null), new Cache(0, 0, null),
            new Cache(65, 64, null), new Cache(1, 64, null)}) {
            assertThrows(ReflectiveOperationException.class, () -> adapter.doctorTemplate(cache));
        }
    }

    @Test
    void storedBalanceAndPhysicalQuantitiesStaySeparate() throws Exception {
        var adapter = new InfinityExpansion2Integration(mock(Plugin.class));
        var stack = mock(ItemStack.class);
        when(stack.getType()).thenReturn(Material.DIAMOND);
        when(stack.getAmount()).thenReturn(1);
        when(stack.serializeAsBytes()).thenReturn(new byte[] {41}, new byte[] {42});
        var template = adapter.doctorTemplate(new Cache(Integer.MAX_VALUE, Integer.MAX_VALUE, stack));
        assertEquals(Integer.MAX_VALUE, template.amount());
        assertEquals(Source.CACHE, template.source());
        var samples = new ArrayList<IE2StorageInspection.Sample>();
        IE2StorageInspection.addBuffer(samples, Source.INPUT, null);
        when(stack.getAmount()).thenReturn(64);
        IE2StorageInspection.addBuffer(samples, Source.OUTPUT, stack);
        assertEquals(1, samples.size());
        assertEquals(64, samples.getFirst().amount());
        assertArrayEquals(new byte[] {41}, template.bytes());
        assertArrayEquals(new byte[] {42}, samples.getFirst().bytes());
        when(stack.getAmount()).thenReturn(0);
        assertThrows(IllegalStateException.class, () -> IE2StorageInspection.addBuffer(samples, Source.INPUT, stack));
        verify(stack, never()).setAmount(anyInt());
        verify(stack, never()).clone();
    }
}

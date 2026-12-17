package io.github.sefiraat.networks.diagnostics;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import static io.github.sefiraat.networks.diagnostics.StorageItemScan.Difference;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StorageItemScanTest {
    private final ItemStack stored = mock(ItemStack.class);
    private final ItemStack fresh = mock(ItemStack.class);

    StorageItemScanTest() {
        when(stored.getType()).thenReturn(Material.IRON_INGOT);
        when(fresh.getType()).thenReturn(Material.IRON_INGOT);
        when(stored.getAmount()).thenReturn(17);
        when(stored.serializeAsBytes()).thenReturn(new byte[]{1});
        when(fresh.serializeAsBytes()).thenReturn(new byte[]{1});
        when(stored.isSimilar(fresh)).thenReturn(true);
        when(fresh.isSimilar(stored)).thenReturn(true);
    }

    @Test void quantityComparisonOnlyAdjustsTheDetachedReference() {
        assertEquals(Difference.MATCH, StorageItemScan.compare(stored, fresh));
        verify(fresh).setAmount(17);
        verify(stored, never()).setAmount(anyInt());
    }

    @Test void differentPrivateBytesAreNotPresentationOnly() {
        when(fresh.serializeAsBytes()).thenReturn(new byte[]{2});
        assertEquals(Difference.OTHER, StorageItemScan.compare(stored, fresh));
    }

    @Test void asymmetricSimilarityDoesNotCountAsCurrent() {
        when(fresh.isSimilar(stored)).thenReturn(false);
        assertEquals(Difference.OTHER, StorageItemScan.compare(stored, fresh));
    }

    @Test void aliasOrMaterialChangeCannotBeNormalized() {
        assertEquals(Difference.OTHER, StorageItemScan.compare(stored, stored));
        when(fresh.getType()).thenReturn(Material.GOLD_INGOT);
        assertEquals(Difference.OTHER, StorageItemScan.compare(stored, fresh));
        verify(stored, never()).setAmount(anyInt());
        verify(fresh, never()).setAmount(anyInt());
    }
}

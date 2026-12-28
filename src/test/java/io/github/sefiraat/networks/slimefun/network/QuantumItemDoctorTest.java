package io.github.sefiraat.networks.slimefun.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.mockito.Mockito.*;

import java.util.concurrent.CompletableFuture;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class QuantumItemDoctorTest {
    @Test
    void zeroReserveIsNotEvidenceOfEmptyOutput() {
        assertTrue(QuantumItemDoctor.reserveIssue(0).contains("physical outputs"));
        assertTrue(QuantumItemDoctor.reserveIssue(-1).contains("Invalid reserve"));
    }

    @Test
    void modelPreviewCannotStrandACompatibleOutput() {
        var old = mock(ItemStack.class);
        var next = mock(ItemStack.class);
        var output = mock(ItemStack.class);
        when(output.getType()).thenReturn(org.bukkit.Material.IRON_BLOCK);
        assertTrue(QuantumItemDoctor.preservesOutput(old, next, null));
        when(old.isSimilar(output)).thenReturn(true);
        assertFalse(QuantumItemDoctor.preservesOutput(old, next, output));
        when(next.isSimilar(output)).thenReturn(true);
        assertFalse(QuantumItemDoctor.preservesOutput(old, next, output));
        when(output.isSimilar(next)).thenReturn(true);
        assertTrue(QuantumItemDoctor.preservesOutput(old, next, output));
        verify(output, never()).setAmount(anyInt());
    }

    public static class Baseline {
        public boolean canRepairQuantumModel(com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData data, ItemStack display) {
            return display != null;
        }
    }

    @Test
    void honorsAvailablePreflightAndKeepsOldCoreContract() {
        var proposal = mock(ItemStack.class);
        QuantumItemDoctor.requireSettledModel(new Object(), null, proposal);
        QuantumItemDoctor.requireSettledModel(new Baseline(), null, proposal);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
            () -> QuantumItemDoctor.requireSettledModel(new Baseline(), null, null));
    }

    @Test void bulkLoreIsExplicitAndDoesNotShadowWorldNames() {
        assertEquals(QuantumItemDoctor.BulkMode.MODEL,
            QuantumItemDoctor.bulkMode(new String[]{"doctor", "quantum", "bulk", "lore"}));
        assertEquals(QuantumItemDoctor.BulkMode.LORE,
            QuantumItemDoctor.bulkMode(new String[]{"doctor", "quantum", "BULK-LORE"}));
        assertEquals(QuantumItemDoctor.BulkMode.LORE,
            QuantumItemDoctor.bulkMode(new String[]{"doctor", "quantum", "bulk-lore", "world"}));
        assertNull(QuantumItemDoctor.bulkMode(new String[]{"doctor", "quantum", "bulk-lore", "world", "extra"}));
        assertNull(QuantumItemDoctor.bulkMode(new String[]{"doctor", "quantum", "confirm", "token"}));
    }

    @Test void nextStoreNeverReceivesPreviousReadEvenAfterASkip() {
        var receipt = new CompletableFuture<byte[][]>();
        var read = new QuantumItemDoctor.SlotRead(0, receipt);
        assertSame(receipt, read.forEntry(0));
        assertNull(read.forEntry(1));
        receipt.complete(new byte[][]{{1}, {2}});
        assertNull(read.forEntry(1));
        assertNull(new QuantumItemDoctor.SlotRead(1, CompletableFuture.failedFuture(
            new IllegalStateException())).forEntry(2));
    }

    @Test void loreRequiresAnExactStackablePhysicalWitness() {
        ItemStack old = mock(ItemStack.class);
        ItemStack fresh = mock(ItemStack.class);
        ItemStack recipe = mock(ItemStack.class);
        ItemStack output = mock(ItemStack.class);
        ItemStack unit = mock(ItemStack.class);
        byte[] reference = {1, 9};
        when(old.getType()).thenReturn(Material.DIAMOND);
        when(fresh.getType()).thenReturn(Material.DIAMOND);
        when(fresh.isSimilar(recipe)).thenReturn(true);
        when(recipe.isSimilar(fresh)).thenReturn(true);
        when(fresh.isSimilar(output)).thenReturn(true);
        when(output.isSimilar(fresh)).thenReturn(true);
        when(output.asOne()).thenReturn(unit);
        when(unit.serializeAsBytes()).thenReturn(reference.clone());
        when(output.getMaxStackSize()).thenReturn(64);
        when(output.getAmount()).thenReturn(64);
        assertTrue(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, output, reference));
        assertFalse(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, null, reference));
        assertFalse(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, output, new byte[]{1, 8}));
        when(output.getAmount()).thenReturn(0, 65);
        assertFalse(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, output, reference));
        assertFalse(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, output, reference));
        when(output.getAmount()).thenReturn(1);
        when(output.getMaxStackSize()).thenReturn(1);
        assertFalse(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, output, reference));
        when(output.getMaxStackSize()).thenReturn(64);
        when(output.isSimilar(fresh)).thenReturn(false);
        assertFalse(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, output, reference));
        when(output.isSimilar(fresh)).thenReturn(true);
        when(old.isSimilar(fresh)).thenReturn(true);
        assertFalse(QuantumItemDoctor.verifiedOutput(old, fresh, recipe, output, reference));
        verify(output, never()).setAmount(anyInt());
    }

    @Test void onlyPositiveExactlyRepresentableModelIdsAreAccepted() {
        assertTrue(QuantumItemDoctor.validTarget(2200308F));
        assertTrue(QuantumItemDoctor.validTarget(1F));
        for (float value : new float[]{0F, -0F, -1F, 1.5F, Float.NaN, Float.POSITIVE_INFINITY, 16777218F}) {
            assertFalse(QuantumItemDoctor.validTarget(value));
        }
    }
}

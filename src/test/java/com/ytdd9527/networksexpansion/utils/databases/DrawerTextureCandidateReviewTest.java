package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.SQLException;
import java.util.List;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Tests the rejection logic, not native serialization or the Bukkit matcher. */
class DrawerTextureCandidateReviewTest {
    @Test void encodingMustNotMoveTheApprovedMetadataBaseline() throws Exception {
        ItemStack candidate = mock(ItemStack.class);
        byte[] nativeBytes = {1, 2};
        when(candidate.serializeAsBytes()).thenReturn(nativeBytes);
        try (var codec = mockStatic(DataSource.class)) {
            codec.when(() -> DataSource.getBase64String(candidate)).thenReturn("unchanged");
            assertEquals("unchanged", DrawerTextureCandidateReview.encodeCandidate(candidate));
            codec.when(() -> DataSource.getBase64String(candidate)).thenAnswer(call -> {
                nativeBytes[1] = 3;
                return "changed";
            });
            assertThrows(SQLException.class, () -> DrawerTextureCandidateReview.encodeCandidate(candidate));
        }
    }

    private static final class Fixture {
        final ItemStack before = mock(ItemStack.class);
        final ItemStack after = mock(ItemStack.class);
        final ItemStack restored = mock(ItemStack.class);
        final ItemMeta oldMeta = mock(ItemMeta.class);
        final ItemMeta newMeta = mock(ItemMeta.class);
        final CustomModelDataComponent oldModel = mock(CustomModelDataComponent.class);
        final CustomModelDataComponent newModel = mock(CustomModelDataComponent.class);

        Fixture() {
            when(before.getType()).thenReturn(Material.IRON_INGOT);
            when(after.getType()).thenReturn(Material.IRON_INGOT);
            when(before.getAmount()).thenReturn(17);
            when(after.getAmount()).thenReturn(17);
            when(before.hasItemMeta()).thenReturn(true);
            when(after.hasItemMeta()).thenReturn(true);
            when(before.getItemMeta()).thenReturn(oldMeta);
            when(after.getItemMeta()).thenReturn(newMeta);
            when(oldMeta.hasCustomModelDataComponent()).thenReturn(true);
            when(oldMeta.getCustomModelDataComponent()).thenReturn(oldModel);
            when(newMeta.getCustomModelDataComponent()).thenReturn(newModel);
            when(oldModel.getFloats()).thenReturn(List.of(0F, 7F));
            when(newModel.getFloats()).thenReturn(List.of(2200080F, 7F));
            when(oldModel.getFlags()).thenReturn(List.of(true));
            when(newModel.getFlags()).thenReturn(List.of(true));
            when(oldModel.getStrings()).thenReturn(List.of("variant"));
            when(newModel.getStrings()).thenReturn(List.of("variant"));
            when(oldModel.getColors()).thenReturn(List.of(Color.fromRGB(0x123456)));
            when(newModel.getColors()).thenReturn(List.of(Color.fromRGB(0x123456)));
            when(after.clone()).thenReturn(restored);
            when(restored.setItemMeta(newMeta)).thenReturn(true);
            when(before.serializeAsBytes()).thenReturn(new byte[]{1, 2, 3});
            when(restored.serializeAsBytes()).thenReturn(new byte[]{1, 2, 3});
        }

        boolean accepted() { return DrawerTextureCandidateReview.sameExceptFirstModel(before, after); }

        boolean presentationAccepted() { return DrawerTextureCandidateReview.sameExceptPresentation(before, after); }

        void detachedCopy() {
            when(after.serializeAsBytes()).thenReturn(new byte[]{4, 5, 6});
            when(restored.serializeAsBytes()).thenReturn(new byte[]{4, 5, 6}).thenReturn(new byte[]{1, 2, 3});
        }
    }

    @Test void classifiedTextOnlyIsAcceptedOnlyOnTheScopedPath() {
        var f = new Fixture();
        f.detachedCopy();
        when(f.newModel.getFloats()).thenReturn(List.of(0F, 7F));
        assertFalse(f.accepted());
        assertTrue(f.presentationAccepted());
        verify(f.restored).copyDataFrom(same(f.before), any());
    }

    @Test void classifiedTextAndFirstModelStillRequireExactRevertedNativeBytes() {
        var f = new Fixture();
        f.detachedCopy();
        assertTrue(f.presentationAccepted());
        verify(f.restored).copyDataFrom(same(f.before), any());
        when(f.restored.serializeAsBytes()).thenReturn(new byte[]{4, 5, 6}).thenReturn(new byte[]{1, 2, 9});
        assertFalse(f.presentationAccepted());
    }

    @Test void scopedUpdatesRejectOtherModelLanesEvenIfRestoringTheWholeModelWouldHideThem() {
        var f = new Fixture();
        f.detachedCopy();
        when(f.newModel.getFloats()).thenReturn(List.of(2200080F, 8F));
        assertFalse(f.presentationAccepted());
        when(f.newModel.getFloats()).thenReturn(List.of(Float.NaN, 7F));
        assertFalse(f.presentationAccepted());
        when(f.newModel.getFloats()).thenReturn(List.of(2200080F, 7F));
        when(f.newModel.getFlags()).thenReturn(List.of(false));
        assertFalse(f.presentationAccepted());
        when(f.newModel.getFlags()).thenReturn(List.of(true));
        when(f.newModel.getStrings()).thenReturn(List.of("private"));
        assertFalse(f.presentationAccepted());
        when(f.newModel.getStrings()).thenReturn(List.of("variant"));
        when(f.newModel.getColors()).thenReturn(List.of(Color.fromRGB(0x654321)));
        assertFalse(f.presentationAccepted());
    }

    @Test void scopedUpdatesRejectAliasNoOpCloneDriftAndChangedIdentity() {
        var f = new Fixture();
        f.detachedCopy();
        when(f.after.getType()).thenReturn(Material.GOLD_INGOT);
        assertFalse(f.presentationAccepted());
        when(f.after.getType()).thenReturn(Material.IRON_INGOT);
        when(f.after.getAmount()).thenReturn(16);
        assertFalse(f.presentationAccepted());
        when(f.after.getAmount()).thenReturn(17);
        when(f.restored.serializeAsBytes()).thenReturn(new byte[]{4, 5, 7});
        assertFalse(f.presentationAccepted());
        when(f.after.clone()).thenReturn(f.after);
        assertFalse(f.presentationAccepted());
        when(f.after.clone()).thenReturn(f.before);
        assertFalse(f.presentationAccepted());
        when(f.after.clone()).thenReturn(f.restored);
        when(f.after.serializeAsBytes()).thenReturn(new byte[]{1, 2, 3});
        assertFalse(f.presentationAccepted());
    }

    @Test void numericProofMustNotWriteThroughAnAliasedClone() {
        var f = new Fixture();
        when(f.after.serializeAsBytes()).thenReturn(new byte[]{4, 5, 6});
        when(f.after.clone()).thenReturn(f.before);
        when(f.before.setItemMeta(f.newMeta)).thenReturn(true);
        assertFalse(f.accepted());
        verify(f.before, never()).setItemMeta(any());
        when(f.after.clone()).thenReturn(f.after);
        assertFalse(f.accepted());
        verify(f.after, never()).setItemMeta(any());
    }

    @Test void numericProofRejectsLossyCopyEvenIfReversionWouldMatch() {
        var f = new Fixture();
        when(f.after.serializeAsBytes()).thenReturn(new byte[]{4, 5, 6});
        assertFalse(f.accepted());
    }

    @Test void numericProofRejectsCandidateChangedDuringRestoration() {
        var f = new Fixture();
        f.detachedCopy();
        when(f.after.serializeAsBytes()).thenReturn(new byte[]{4, 5, 6}).thenReturn(new byte[]{4, 5, 9});
        assertFalse(f.accepted());
    }

    @Test void bothProofsRejectMissingCopiesAndChangedSourceBytes() {
        var f = new Fixture();
        f.detachedCopy();
        when(f.after.clone()).thenReturn(null);
        assertFalse(f.accepted());
        assertFalse(f.presentationAccepted());
        when(f.after.clone()).thenReturn(f.restored);
        when(f.before.serializeAsBytes()).thenReturn(new byte[]{1, 2, 3}).thenReturn(new byte[]{1, 2, 9});
        assertFalse(f.accepted());
        f.detachedCopy();
        when(f.before.serializeAsBytes()).thenReturn(new byte[]{1, 2, 3}).thenReturn(new byte[]{1, 2, 9});
        assertFalse(f.presentationAccepted());
    }

    @Test void checksFullRevertedBytesAndOriginalComponent() {
        var f = new Fixture();
        f.detachedCopy();
        assertTrue(f.accepted());
        verify(f.newMeta).setCustomModelDataComponent(f.oldModel);
        when(f.restored.serializeAsBytes()).thenReturn(new byte[]{4, 5, 6}).thenReturn(new byte[]{1, 2, 4});
        assertFalse(f.accepted());
    }

    @Test void absentComponentMustBeRestoredAsAbsent() {
        var f = new Fixture();
        f.detachedCopy();
        when(f.oldMeta.hasCustomModelDataComponent()).thenReturn(false);
        when(f.oldModel.getFloats()).thenReturn(List.of());
        when(f.newModel.getFloats()).thenReturn(List.of(2200080F));
        when(f.oldModel.getFlags()).thenReturn(List.of());
        when(f.newModel.getFlags()).thenReturn(List.of());
        when(f.oldModel.getStrings()).thenReturn(List.of());
        when(f.newModel.getStrings()).thenReturn(List.of());
        when(f.oldModel.getColors()).thenReturn(List.of());
        when(f.newModel.getColors()).thenReturn(List.of());
        assertTrue(f.accepted());
        verify(f.newMeta).setCustomModelDataComponent(null);
    }

    @Test void rejectsChangedAmountMaterialAndMetadataPublicationFailure() {
        var f = new Fixture();
        f.detachedCopy();
        when(f.after.getAmount()).thenReturn(16);
        assertFalse(f.accepted());
        when(f.after.getAmount()).thenReturn(17);
        when(f.after.getType()).thenReturn(Material.GOLD_INGOT);
        assertFalse(f.accepted());
        when(f.after.getType()).thenReturn(Material.IRON_INGOT);
        when(f.restored.setItemMeta(f.newMeta)).thenReturn(false);
        assertFalse(f.accepted());
    }

    @Test void rejectsInvalidOrUnchangedModelAndOtherComponentLanes() {
        var f = new Fixture();
        for (var floats : List.of(List.<Float>of(), List.of(Float.NaN, 7F), List.of(0F, 7F),
                List.of(2200080F, 8F), List.of(2200080F))) {
            when(f.newModel.getFloats()).thenReturn(floats);
            assertFalse(f.accepted());
        }
        when(f.newModel.getFloats()).thenReturn(List.of(2200080F, 7F));
        when(f.newModel.getFlags()).thenReturn(List.of(false));
        assertFalse(f.accepted());
        when(f.newModel.getFlags()).thenReturn(List.of(true));
        when(f.newModel.getStrings()).thenReturn(List.of("foreign"));
        assertFalse(f.accepted());
        when(f.newModel.getStrings()).thenReturn(List.of("variant"));
        when(f.newModel.getColors()).thenReturn(List.of(Color.fromRGB(0x654321)));
        assertFalse(f.accepted());
    }
}

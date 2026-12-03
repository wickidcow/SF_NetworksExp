package io.github.sefiraat.networks.compatibility;

import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import io.papermc.paper.registry.set.RegistryKeySet;
import io.papermc.paper.registry.tag.Tag;
import org.bukkit.Color;
import org.bukkit.damage.DamageType;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.tag.DamageTypeTags;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ItemMetadataCompatibilityTest {
    public interface ModernMeta extends ItemMeta {
        RegistryKeySet<DamageType> getDamageResistantTypes();
    }

    public interface InvalidModernMeta extends ItemMeta {
        String getDamageResistantTypes();
    }

    @BeforeEach
    void initializeServer() {
        MockBukkit.mock();
    }

    @AfterEach
    void closeServer() {
        MockBukkit.unmock();
    }

    @Test
    void modernNamedFireUsesTheNewReaderWithoutCallingTheLegacyReader() {
        ModernMeta meta = modern(namedFire());
        when(meta.getDamageResistant()).thenThrow(new AssertionError("Legacy reader must not run"));
        assertTrue(ItemMetadataCompatibility.damageAccess(ModernMeta.class).isNamedFireResistant(meta));
        verify(meta, never()).getDamageResistant();
    }

    @Test
    void modernDirectSetNeverBecomesNamedFireEvenWithMatchingMembers() {
        RegistryKeySet<DamageType> direct = mockKeySet();
        // Membership is deliberately unreadable: classification depends on
        // named-tag identity, never expanding/comparing member collections.
        when(direct.values()).thenThrow(new AssertionError("Must not expand direct members"));
        assertFalse(ItemMetadataCompatibility.damageAccess(ModernMeta.class).isNamedFireResistant(modern(direct)));
        verify(direct, never()).values();
    }

    @Test
    void aDifferentModernNamedTagRemainsDifferent() {
        Tag<DamageType> tag = namedFire();
        when(tag.tagKey()).thenReturn(DamageTypeTagKeys.IS_EXPLOSION);
        assertFalse(ItemMetadataCompatibility.damageAccess(ModernMeta.class).isNamedFireResistant(modern(tag)));
    }

    @Test
    void absentModernResistanceNeverReadsAnUndefinedValue() {
        ModernMeta meta = mock(ModernMeta.class);
        when(meta.getDamageResistantTypes()).thenThrow(new AssertionError("Absent resistance read"));
        assertFalse(ItemMetadataCompatibility.damageAccess(ModernMeta.class).isNamedFireResistant(meta));
        verify(meta, never()).getDamageResistantTypes();
        verify(meta, never()).getDamageResistant();
    }

    @Test
    void modernNullValueRemainsNotFire() {
        assertFalse(ItemMetadataCompatibility.damageAccess(ModernMeta.class).isNamedFireResistant(modern(null)));
    }

    @Test
    void modernInvocationFailurePropagatesWithoutReadingLegacyOrInventingAbsence() {
        ModernMeta meta = modern(null);
        IllegalStateException failure = new IllegalStateException("Unreadable saved keyset");
        when(meta.getDamageResistantTypes()).thenThrow(failure);
        when(meta.getDamageResistant()).thenReturn(DamageTypeTags.IS_FIRE);
        assertSame(failure, assertThrows(IllegalStateException.class,
            () -> ItemMetadataCompatibility.damageAccess(ModernMeta.class).isNamedFireResistant(meta)));
        verify(meta, never()).getDamageResistant();
    }

    @Test
    void unrecognizedModernReturnTypeDoesNotFallBackToLegacy() {
        assertThrows(IllegalStateException.class, () -> ItemMetadataCompatibility.damageAccess(InvalidModernMeta.class));
    }

    @Test
    void baselineColorSetterStillUsesTheRealPublicWriter() {
        MapMeta meta = mock(MapMeta.class);
        ItemMetadataCompatibility.setMapColor(meta, Color.GREEN);
        verify(meta).setColor(Color.GREEN);
        verifyNoMoreInteractions(meta);
    }

    @Test
    void baselineColorWriterFailureIsNotSilentlyDropped() {
        MapMeta meta = mock(MapMeta.class);
        IllegalStateException failure = new IllegalStateException("Historical tint cannot be written");
        doThrow(failure).when(meta).setColor(Color.GREEN);
        assertSame(failure, assertThrows(IllegalStateException.class,
            () -> ItemMetadataCompatibility.setMapColor(meta, Color.GREEN)));
    }

    private static ModernMeta modern(RegistryKeySet<DamageType> resistance) {
        ModernMeta meta = mock(ModernMeta.class);
        when(meta.hasDamageResistant()).thenReturn(true);
        when(meta.getDamageResistantTypes()).thenReturn(resistance);
        return meta;
    }

    @SuppressWarnings("unchecked")
    private static Tag<DamageType> namedFire() {
        Tag<DamageType> tag = mock(Tag.class);
        when(tag.tagKey()).thenReturn(DamageTypeTagKeys.IS_FIRE);
        return tag;
    }

    @SuppressWarnings("unchecked")
    private static RegistryKeySet<DamageType> mockKeySet() {
        return mock(RegistryKeySet.class);
    }
}

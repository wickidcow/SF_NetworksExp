package io.github.sefiraat.networks.utils.datatypes;

import com.jeff_media.morepersistentdatatypes.DataType;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PortableQuantumTextureRefreshTest {
    private static final NamespacedKey CURRENT = new NamespacedKey("networks", "quantum_storage");
    private static final NamespacedKey LEGACY = new NamespacedKey("networks-changed", "quantum_storage");
    private static final NamespacedKey ITEM = new NamespacedKey("networks", "item");
    private static final NamespacedKey OLD_ITEM = new NamespacedKey("networks-changed", "item");
    private static final NamespacedKey AMOUNT = new NamespacedKey("networks-changed", "amount");
    private static final NamespacedKey LIMIT = new NamespacedKey("networks-changed", "max_amount");
    private static final NamespacedKey VOID = new NamespacedKey("networks-changed", "void");
    private static final NamespacedKey EXTRA = new NamespacedKey("historical-addon", "extra");
    private static final List<NamespacedKey> OWNERS = List.of(CURRENT, CURRENT, LEGACY);
    private static final List<NamespacedKey> ITEMS = List.of(ITEM, OLD_ITEM);

    @BeforeEach void setup() { MockBukkit.mock(); }
    @AfterEach void cleanup() { MockBukkit.unmock(); }

    // MockBukkit 4.110 copies/serializes only the old integer model field,
    // not the modern component. The positive real ITEM_STACK codec/repair
    // case belongs to QuantumRestartProbe on native Paper/Purpur. Retain
    // actual mock PDC alias/typed-ledger no-op coverage here.
    @Test void noOpPreservesLegacyAliasesAndMixedNumericWidths() {
        var outer = portable();
        var before = outer.clone();
        var result = PortableQuantumTextureRefresh.prepare(outer, OWNERS, ITEMS, item -> item);
        assertEquals(PortableQuantumTextureRefresh.Status.NO_CHANGE, result.status());
        assertNull(result.candidate());
        assertEquals(before, outer);
        var root = outer.getItemMeta().getPersistentDataContainer();
        assertFalse(root.has(CURRENT));
        assertEquals("outer-owner", root.get(EXTRA, PersistentDataType.STRING));
        var payload = root.get(LEGACY, PersistentDataType.TAG_CONTAINER);
        assertNotNull(payload);
        assertFalse(payload.has(ITEM));
        assertEquals(17, payload.get(AMOUNT, PersistentDataType.INTEGER));
        assertEquals(9_000_000_009L, payload.get(LIMIT, PersistentDataType.LONG));
        assertEquals((byte) 1, payload.get(VOID, PersistentDataType.BYTE));
        assertArrayEquals(new int[]{7, 9, 0}, payload.get(EXTRA, PersistentDataType.INTEGER_ARRAY));
        assertNotNull(payload.get(OLD_ITEM, DataType.ITEM_STACK));
    }

    @Test void modelComparisonDoesNotTrustLegacyEquality() {
        ItemMeta first = modelMeta(List.of(2305143F, 19.25F), List.of(true), List.of("variant"), List.of(Color.RED));
        ItemMeta equal = modelMeta(List.of(2305143F, 19.25F), List.of(true), List.of("variant"), List.of(Color.RED));
        assertTrue(PortableQuantumTextureRefresh.sameModelState(first, equal));
        assertFalse(PortableQuantumTextureRefresh.sameModelState(first,
            modelMeta(List.of(2302210F, 19.25F), List.of(true), List.of("variant"), List.of(Color.RED))));
        assertFalse(PortableQuantumTextureRefresh.sameModelState(first,
            modelMeta(List.of(2305143F, 18.25F), List.of(true), List.of("variant"), List.of(Color.RED))));
        assertFalse(PortableQuantumTextureRefresh.sameModelState(first,
            modelMeta(List.of(2305143F, 19.25F), List.of(false), List.of("variant"), List.of(Color.RED))));
        assertFalse(PortableQuantumTextureRefresh.sameModelState(first,
            modelMeta(List.of(2305143F, 19.25F), List.of(true), List.of("other"), List.of(Color.RED))));
        assertFalse(PortableQuantumTextureRefresh.sameModelState(first,
            modelMeta(List.of(2305143F, 19.25F), List.of(true), List.of("variant"), List.of(Color.BLUE))));
        ItemMeta absent = mock(ItemMeta.class);
        assertFalse(PortableQuantumTextureRefresh.sameModelState(first, absent));
        assertTrue(PortableQuantumTextureRefresh.sameModelState(absent, mock(ItemMeta.class)));
        assertFalse(PortableQuantumTextureRefresh.sameModelState(first, null));
    }

    private static ItemMeta modelMeta(List<Float> floats, List<Boolean> flags, List<String> strings,
                                      List<Color> colors) {
        ItemMeta meta = mock(ItemMeta.class);
        CustomModelDataComponent component = mock(CustomModelDataComponent.class);
        when(meta.hasCustomModelDataComponent()).thenReturn(true);
        when(meta.getCustomModelDataComponent()).thenReturn(component);
        when(component.getFloats()).thenReturn(floats);
        when(component.getFlags()).thenReturn(flags);
        when(component.getStrings()).thenReturn(strings);
        when(component.getColors()).thenReturn(colors);
        return meta;
    }

    @Test void refuseCompetingOwnerAliasesEvenIfOneIsWrongTyped() {
        var outer = portable();
        outer.editMeta(meta -> meta.getPersistentDataContainer().set(CURRENT, PersistentDataType.STRING, "bad"));
        var before = outer.clone();
        assertEquals(PortableQuantumTextureRefresh.Status.DEFERRED,
            PortableQuantumTextureRefresh.prepare(outer, OWNERS, ITEMS, item -> fail("ambiguous owner")).status());
        assertEquals(before, outer);
    }

    @Test void refuseCompetingTemplateAliasesAndUnknownEncoding() {
        var outer = portable();
        editPayload(outer, payload -> payload.set(ITEM, DataType.ITEM_STACK, token(2305143F)));
        assertEquals(PortableQuantumTextureRefresh.Status.DEFERRED,
            PortableQuantumTextureRefresh.prepare(outer, OWNERS, ITEMS, item -> fail("ambiguous template")).status());
        var wrong = portable();
        editPayload(wrong, payload -> payload.set(OLD_ITEM, PersistentDataType.STRING, "bad"));
        assertEquals(PortableQuantumTextureRefresh.Status.DEFERRED,
            PortableQuantumTextureRefresh.prepare(wrong, OWNERS, ITEMS, item -> fail("unreadable template")).status());
    }

    @Test void refusalAndForeignMetadataDoNotChangeOriginal() {
        var outer = portable();
        var before = outer.clone();
        assertEquals(PortableQuantumTextureRefresh.Status.DEFERRED,
            PortableQuantumTextureRefresh.prepare(outer, OWNERS, ITEMS, item -> null).status());
        assertEquals(PortableQuantumTextureRefresh.Status.DEFERRED,
            PortableQuantumTextureRefresh.prepare(outer, OWNERS, ITEMS, item -> {
                setModel(item, 2302210F);
                item.setAmount(2);
                return item;
            }).status());
        assertEquals(PortableQuantumTextureRefresh.Status.DEFERRED,
            PortableQuantumTextureRefresh.prepare(outer, OWNERS, ITEMS, item -> {
                setModel(item, 2302210F);
                item.editMeta(meta -> meta.getPersistentDataContainer().set(EXTRA, PersistentDataType.LONG, 1L));
                return item;
            }).status());
        assertEquals(before, outer);
    }

    @Test void ordinaryStacksAreNotClaimed() {
        assertEquals(PortableQuantumTextureRefresh.Status.NOT_APPLICABLE,
            PortableQuantumTextureRefresh.prepare(token(2305143F), OWNERS, ITEMS,
                item -> fail("not a portable owner")).status());
    }

    private static ItemStack portable() {
        var outer = new ItemStack(Material.CHEST);
        outer.editMeta(meta -> {
            var root = meta.getPersistentDataContainer();
            var payload = root.getAdapterContext().newPersistentDataContainer();
            payload.set(OLD_ITEM, DataType.ITEM_STACK, token(2305143F));
            payload.set(AMOUNT, PersistentDataType.INTEGER, 17);
            payload.set(LIMIT, PersistentDataType.LONG, 9_000_000_009L);
            payload.set(VOID, PersistentDataType.BYTE, (byte) 1);
            payload.set(EXTRA, PersistentDataType.INTEGER_ARRAY, new int[]{7, 9, 0});
            root.set(LEGACY, PersistentDataType.TAG_CONTAINER, payload);
            root.set(EXTRA, PersistentDataType.STRING, "outer-owner");
        });
        return outer;
    }

    private static void editPayload(ItemStack outer, java.util.function.Consumer<PersistentDataContainer> edit) {
        outer.editMeta(meta -> {
            var root = meta.getPersistentDataContainer();
            var payload = root.get(LEGACY, PersistentDataType.TAG_CONTAINER);
            edit.accept(payload);
            root.set(LEGACY, PersistentDataType.TAG_CONTAINER, payload);
        });
    }

    private static ItemStack token(float model) {
        var token = new ItemStack(Material.DIAMOND_SWORD);
        token.editMeta(meta -> meta.getPersistentDataContainer().set(EXTRA, PersistentDataType.STRING, "inner-owner"));
        return setModel(token, model);
    }

    private static ItemStack setModel(ItemStack item, float first) {
        item.editMeta(meta -> {
            var model = meta.getCustomModelDataComponent();
            model.setFloats(List.of(first, 19.25F));
            model.setStrings(List.of("historical-tail"));
            meta.setCustomModelDataComponent(model);
        });
        return item;
    }
}

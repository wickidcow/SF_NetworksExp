package io.github.sefiraat.networks.utils.datatypes;

import com.jeff_media.morepersistentdatatypes.DataType;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.sefiraat.networks.utils.Keys;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Detached preparation for a registered portable Quantum Storage owner.
 * This does not authorize a model, publish an inventory write, or convert the
 * existing payload into a newly serialized QuantumCache. The caller must own
 * and journal the entire outer stack and compare its exact live before-image.
 */
public final class PortableQuantumTextureRefresh {
    enum Status { NOT_APPLICABLE, NO_CHANGE, DEFERRED, READY }

    record Result(Status status, @Nullable ItemStack candidate) {}

    private PortableQuantumTextureRefresh() {}

    /**
     * Optional Legacy bridge. The caller supplies a detached, registered owner and a
     * single-template numeric policy. Null means preserve the complete owner.
     * Returning the input means the stored template is already current.
     */
    public static @Nullable ItemStack prepareForDoctor(ItemStack outer, UnaryOperator<ItemStack> authorize) {
        try {
            Networks plugin = Networks.getInstance();
            if (plugin == null || !plugin.isEnabled() || Networks.isDrawerMaintenanceOnly()
                    || outer == null || outer.getAmount() != 1
                    || !(SlimefunItem.getByItem(outer) instanceof NetworkQuantumStorage storage)
                    || storage.getAddon() != plugin || storage.isDisabled()
                    || storage.getItem().getType() != outer.getType()) return null;

            var keys = List.of(Keys.QUANTUM_STORAGE_INSTANCE, Keys.QUANTUM_STORAGE_INSTANCE2,
                Keys.QUANTUM_STORAGE_INSTANCE3);
            var root = outer.getItemMeta().getPersistentDataContainer();
            var owners = present(root, keys);
            if (owners.size() != 1 || hasMoverData(root)) return null;
            var payload = root.get(owners.getFirst(), PersistentDataType.TAG_CONTAINER);
            if (payload == null || hasMoverData(payload) || !validLedger(payload)) return null;

            Result result = prepare(outer, keys, List.of(Keys.ITEM, Keys.ITEM2, Keys.ITEM3), item -> {
                var meta = item.getItemMeta();
                if (item.getAmount() != 1 || meta == null || hasMoverData(meta.getPersistentDataContainer())
                        || !present(meta.getPersistentDataContainer(), keys).isEmpty()) return null;
                return authorize.apply(item);
            });
            if (plugin != Networks.getInstance() || !plugin.isEnabled() || Networks.isDrawerMaintenanceOnly()) return null;
            return result.status() == Status.NO_CHANGE ? outer : result.candidate();
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static boolean hasMoverData(PersistentDataContainer data) {
        // An interrupted transfer may leave only its receipt or direction key.
        return data.getKeys().stream().anyMatch(key -> key.getKey().startsWith("item_mover_"));
    }

    private static boolean validLedger(PersistentDataContainer data) {
        var amount = present(data, List.of(Keys.AMOUNT, Keys.AMOUNT2, Keys.AMOUNT3));
        var limit = present(data, List.of(Keys.MAX_AMOUNT, Keys.MAX_AMOUNT2, Keys.MAX_AMOUNT3));
        var flags = present(data, List.of(Keys.VOID, Keys.VOID2, Keys.VOID3));
        if (amount.size() != 1 || limit.size() != 1 || flags.size() > 1) return false;
        long count = ledgerValue(data, amount.getFirst());
        long capacity = ledgerValue(data, limit.getFirst());
        return count > 0 && count <= capacity && capacity <= NetworkQuantumStorage.MAX_AMOUNT
                && count == Keys.getAmountLong(data)
                && capacity == Keys.getMaxAmount(data)
                && (flags.isEmpty() || validFlag(data, flags.getFirst()))
                && validFlag(data, Keys.SUPPORTS_CUSTOM_MAX_AMOUNT);
    }

    private static long ledgerValue(PersistentDataContainer data, NamespacedKey key) {
        if (data.has(key, PersistentDataType.LONG)) return data.get(key, PersistentDataType.LONG);
        if (data.has(key, PersistentDataType.INTEGER)) return data.get(key, PersistentDataType.INTEGER);
        return -1L;
    }

    private static boolean validFlag(PersistentDataContainer data, NamespacedKey key) {
        if (!data.has(key)) return true;
        Byte flag = data.get(key, PersistentDataType.BYTE);
        return flag != null && (flag == 0 || flag == 1);
    }

    // Lists include current and historical aliases. Equal namespace keys are
    // de-duplicated; two different present keys are ambiguous, even if one
    // is unreadable or both decode to equal values.
    static Result prepare(ItemStack outer, List<NamespacedKey> storageKeys,
                          List<NamespacedKey> itemKeys, UnaryOperator<ItemStack> authorize) {
        if (outer == null || outer.getType().isAir() || !outer.hasItemMeta()) {
            return result(Status.NOT_APPLICABLE);
        }
        try {
            ItemStack before = exactClone(outer);
            ItemStack candidate = exactClone(before);
            var meta = candidate.getItemMeta();
            var root = meta.getPersistentDataContainer();
            var owners = present(root, storageKeys);
            if (owners.isEmpty()) return result(Status.NOT_APPLICABLE);
            if (owners.size() != 1) return result(Status.DEFERRED);
            var ownerKey = owners.getFirst();
            if (!root.has(ownerKey, PersistentDataType.TAG_CONTAINER)) return result(Status.DEFERRED);
            var payload = root.get(ownerKey, PersistentDataType.TAG_CONTAINER);
            if (payload == null) return result(Status.DEFERRED);
            var templates = present(payload, itemKeys);
            if (templates.size() != 1) return result(Status.DEFERRED);
            var itemKey = templates.getFirst();
            if (!payload.has(itemKey, DataType.ITEM_STACK)) return result(Status.DEFERRED);
            ItemStack decoded = payload.get(itemKey, DataType.ITEM_STACK);
            if (decoded == null || decoded.getType().isAir() || decoded.getAmount() <= 0) {
                return result(Status.DEFERRED);
            }

            // Neither the original payload nor the original decoded item is
            // passed to the callback. Null is a refusal, not a repair.
            ItemStack original = exactClone(decoded);
            ItemStack proposed = authorize.apply(exactClone(original));
            if (proposed == null) return result(Status.DEFERRED);
            if (sameExactStack(original, proposed)) return result(Status.NO_CHANGE);
            if (!onlyFirstFloatChanged(original, proposed)) return result(Status.DEFERRED);

            // Preserve the complete original primitive container, including
            // wrong-typed or legacy-width ledger values and unknown extensions.
            // Do not call the normal QuantumCache serializer: it canonicalizes
            // alias names and numeric widths, which is not this operation.
            byte[] originalBytes = stableBytes(payload);
            var rewritten = copy(payload);
            rewritten.set(itemKey, DataType.ITEM_STACK, exactClone(proposed));
            if (!sameExactStack(proposed, rewritten.get(itemKey, DataType.ITEM_STACK))
                    || !sameExceptTemplate(payload, rewritten, itemKey)) return result(Status.DEFERRED);
            root.set(ownerKey, PersistentDataType.TAG_CONTAINER, rewritten);
            if (!candidate.setItemMeta(meta)) return result(Status.DEFERRED);

            // Read back the actual detached outer stack and prove its one
            // selected payload changed as prepared; all other outer metadata
            // must match if the original raw payload is restored.
            var readback = candidate.getItemMeta().getPersistentDataContainer()
                .get(ownerKey, PersistentDataType.TAG_CONTAINER);
            if (readback == null || !Arrays.equals(stableBytes(rewritten), stableBytes(readback))
                    || !sameExactStack(proposed, readback.get(itemKey, DataType.ITEM_STACK))
                    || !Arrays.equals(originalBytes, stableBytes(payload))) return result(Status.DEFERRED);
            ItemStack reversed = exactClone(candidate);
            var reversedMeta = reversed.getItemMeta();
            reversedMeta.getPersistentDataContainer().set(ownerKey, PersistentDataType.TAG_CONTAINER, payload);
            if (!reversed.setItemMeta(reversedMeta) || !sameExactStack(before, reversed)
                    || !sameExactStack(before, outer)) return result(Status.DEFERRED);

            // Equal metadata can still produce a different backup after native reload.
            // Pay the image cost only for otherwise eligible changes.
            byte[] image = verifiedImage(before);
            if (!Arrays.equals(image, outer.serializeAsBytes())
                    || !Arrays.equals(image, reversed.serializeAsBytes())
                    || Arrays.equals(image, verifiedImage(candidate))) return result(Status.DEFERRED);
            return new Result(Status.READY, candidate);
        } catch (IOException | RuntimeException | LinkageError unreadable) {
            return result(Status.DEFERRED);
        }
    }

    private static byte[] verifiedImage(ItemStack stack) throws IOException {
        byte[] image = stack.serializeAsBytes();
        ItemStack loaded = ItemStack.deserializeBytes(image);
        if (!sameExactStack(stack, loaded) || !Arrays.equals(image, loaded.serializeAsBytes())) {
            throw new IOException("Unstable portable Quantum Storage item image");
        }
        return image;
    }

    private static Result result(Status status) {
        return new Result(status, null);
    }

    private static List<NamespacedKey> present(PersistentDataContainer container, List<NamespacedKey> keys) {
        return keys.stream().distinct().filter(container::has).toList();
    }

    private static PersistentDataContainer copy(PersistentDataContainer container) {
        var copy = container.getAdapterContext().newPersistentDataContainer();
        container.copyTo(copy, true);
        return copy;
    }

    private static byte[] stableBytes(PersistentDataContainer container) throws IOException {
        byte[] first = container.serializeToBytes();
        if (!Arrays.equals(first, container.serializeToBytes())) {
            throw new IOException("Unstable portable Quantum Storage PDC representation");
        }
        return first;
    }

    private static boolean sameExceptTemplate(PersistentDataContainer oldPayload,
                                              PersistentDataContainer newPayload,
                                              NamespacedKey itemKey) throws IOException {
        var oldRest = copy(oldPayload);
        var newRest = copy(newPayload);
        oldRest.remove(itemKey);
        newRest.remove(itemKey);
        return Arrays.equals(stableBytes(oldRest), stableBytes(newRest));
    }

    private static ItemStack exactClone(ItemStack original) {
        ItemStack copy = original.clone();
        if (!sameExactStack(original, copy)) {
            throw new IllegalStateException("Portable storage clone lost item metadata");
        }
        return copy;
    }

    private static boolean sameExactStack(ItemStack expected, @Nullable ItemStack actual) {
        return actual != null && expected.getType() == actual.getType()
                && expected.getAmount() == actual.getAmount() && expected.equals(actual)
                && sameModelState(expected.getItemMeta(), actual.getItemMeta());
    }

    static boolean sameModelState(@Nullable ItemMeta first, @Nullable ItemMeta second) {
        if (first == null || second == null) return first == second;
        if (first.hasCustomModelDataComponent() != second.hasCustomModelDataComponent()) return false;
        if (!first.hasCustomModelDataComponent()) return true;
        var a = first.getCustomModelDataComponent();
        var b = second.getCustomModelDataComponent();
        return a.getFloats().equals(b.getFloats())
                && a.getFlags().equals(b.getFlags())
                && a.getStrings().equals(b.getStrings())
                && a.getColors().equals(b.getColors());
    }

    static boolean onlyFirstFloatChanged(ItemStack before, ItemStack after) {
        if (before.getType() != after.getType() || before.getAmount() != after.getAmount()
                || !before.hasItemMeta() || !after.hasItemMeta()) return false;
        var am = before.getItemMeta();
        var bm = after.getItemMeta();
        var oldModel = am.getCustomModelDataComponent();
        var newModel = bm.getCustomModelDataComponent();
        var oldFloats = oldModel.getFloats();
        var newFloats = newModel.getFloats();
        if (newFloats.isEmpty() || !Float.isFinite(newFloats.getFirst()) || newFloats.getFirst() <= 0
                || (!oldFloats.isEmpty() && Objects.equals(oldFloats.getFirst(), newFloats.getFirst()))
                || !oldFloats.subList(Math.min(1, oldFloats.size()), oldFloats.size())
                    .equals(newFloats.subList(1, newFloats.size()))
                || !oldModel.getFlags().equals(newModel.getFlags())
                || !oldModel.getStrings().equals(newModel.getStrings())
                || !oldModel.getColors().equals(newModel.getColors())) return false;
        ItemStack restored = exactClone(after);
        var restoredMeta = restored.getItemMeta();
        restoredMeta.setCustomModelDataComponent(am.hasCustomModelDataComponent() ? oldModel : null);
        return restored.setItemMeta(restoredMeta) && sameExactStack(before, restored);
    }
}

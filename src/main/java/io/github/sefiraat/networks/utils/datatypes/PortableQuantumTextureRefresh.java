package io.github.sefiraat.networks.utils.datatypes;

import com.jeff_media.morepersistentdatatypes.DataType;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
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
final class PortableQuantumTextureRefresh {
    enum Status { NOT_APPLICABLE, NO_CHANGE, DEFERRED, READY }

    record Result(Status status, @Nullable ItemStack candidate) {}

    private PortableQuantumTextureRefresh() {}

    // Lists include current and historical aliases. Equal namespace keys are
    // de-duplicated; two different present keys are ambiguous, even if one
    // is unreadable or both decode to equal values.
    static Result prepare(ItemStack outer, List<NamespacedKey> storageKeys,
                          List<NamespacedKey> itemKeys, UnaryOperator<ItemStack> authorize) {
        if (outer == null || outer.getType().isAir() || !outer.hasItemMeta()) {
            return result(Status.NOT_APPLICABLE);
        }
        try {
            ItemStack before = outer.clone();
            ItemStack candidate = before.clone();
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
            ItemStack original = decoded.clone();
            ItemStack proposed = authorize.apply(original.clone());
            if (proposed == null) return result(Status.DEFERRED);
            if (original.equals(proposed)) return result(Status.NO_CHANGE);
            if (!onlyFirstFloatChanged(original, proposed)) return result(Status.DEFERRED);

            // Preserve the complete original primitive container, including
            // wrong-typed or legacy-width ledger values and unknown extensions.
            // Do not call the normal QuantumCache serializer: it canonicalizes
            // alias names and numeric widths, which is not this operation.
            byte[] originalBytes = stableBytes(payload);
            var rewritten = copy(payload);
            rewritten.set(itemKey, DataType.ITEM_STACK, proposed.clone());
            if (!Objects.equals(rewritten.get(itemKey, DataType.ITEM_STACK), proposed)
                    || !sameExceptTemplate(payload, rewritten, itemKey)) return result(Status.DEFERRED);
            root.set(ownerKey, PersistentDataType.TAG_CONTAINER, rewritten);
            if (!candidate.setItemMeta(meta)) return result(Status.DEFERRED);

            // Read back the actual detached outer stack and prove its one
            // selected payload changed as prepared; all other outer metadata
            // must match if the original raw payload is restored.
            var readback = candidate.getItemMeta().getPersistentDataContainer()
                .get(ownerKey, PersistentDataType.TAG_CONTAINER);
            if (readback == null || !Arrays.equals(stableBytes(rewritten), stableBytes(readback))
                    || !Arrays.equals(originalBytes, stableBytes(payload))) return result(Status.DEFERRED);
            ItemStack reversed = candidate.clone();
            var reversedMeta = reversed.getItemMeta();
            reversedMeta.getPersistentDataContainer().set(ownerKey, PersistentDataType.TAG_CONTAINER, payload);
            if (!reversed.setItemMeta(reversedMeta) || !reversed.equals(before)
                    || !outer.equals(before)) return result(Status.DEFERRED);
            return new Result(Status.READY, candidate);
        } catch (IOException | RuntimeException | LinkageError unreadable) {
            return result(Status.DEFERRED);
        }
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

    static boolean onlyFirstFloatChanged(ItemStack before, ItemStack after) {
        if (before.getType() != after.getType() || before.getAmount() != after.getAmount()
                || !before.hasItemMeta() || !after.hasItemMeta()) return false;
        var a = before.clone();
        var b = after.clone();
        var am = a.getItemMeta();
        var bm = b.getItemMeta();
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
        am.setCustomModelDataComponent(null);
        bm.setCustomModelDataComponent(null);
        return a.setItemMeta(am) && b.setItemMeta(bm) && a.equals(b);
    }
}

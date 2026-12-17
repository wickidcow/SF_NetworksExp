package com.ytdd9527.networksexpansion.utils.databases;

import static io.papermc.paper.datacomponent.DataComponentTypes.CUSTOM_MODEL_DATA;
import static io.papermc.paper.datacomponent.DataComponentTypes.CUSTOM_NAME;
import static io.papermc.paper.datacomponent.DataComponentTypes.ITEM_NAME;
import static io.papermc.paper.datacomponent.DataComponentTypes.LORE;

import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;

/**
 * Read-only semantic preflight, before drawer cache hydration. The caller must
 * hold exclusive ownership, have exact core-authorized replacements, and keep
 * this proof, the durable journal and SQL publication in the same transaction.
 * This class does not grant model authorization or modify any saved data.
 */
final class DrawerTextureCandidateReview {
    private DrawerTextureCandidateReview() { }

    static void requireSafe(Connection connection, Path amountJournal, Path templateJournal,
            List<DrawerTextureRowUpdate.Change> proposed) throws SQLException {
        List<DrawerTextureRowUpdate.Change> changes = List.copyOf(proposed);
        if (changes.isEmpty() || changes.size() > 128) throw new SQLException("Invalid drawer texture batch");
        DrawerTextureAdmission.requireSupported(connection, amountJournal, templateJournal);
        Map<Integer, DrawerTextureRowUpdate.Change> selected = new HashMap<>();
        Map<Integer, ItemStack> originals = new HashMap<>();
        Map<Integer, ItemStack> replacements = new HashMap<>();
        long payloadBytes = 0;
        try {
            for (var change : changes) {
                if (selected.put(Integer.parseInt(change.id()), change) != null) {
                    throw new SQLException("Duplicate drawer candidate ID");
                }
                if (change.after().length() > DrawerTextureAdmission.MAX_TEMPLATE_BYTES - payloadBytes) {
                    throw new SQLException("Drawer texture payload budget exhausted");
                }
                payloadBytes += change.after().getBytes(StandardCharsets.UTF_8).length;
                if (payloadBytes > DrawerTextureAdmission.MAX_TEMPLATE_BYTES) {
                    throw new SQLException("Drawer texture payload budget exhausted");
                }
            }
            // Bound persisted bytes (not SQLite's NUL-truncated text length) before materializing any object.
            DrawerTextureAdmission.requireTemplateBudget(connection, payloadBytes);
            try (var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT ItemID, Item FROM main.ItemStack")) {
                while (rows.next()) {
                    int id = rows.getInt(1);
                    String payload = rows.getString(2);
                    payloadBytes += payload.length();
                    if (originals.size() >= DrawerTextureAdmission.MAX_TEMPLATES
                        || payloadBytes > DrawerTextureAdmission.MAX_TEMPLATE_BYTES || payload.indexOf(0) >= 0) {
                        throw new SQLException("Drawer texture snapshot budget exhausted");
                    }
                    ItemStack before = DataSource.getItemStack(payload);
                    if (before.getType().isAir() || before.getAmount() <= 0 || originals.put(id, before) != null) {
                        throw new SQLException("Invalid or duplicate drawer template: " + id);
                    }
                    var change = selected.get(id);
                    if (change == null) continue;
                    if (!payload.equals(change.before())) throw new SQLException("Drawer template changed before review: " + id);
                    ItemStack after = DataSource.getItemStack(change.after());
                    if (!sameExceptFirstModel(before, after)) throw new SQLException("Non-model drawer change: " + id);
                    // Real historical serializer; native bytes must survive its roundtrip.
                    ItemStack decoded = DataSource.getItemStack(encodeCandidate(after));
                    if (!Arrays.equals(after.serializeAsBytes(), decoded.serializeAsBytes())) {
                        throw new SQLException("Drawer serializer loses candidate metadata: " + id);
                    }
                    replacements.put(id, decoded);
                }
            }
            if (!replacements.keySet().equals(selected.keySet())) throw new SQLException("Missing drawer candidate row");
            // Exactly the matcher/argument orientation used by DataSource.getItemId.
            DrawerTextureMatchGuard.requireUnambiguous(originals, replacements, ItemStack::getType,
                (stored, query) -> StackUtils.itemsMatch(stored, ItemStackWrapper.wrap(query)));
        } catch (IOException | ClassNotFoundException | RuntimeException | LinkageError failure) {
            throw new SQLException("Drawer texture semantic proof unavailable", failure);
        }
        DrawerTextureAdmission.requireSupported(connection, amountJournal, templateJournal);
    }

    /** Only published after all detached native and matcher checks complete. */
    static final class Reviewed {
        private final DrawerTextureReviewSnapshot snapshot;
        private final List<DrawerTextureRowUpdate.Change> changes;

        private final DrawerTextureBatchSelection.Coverage coverage;

        private Reviewed(DrawerTextureReviewSnapshot snapshot, List<DrawerTextureRowUpdate.Change> changes,
                DrawerTextureBatchSelection.Coverage coverage) {
            this.snapshot = snapshot;
            this.changes = List.copyOf(changes);
            this.coverage = coverage;
        }

        DrawerTextureReviewSnapshot snapshot() { return snapshot; }
        List<DrawerTextureRowUpdate.Change> changes() { return changes; }
        // Null only for the explicit historical test path, which cannot attest scan coverage.
        DrawerTextureBatchSelection.Coverage coverage() { return coverage; }
    }

    /**
     * Primary-thread-only preparation; no JDBC or filesystem reads. The owner
     * schedules step() once per tick and passes only Reviewed to the SQL worker.
     * A failed or revoked review is terminal and cannot produce a proof.
     */
    static final class Preparation {
        private final DrawerTextureReviewSnapshot snapshot;
        private final DrawerTextureCoreBridge.Grant grant;
        private final List<DrawerTextureRowUpdate.Change> changes;
        private final DrawerTextureBatchSelection selection;
        private final Map<Integer, DrawerTextureRowUpdate.Change> selected = new HashMap<>();
        private final Map<Integer, ItemStack> originals = new HashMap<>();
        private final Map<Integer, ItemStack> replacements = new HashMap<>();
        private final java.util.Iterator<Map.Entry<Integer, String>> rows;
        private DrawerTextureMatchGuard.Review<ItemStack, org.bukkit.Material> matching;
        private boolean failed;
        private Reviewed result;
        private long payloadBytes;

        /** Single-pass proposal selection and review. No second decoding pass or JDBC access. */
        Preparation(DrawerTextureReviewSnapshot snapshot, DrawerTextureCoreBridge.Grant grant) throws SQLException {
            this.snapshot = Objects.requireNonNull(snapshot);
            if (!snapshot.matchesGrant(grant)) throw new SQLException("Drawer proposal grant differs from snapshot");
            this.grant = grant;
            this.changes = new ArrayList<>();
            this.selection = new DrawerTextureBatchSelection(snapshot.templates().size(), snapshot.templateBytes());
            this.rows = snapshot.templates().entrySet().iterator();
        }

        Preparation(DrawerTextureReviewSnapshot snapshot, DrawerTextureCoreBridge.Grant grant,
                List<DrawerTextureRowUpdate.Change> proposed)
            throws SQLException {
            this.snapshot = Objects.requireNonNull(snapshot);
            if (!snapshot.matchesGrant(grant)) throw new SQLException("Drawer proposal grant differs from snapshot");
            this.grant = grant;
            if (grant.isItemUpdate()) throw new SQLException("Drawer item updates require a full classified review");
            changes = List.copyOf(proposed);
            selection = null;
            if (changes.isEmpty() || changes.size() > 128) throw new SQLException("Invalid drawer texture batch");
            for (var change : changes) {
                int id = Integer.parseInt(change.id());
                if (selected.put(id, change) != null || !change.before().equals(snapshot.templates().get(id))) {
                    throw new SQLException("Duplicate or changed drawer candidate: " + id);
                }
                if (change.after().length() > 1024 * 1024 || !DrawerTextureReceiptPayload.canonical(change.after())) {
                    throw new SQLException("Invalid serialized drawer candidate");
                }
                payloadBytes += change.after().getBytes(StandardCharsets.UTF_8).length;
                if (payloadBytes > DrawerTextureAdmission.MAX_TEMPLATE_BYTES) {
                    throw new SQLException("Drawer texture payload budget exhausted");
                }
            }
            rows = snapshot.templates().entrySet().iterator();
        }

        /** Called by the ownership worker between scheduled primary-thread slices.
         * Does no item decoding and must not be invoked on the primary thread.
         */
        void reportCompletedBatches() {
            grant.reportCompletedBatches(snapshot);
        }

        Reviewed step() throws SQLException {
            if (failed) throw new SQLException("Drawer semantic review already failed");
            try {
                if (!org.bukkit.Bukkit.isPrimaryThread() || !snapshot.authorized()) {
                    throw new SQLException("Drawer semantic review requires the current primary-thread grant");
                }
                if (result != null) return result;
                // Decode at most eight historical rows per tick. Native serialization is
                // never performed on the SQL worker by this preparation path.
                long started = System.nanoTime();
                boolean didWork = false;
                for (int count = 0; count < 8 && rows.hasNext()
                    && (count == 0 || System.nanoTime() - started < 2_000_000L); count++) {
                    var row = rows.next();
                    didWork = true;
                    String payload = row.getValue();
                    payloadBytes += payload.getBytes(StandardCharsets.UTF_8).length;
                    if (payloadBytes > DrawerTextureAdmission.MAX_TEMPLATE_BYTES || payload.indexOf(0) >= 0) {
                        throw new SQLException("Drawer texture snapshot budget exhausted");
                    }
                    ItemStack before = DataSource.getItemStack(payload);
                    if (before.getType().isAir() || before.getAmount() <= 0 || originals.put(row.getKey(), before) != null) {
                        throw new SQLException("Invalid or duplicate drawer template: " + row.getKey());
                    }
                    var change = selected.get(row.getKey());
                    ItemStack approved;
                    if (selection != null) {
                        var classification = grant.classify(before);
                        approved = classification.replacement();
                        if (approved == null) {
                            selection.observe(classification.disposition());
                            continue;
                        }
                        String encoded = encodeCandidate(approved);
                        if (!selection.offer(payload, encoded)) continue;
                        change = new DrawerTextureRowUpdate.Change(Integer.toString(row.getKey()), payload, encoded);
                        selected.put(row.getKey(), change);
                        changes.add(change);
                        payloadBytes += encoded.length();
                    } else {
                        if (change == null) continue;
                        approved = grant.prepare(before);
                    }
                    ItemStack after = DataSource.getItemStack(change.after());
                    if (approved == null || !Arrays.equals(approved.serializeAsBytes(), after.serializeAsBytes())) {
                        throw new SQLException("Drawer candidate not approved by the current grant: " + row.getKey());
                    }
                    if (grant.isItemUpdate()) {
                        if (!sameExceptPresentation(before, after)) {
                            throw new SQLException("Non-presentation drawer change: " + row.getKey());
                        }
                    } else if (!sameExceptFirstModel(before, after)) {
                        throw new SQLException("Non-model drawer change: " + row.getKey());
                    }
                    ItemStack decoded = DataSource.getItemStack(encodeCandidate(after));
                    if (!Arrays.equals(after.serializeAsBytes(), decoded.serializeAsBytes())) {
                        throw new SQLException("Drawer serializer loses candidate metadata: " + row.getKey());
                    }
                    replacements.put(row.getKey(), decoded);
                }
                if (rows.hasNext()) {
                    if (didWork) grant.completedBatch();
                    return null;
                }
                if (matching == null) {
                    if (!replacements.keySet().equals(selected.keySet())) throw new SQLException("Missing drawer candidate row");
                    if (selection != null && replacements.isEmpty()) {
                        if (!snapshot.authorized()) throw new SQLException("Drawer semantic review grant expired");
                        if (didWork) grant.completedBatch();
                        result = new Reviewed(snapshot, changes, selection.finish());
                        return result;
                    }
                    matching = new DrawerTextureMatchGuard.Review<>(originals, replacements, ItemStack::getType,
                        (stored, query) -> StackUtils.itemsMatch(stored, ItemStackWrapper.wrap(query)));
                }
                // At most 64 indexing/self/peer operations, up to 512 matcher calls.
                boolean matched = false;
                for (int count = 0; count < 64 && System.nanoTime() - started < 2_000_000L; count++) {
                    didWork = true;
                    if (matching.step(1)) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    if (didWork) grant.completedBatch();
                    return null;
                }
                if (!snapshot.authorized()) throw new SQLException("Drawer semantic review grant expired");
                if (didWork) grant.completedBatch();
                result = new Reviewed(snapshot, changes, selection == null ? null : selection.finish());
                return result;
            } catch (IOException | ClassNotFoundException | RuntimeException | LinkageError failure) {
                failed = true;
                throw new SQLException("Drawer texture semantic proof unavailable", failure);
            } catch (SQLException failure) {
                failed = true;
                throw failure;
            }
        }
    }

    static String encodeCandidate(ItemStack candidate) throws IOException, SQLException {
        // A serializer may normalize its input. Never compare two already-normalized stacks.
        byte[] approved = candidate.serializeAsBytes().clone();
        String encoded = DataSource.getBase64String(candidate);
        if (!Arrays.equals(approved, candidate.serializeAsBytes())) {
            throw new SQLException("Drawer serializer modified the reviewed candidate");
        }
        return encoded;
    }

    static boolean sameExceptFirstModel(ItemStack before, ItemStack after) {
        if (before == after || before.getType() != after.getType() || before.getAmount() != after.getAmount()
                || before.getAmount() <= 0 || !before.hasItemMeta() || !after.hasItemMeta()) return false;
        var oldMeta = before.getItemMeta();
        var newMeta = after.getItemMeta();
        var oldModel = oldMeta.getCustomModelDataComponent();
        var newModel = newMeta.getCustomModelDataComponent();
        if (!isFirstModelChange(oldModel, newModel)) return false;
        // Restore the exact original component (including absence), then compare
        // full native bytes; do not reconstruct a fresh material-only ItemStack.
        byte[] original = before.serializeAsBytes();
        byte[] candidate = after.serializeAsBytes();
        if (Arrays.equals(original, candidate)) return false;
        var restored = after.clone();
        if (restored == null || restored == before || restored == after
            || !Arrays.equals(candidate, restored.serializeAsBytes())) return false;
        newMeta.setCustomModelDataComponent(oldMeta.hasCustomModelDataComponent() ? oldModel : null);
        return restored.setItemMeta(newMeta) && Arrays.equals(original, restored.serializeAsBytes())
            && Arrays.equals(original, before.serializeAsBytes()) && Arrays.equals(candidate, after.serializeAsBytes());
    }

    /**
     * Additional proof for an explicitly scoped, classified item update only.
     * Restore just the permitted components on a detached copy. Paper native
     * bytes must then match, including all private data and component removals.
     */
    @SuppressWarnings("UnstableApiUsage")
    static boolean sameExceptPresentation(ItemStack before, ItemStack after) {
        if (before == after || before.getType() != after.getType() || before.getAmount() != after.getAmount()
                || before.getAmount() <= 0 || !before.hasItemMeta() || !after.hasItemMeta()) return false;
        var oldModel = before.getItemMeta().getCustomModelDataComponent();
        var newModel = after.getItemMeta().getCustomModelDataComponent();
        boolean model = !oldModel.getFloats().equals(newModel.getFloats());
        if (model && !isFirstModelChange(oldModel, newModel)) return false;
        byte[] original = before.serializeAsBytes();
        byte[] candidate = after.serializeAsBytes();
        if (Arrays.equals(original, candidate)) return false;
        var restored = after.clone();
        if (restored == null || restored == before || restored == after
            || !Arrays.equals(candidate, restored.serializeAsBytes())) return false;
        restored.copyDataFrom(before, key -> key.equals(CUSTOM_NAME) || key.equals(ITEM_NAME)
            || key.equals(LORE) || model && key.equals(CUSTOM_MODEL_DATA));
        return Arrays.equals(original, restored.serializeAsBytes())
            && Arrays.equals(original, before.serializeAsBytes()) && Arrays.equals(candidate, after.serializeAsBytes());
    }

    private static boolean isFirstModelChange(CustomModelDataComponent oldModel, CustomModelDataComponent newModel) {
        var oldFloats = oldModel.getFloats();
        var newFloats = newModel.getFloats();
        return !newFloats.isEmpty() && Float.isFinite(newFloats.getFirst()) && newFloats.getFirst() > 0
            && (oldFloats.isEmpty() || !Objects.equals(oldFloats.getFirst(), newFloats.getFirst()))
            && oldFloats.subList(Math.min(1, oldFloats.size()), oldFloats.size()).equals(newFloats.subList(1, newFloats.size()))
            && oldModel.getFlags().equals(newModel.getFlags()) && oldModel.getStrings().equals(newModel.getStrings())
            && oldModel.getColors().equals(newModel.getColors());
    }
}

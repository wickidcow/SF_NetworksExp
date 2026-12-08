package com.ytdd9527.networksexpansion.utils.databases;

import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.inventory.ItemStack;

/**
 * Read-only semantic preflight, before drawer cache hydration. The caller must
 * hold exclusive ownership, have exact core-authorized replacements, and keep
 * this proof, the durable journal and SQL publication in the same transaction.
 * This class does not grant model authorization or modify any saved data.
 */
final class DrawerTextureCandidateReview {
    private static final int MAX_TEMPLATES = 16_384;
    private static final long MAX_PAYLOAD_CHARS = 32L * 1024 * 1024;

    private DrawerTextureCandidateReview() { }

    static void requireSafe(Connection connection, Path amountJournal, Path templateJournal,
            List<DrawerTextureRowUpdate.Change> proposed) throws SQLException {
        List<DrawerTextureRowUpdate.Change> changes = List.copyOf(proposed);
        if (changes.isEmpty() || changes.size() > 128) throw new SQLException("Invalid drawer texture batch");
        DrawerTextureAdmission.requireSupported(connection, amountJournal, templateJournal);
        Map<Integer, DrawerTextureRowUpdate.Change> selected = new HashMap<>();
        Map<Integer, ItemStack> originals = new HashMap<>();
        Map<Integer, ItemStack> replacements = new HashMap<>();
        long payloadChars = 0;
        try {
            for (var change : changes) {
                if (selected.put(Integer.parseInt(change.id()), change) != null) {
                    throw new SQLException("Duplicate drawer candidate ID");
                }
                payloadChars += change.after().length();
                if (payloadChars > MAX_PAYLOAD_CHARS) throw new SQLException("Drawer texture payload budget exhausted");
            }
            // Bound raw payload size before materializing any historical object.
            try (var statement = connection.createStatement();
                 var size = statement.executeQuery("SELECT count(*), coalesce(sum(length(Item)), 0) FROM main.ItemStack")) {
                if (!size.next() || size.getLong(1) > MAX_TEMPLATES
                        || size.getLong(2) > MAX_PAYLOAD_CHARS - payloadChars) {
                    throw new SQLException("Drawer texture snapshot budget exhausted");
                }
            }
            try (var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT ItemID, Item FROM main.ItemStack")) {
                while (rows.next()) {
                    int id = rows.getInt(1);
                    String payload = rows.getString(2);
                    payloadChars += payload.length();
                    if (originals.size() >= MAX_TEMPLATES || payloadChars > MAX_PAYLOAD_CHARS) {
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
                    ItemStack decoded = DataSource.getItemStack(DataSource.getBase64String(after));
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

    static boolean sameExceptFirstModel(ItemStack before, ItemStack after) {
        if (before.getType() != after.getType() || before.getAmount() != after.getAmount()
                || !before.hasItemMeta() || !after.hasItemMeta()) return false;
        var oldMeta = before.getItemMeta();
        var newMeta = after.getItemMeta();
        var oldModel = oldMeta.getCustomModelDataComponent();
        var newModel = newMeta.getCustomModelDataComponent();
        var oldFloats = oldModel.getFloats();
        var newFloats = newModel.getFloats();
        if (newFloats.isEmpty() || !Float.isFinite(newFloats.getFirst()) || newFloats.getFirst() <= 0
                || (!oldFloats.isEmpty() && Objects.equals(oldFloats.getFirst(), newFloats.getFirst()))
                || !oldFloats.subList(Math.min(1, oldFloats.size()), oldFloats.size()).equals(newFloats.subList(1, newFloats.size()))
                || !oldModel.getFlags().equals(newModel.getFlags()) || !oldModel.getStrings().equals(newModel.getStrings())
                || !oldModel.getColors().equals(newModel.getColors())) return false;
        // Restore the exact original component (including absence), then compare
        // full native bytes; do not reconstruct a fresh material-only ItemStack.
        var restored = after.clone();
        newMeta.setCustomModelDataComponent(oldMeta.hasCustomModelDataComponent() ? oldModel : null);
        return restored.setItemMeta(newMeta) && Arrays.equals(before.serializeAsBytes(), restored.serializeAsBytes());
    }
}

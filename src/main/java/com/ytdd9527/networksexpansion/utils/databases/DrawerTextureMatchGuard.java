package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Read-only collision proof for a quiescent snapshot of every drawer item ID.
 * The caller supplies detached, serializer-qualified candidates and the real
 * runtime matcher. It must not merge, rekey or silently drop a conflicting ID.
 */
final class DrawerTextureMatchGuard {
    private static final int MAX_COMPARISONS = 262_144;

    private DrawerTextureMatchGuard() { }

    static <T, K> void requireUnambiguous(Map<Integer, T> originals, Map<Integer, T> replacements,
            Function<T, K> material, BiPredicate<T, T> matches) throws SQLException {
        if (replacements.isEmpty() || replacements.size() > 128 || !originals.keySet().containsAll(replacements.keySet())) {
            throw new SQLException("Invalid drawer texture candidate identities");
        }
        // The production matcher rejects different materials before inspecting metadata.
        Map<Integer, K> materials = new HashMap<>();
        Map<K, List<Integer>> buckets = new HashMap<>();
        for (var entry : originals.entrySet()) {
            if (entry.getKey() == null || entry.getKey() < 0 || entry.getValue() == null) {
                throw new SQLException("Invalid original drawer identity");
            }
            K key = material.apply(entry.getValue());
            if (key == null) throw new SQLException("Missing original drawer material");
            materials.put(entry.getKey(), key);
            buckets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry.getKey());
        }
        for (var entry : replacements.entrySet()) {
            if (entry.getValue() == null || !Objects.equals(materials.get(entry.getKey()), material.apply(entry.getValue()))) {
                throw new SQLException("Drawer texture candidate changed material");
            }
        }
        int budget = MAX_COMPARISONS;
        for (var entry : replacements.entrySet()) {
            int id = entry.getKey();
            T before = originals.get(id);
            T after = entry.getValue();
            if ((budget -= 2) < 0) throw new SQLException("Drawer matcher proof budget exhausted");
            if (!matches.test(before, before) || !matches.test(after, after)) {
                throw new SQLException("Drawer identity cannot match itself: " + id);
            }
            for (int otherId : buckets.get(materials.get(id))) {
                if (id == otherId) continue;
                T peerBefore = originals.get(otherId);
                T peerAfter = replacements.getOrDefault(otherId, peerBefore);
                // Check both argument orders, including mixed before/after states.
                // The latter matter when another batch remains deferred or a client
                // deposits a still-historical item. Do not assume transitivity.
                if ((budget -= 8) < 0) throw new SQLException("Drawer matcher proof budget exhausted");
                if (matches.test(before, peerBefore) || matches.test(peerBefore, before)
                        || matches.test(after, peerAfter) || matches.test(peerAfter, after)
                        || matches.test(before, peerAfter) || matches.test(peerAfter, before)
                        || matches.test(after, peerBefore) || matches.test(peerBefore, after)) {
                    throw new SQLException("Ambiguous drawer identities: " + id + " and " + otherId);
                }
            }
        }
    }
}

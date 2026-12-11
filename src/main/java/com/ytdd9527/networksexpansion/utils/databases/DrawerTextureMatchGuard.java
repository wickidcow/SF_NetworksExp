package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** Collision proof for all drawer item IDs, with a resumable comparison budget. */
final class DrawerTextureMatchGuard {
    private static final int MAX_COMPARISONS = 262_144;

    private DrawerTextureMatchGuard() { }

    static <T, K> void requireUnambiguous(Map<Integer, T> originals, Map<Integer, T> replacements,
            Function<T, K> material, BiPredicate<T, T> matches) throws SQLException {
        var review = new Review<>(originals, replacements, material, matches);
        while (!review.step(256)) {
            // Historical synchronous fixture. Production preparation uses scheduled slices.
        }
    }

    static final class Review<T, K> {
        private final Map<Integer, T> originals;
        private final Map<Integer, T> replacements;
        private final Function<T, K> material;
        private final BiPredicate<T, T> matches;
        private final Map<Integer, K> materials = new HashMap<>();
        private final Map<K, List<Integer>> buckets = new HashMap<>();
        private final Iterator<Map.Entry<Integer, T>> indexing;
        private final Iterator<Map.Entry<Integer, T>> checking;
        private Iterator<Integer> peers = List.<Integer>of().iterator();
        private Map.Entry<Integer, T> current;
        private int remaining = MAX_COMPARISONS;
        private boolean failed;
        private boolean complete;

        // Both input maps must be private to this review and unchanged until it completes.
        Review(Map<Integer, T> originals, Map<Integer, T> replacements,
                Function<T, K> material, BiPredicate<T, T> matches) throws SQLException {
            if (replacements.isEmpty() || replacements.size() > 128 || !originals.keySet().containsAll(replacements.keySet())) {
                throw new SQLException("Invalid drawer texture candidate identities");
            }
            this.originals = originals;
            this.replacements = replacements;
            this.material = material;
            this.matches = matches;
            indexing = originals.entrySet().iterator();
            checking = replacements.entrySet().iterator();
        }

        /** At most units indexing/self/peer operations (one peer costs eight matcher calls). */
        boolean step(int units) throws SQLException {
            if (failed || units <= 0 || units > 256) throw new SQLException("Invalid drawer matcher review slice");
            if (complete) return true;
            try {
                while (units-- > 0) {
                    if (indexing.hasNext()) {
                        var entry = indexing.next();
                        if (entry.getKey() == null || entry.getKey() < 0 || entry.getValue() == null) {
                            throw new SQLException("Invalid original drawer identity");
                        }
                        K key = material.apply(entry.getValue());
                        if (key == null) throw new SQLException("Missing original drawer material");
                        materials.put(entry.getKey(), key);
                        buckets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry.getKey());
                        continue;
                    }
                    if (!peers.hasNext()) {
                        if (!checking.hasNext()) {
                            complete = true;
                            return true;
                        }
                        current = checking.next();
                        int id = current.getKey();
                        T before = originals.get(id);
                        T after = current.getValue();
                        if (after == null || !Objects.equals(materials.get(id), material.apply(after))) {
                            throw new SQLException("Drawer texture candidate changed material");
                        }
                        consume(2);
                        if (!matches.test(before, before) || !matches.test(after, after)) {
                            throw new SQLException("Drawer identity cannot match itself: " + id);
                        }
                        peers = buckets.get(materials.get(id)).iterator();
                        continue;
                    }
                    int id = current.getKey();
                    int otherId = peers.next();
                    if (id == otherId) continue;
                    T before = originals.get(id);
                    T after = current.getValue();
                    T peerBefore = originals.get(otherId);
                    T peerAfter = replacements.getOrDefault(otherId, peerBefore);
                    consume(8);
                    // Preserve both argument orientations and all mixed before/after states.
                    if (matches.test(before, peerBefore) || matches.test(peerBefore, before)
                        || matches.test(after, peerAfter) || matches.test(peerAfter, after)
                        || matches.test(before, peerAfter) || matches.test(peerAfter, before)
                        || matches.test(after, peerBefore) || matches.test(peerBefore, after)) {
                        throw new SQLException("Ambiguous drawer identities: " + id + " and " + otherId);
                    }
                }
                return false;
            } catch (SQLException | RuntimeException | Error failure) {
                failed = true;
                throw failure;
            }
        }

        private void consume(int count) throws SQLException {
            if ((remaining -= count) < 0) throw new SQLException("Drawer matcher proof budget exhausted");
        }
    }
}

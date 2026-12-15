package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DrawerTextureMatchGuardTest {
    private record Stack(String material, int model, int variant) { }

    private static Stack steel(int model) { return new Stack("iron", model, 1); }

    private static void check(Map<Integer, Stack> before, Map<Integer, Stack> after) throws SQLException {
        DrawerTextureMatchGuard.requireUnambiguous(before, after, Stack::material, Stack::equals);
    }

    @Test void independentModelAndVariantChangesDoNotCollide() {
        var before = Map.of(1, steel(0), 2, new Stack("iron", 42, 2), 3, new Stack("gold", 42, 1));
        assertDoesNotThrow(() -> check(before, Map.of(1, steel(42))));
    }

    @Test void existingCanonicalPeerCannotBeSilentlyMerged() {
        assertThrows(SQLException.class, () -> check(Map.of(1, steel(0), 2, steel(42)), Map.of(1, steel(42))));
    }

    @Test void twoChangedRowsCannotConverge() {
        assertThrows(SQLException.class, () -> check(Map.of(1, steel(0), 2, steel(9)),
                Map.of(1, steel(42), 2, steel(42))));
    }

    @Test void mixedStateCollisionCannotBeHiddenByBatching() {
        assertThrows(SQLException.class, () -> check(Map.of(1, steel(0), 2, steel(42)),
                Map.of(1, steel(42), 2, steel(43))));
    }

    @Test void existingAmbiguityAndAsymmetricMatchersFailClosed() {
        var before = Map.of(1, steel(0), 2, steel(9));
        BiPredicate<Stack, Stack> asymmetric = (a, b) -> a.equals(b) || a.model() == 9 && b.model() == 42;
        assertThrows(SQLException.class, () -> DrawerTextureMatchGuard.requireUnambiguous(
                before, Map.of(1, steel(42)), Stack::material, asymmetric));
        assertThrows(SQLException.class, () -> check(Map.of(1, steel(0), 2, steel(0)), Map.of(1, steel(42))));
    }

    @Test void missingWrongMaterialAndNonMatchingSelfAreRejected() {
        assertThrows(SQLException.class, () -> check(Map.of(1, steel(0)), Map.of(2, steel(42))));
        assertThrows(SQLException.class, () -> check(Map.of(1, steel(0)), Map.of(1, new Stack("gold", 42, 1))));
        assertThrows(SQLException.class, () -> DrawerTextureMatchGuard.requireUnambiguous(
                Map.of(1, steel(0)), Map.of(1, steel(42)), Stack::material, (a, b) -> false));
    }

    @Test void slicedReviewRetainsCollisionStateAndCannotResumeAfterFailure() throws Exception {
        var before = Map.of(1, steel(0), 2, steel(42));
        var review = new DrawerTextureMatchGuard.Review<>(before, Map.of(1, steel(42)), Stack::material, Stack::equals);
        org.junit.jupiter.api.Assertions.assertFalse(review.step(1));
        org.junit.jupiter.api.Assertions.assertFalse(review.step(1));
        assertThrows(SQLException.class, () -> { while (!review.step(1)) { } });
        assertThrows(SQLException.class, () -> review.step(1));
    }

    @Test void slicedReviewCompletesWithTheSameProofAndBoundsWork() throws Exception {
        var before = Map.of(1, steel(0), 2, new Stack("iron", 42, 2), 3, new Stack("gold", 42, 1));
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var review = new DrawerTextureMatchGuard.Review<>(before, Map.of(1, steel(42)), Stack::material,
            (a, b) -> { calls.incrementAndGet(); return a.equals(b); });
        int steps = 0;
        while (true) {
            int previous = calls.get();
            boolean done = review.step(1);
            org.junit.jupiter.api.Assertions.assertTrue(calls.get() - previous <= 8);
            if (done) break;
            org.junit.jupiter.api.Assertions.assertTrue(++steps < 20);
        }
        org.junit.jupiter.api.Assertions.assertEquals(10, calls.get());
        org.junit.jupiter.api.Assertions.assertTrue(review.step(1));
    }

    @Test void comparisonBudgetDefersInsteadOfUnboundedStartupWork() {
        Map<Integer, Stack> before = new HashMap<>();
        for (int i = 0; i < 400; i++) before.put(i, steel(i));
        Map<Integer, Stack> after = new HashMap<>();
        for (int i = 0; i < 128; i++) after.put(i, steel(i + 1000));
        assertThrows(SQLException.class, () -> check(before, after));
    }
}

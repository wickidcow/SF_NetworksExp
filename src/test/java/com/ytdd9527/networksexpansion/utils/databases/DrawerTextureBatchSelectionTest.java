package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureBatchSelectionTest {
    @Test void nullResultNeverCountsAsCompletion() throws Exception {
        var selection = new DrawerTextureBatchSelection(3, 12);
        assertTrue(selection.offer("YQ==", "Yg=="));
        assertFalse(selection.offer("Yw==", null));
        assertThrows(SQLException.class, selection::finish);
        assertTrue(selection.offer("ZA==", "ZQ=="));
        assertEquals(new DrawerTextureBatchSelection.Coverage(3, 2, 1, 0), selection.finish());
        assertFalse(selection.finish().fullySelected());
        assertThrows(SQLException.class, () -> selection.offer("YQ==", "Yg=="));
    }

    @Test void exactClassificationsDoNotConflateProtectedOrDeferredWithCanonical() throws Exception {
        var selection = new DrawerTextureBatchSelection(7, 28);
        selection.observe(DrawerTextureCoreBridge.Disposition.ALREADY_CANONICAL);
        selection.observe(DrawerTextureCoreBridge.Disposition.NOT_TARGET);
        selection.observe(DrawerTextureCoreBridge.Disposition.PRESERVED_NUMERIC_CONFLICT);
        selection.observe(DrawerTextureCoreBridge.Disposition.DEFERRED);
        selection.observe(DrawerTextureCoreBridge.Disposition.FAILED);
        selection.observe(DrawerTextureCoreBridge.Disposition.UNCLASSIFIED);
        assertThrows(SQLException.class, () -> selection.observe(DrawerTextureCoreBridge.Disposition.UNAUTHORIZED));
        assertTrue(selection.offer("YQ==", "Yg=="));
        assertEquals(new DrawerTextureBatchSelection.Coverage(7, 1, 1, 0, 1, 1, 1, 1, 1), selection.finish());
        assertFalse(selection.finish().fullySelected());
    }

    @Test void canonicalAndNonTargetAreOnlySafeNonWritesForSelectionAccounting() throws Exception {
        var selection = new DrawerTextureBatchSelection(2, 8);
        assertThrows(SQLException.class, () -> selection.observe(DrawerTextureCoreBridge.Disposition.REPLACEMENT));
        selection.observe(DrawerTextureCoreBridge.Disposition.ALREADY_CANONICAL);
        selection.observe(DrawerTextureCoreBridge.Disposition.NOT_TARGET);
        assertTrue(selection.finish().fullySelected());
        assertThrows(SQLException.class, () -> selection.observe(DrawerTextureCoreBridge.Disposition.NOT_TARGET));
    }

    @Test void batchLimitDoesNotHideRemainingCandidates() throws Exception {
        var selection = new DrawerTextureBatchSelection(130, 520);
        for (int i = 0; i < 130; i++) assertEquals(i < 128, selection.offer("YQ==", "Yg=="));
        assertEquals(new DrawerTextureBatchSelection.Coverage(130, 128, 0, 2), selection.finish());
    }

    @Test void combinedSnapshotAndReplacementByteBudgetIsBounded() throws Exception {
        var selection = new DrawerTextureBatchSelection(2, 32L * 1024 * 1024 - 4);
        assertTrue(selection.offer("YQ==", "Yg=="));
        assertFalse(selection.offer("YQ==", "Yg=="));
        assertEquals(1, selection.finish().remaining());
    }

    @Test void invalidOrUnchangedPayloadCannotBecomeAWrite() throws Exception {
        var selection = new DrawerTextureBatchSelection(1, 4);
        assertThrows(SQLException.class, () -> selection.offer("YQ==", "!"));
        assertThrows(SQLException.class, selection::finish);
        assertThrows(SQLException.class, () -> selection.offer("YQ==", "YQ=="));
        assertThrows(SQLException.class, selection::finish);
    }

    @Test void historicalFoldAndOversizeDeferralPreserveAccounting() throws Exception {
        var folded = new DrawerTextureBatchSelection(1, 6);
        assertTrue(folded.offer("YQ\r\n==", "Yg=="));
        assertTrue(folded.finish().fullySelected());
        var large = new DrawerTextureBatchSelection(2, 1048581);
        assertFalse(large.offer("A".repeat(1048577), "Yg=="));
        assertTrue(large.offer("YQ==", "Yg=="));
        assertEquals(1, large.finish().remaining());
    }

    @Test void receiptWorstCaseEncodingBudgetIsBounded() throws Exception {
        String before = "A".repeat(1024 * 1024);
        String after = "B".repeat(1024 * 1024);
        var selection = new DrawerTextureBatchSelection(16, 16L * before.length());
        for (int i = 0; i < 16; i++) assertEquals(i < 13, selection.offer(before, after));
        assertEquals(3, selection.finish().remaining());
    }

    @Test void emptySnapshotAndInvalidLimits() throws Exception {
        assertTrue(new DrawerTextureBatchSelection(0, 0).finish().fullySelected());
        assertThrows(SQLException.class, () -> new DrawerTextureBatchSelection(16385, 0));
        assertThrows(SQLException.class, () -> new DrawerTextureBatchSelection(0, 32L * 1024 * 1024 + 1));
    }
}

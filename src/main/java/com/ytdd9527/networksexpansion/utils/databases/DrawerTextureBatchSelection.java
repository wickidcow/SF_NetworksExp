package com.ytdd9527.networksexpansion.utils.databases;

import java.sql.SQLException;
import java.util.Objects;

/** Conservative selection for one receipt; a null core result is never proof of completion. */
final class DrawerTextureBatchSelection {
    private static final int MAX_ROWS = 128;
    private static final int MAX_FIELD = 1024 * 1024;
    private static final long MAX_BYTES = 32L * 1024 * 1024;
    private static final long MAX_RECEIPT_BYTES = MAX_BYTES - 8192;

    record Coverage(int scanned, int selected, int unclassified, int remaining,
            int canonical, int notTarget, int protectedConflicts, int deferred, int failed) {
        Coverage(int scanned, int selected, int unclassified, int remaining) {
            this(scanned, selected, unclassified, remaining, 0, 0, 0, 0, 0);
        }
        // Even true here means selection only, never durable migration or grant completion.
        boolean fullySelected() {
            return unclassified == 0 && remaining == 0 && protectedConflicts == 0 && deferred == 0 && failed == 0;
        }
    }

    private final int expected;
    private final long snapshotBytes;
    private int scanned;
    private int selected;
    private int unclassified;
    private int remaining;
    private int canonical;
    private int notTarget;
    private int protectedConflicts;
    private int deferred;
    private int failed;
    private long selectedBytes;
    private long receiptBytes;

    DrawerTextureBatchSelection(int expected, long snapshotBytes) throws SQLException {
        if (expected < 0 || expected > 16_384 || snapshotBytes < 0 || snapshotBytes > MAX_BYTES) {
            throw new SQLException("Invalid drawer selection snapshot budget");
        }
        this.expected = expected;
        this.snapshotBytes = snapshotBytes;
    }

    /** Called exactly once for each row in the immutable snapshot order. */
    boolean offer(String before, String after) throws SQLException {
        Objects.requireNonNull(before);
        if (scanned >= expected) throw new SQLException("Drawer selection exceeded its snapshot");
        if (after == null) {
            scanned++;
            unclassified++;
            return false;
        }
        // Use the worst-case folded receipt representation even for canonical rows.
        long cost = ((before.length() + 2L) / 3) * 4 + after.length();
        if (selected >= MAX_ROWS || before.length() > MAX_FIELD || after.length() > MAX_FIELD
            || cost > MAX_RECEIPT_BYTES - receiptBytes
            || after.length() > MAX_BYTES - snapshotBytes - selectedBytes) {
            scanned++;
            remaining++;
            return false;
        }
        if (before.equals(after) || !DrawerTextureReceiptPayload.historical(before)
            || !DrawerTextureReceiptPayload.canonical(after)) {
            throw new SQLException("Invalid exact drawer selection payload");
        }
        scanned++;
        selected++;
        selectedBytes += after.length();
        receiptBytes += cost;
        return true;
    }

    /** Record an exact non-replacement disposition without modifying the historical payload. */
    void observe(DrawerTextureCoreBridge.Disposition disposition) throws SQLException {
        if (scanned >= expected) throw new SQLException("Drawer selection exceeded its snapshot");
        switch (disposition) {
            case ALREADY_CANONICAL -> canonical++;
            case NOT_TARGET -> notTarget++;
            case PRESERVED_NUMERIC_CONFLICT -> protectedConflicts++;
            case DEFERRED -> deferred++;
            case FAILED -> failed++;
            case UNCLASSIFIED -> unclassified++;
            case REPLACEMENT, UNAUTHORIZED -> throw new SQLException("Invalid non-replacement disposition");
        }
        scanned++;
    }

    Coverage finish() throws SQLException {
        if (scanned != expected || scanned != selected + unclassified + remaining + canonical + notTarget + protectedConflicts + deferred + failed) {
            throw new SQLException("Incomplete drawer selection accounting");
        }
        return new Coverage(scanned, selected, unclassified, remaining, canonical, notTarget, protectedConflicts, deferred, failed);
    }
}

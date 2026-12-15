package com.ytdd9527.networksexpansion.utils.databases;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;

/** One grant-wide counter. Recording work never waits for filesystem ownership checks. */
final class DrawerTextureProgress {
    private final AtomicLong completed = new AtomicLong();
    private long reported;
    private volatile boolean failed;

    void completedBatch() {
        if (failed) throw new IllegalStateException("Drawer progress is revoked");
        completed.updateAndGet(Math::incrementExact);
    }

    /** Call on the SQL/ownership worker, not the primary thread. Polls never buy time. */
    synchronized void report(BooleanSupplier owned, LongPredicate publish) {
        if (failed) throw new IllegalStateException("Drawer progress is revoked");
        try {
            if (!owned.getAsBoolean()) throw new IllegalStateException("Drawer progress lost ownership");
            long count = completed.get();
            if (count == reported) return;
            if (!publish.test(count) || !owned.getAsBoolean()) {
                throw new IllegalStateException("Drawer progress lost authorization or ownership");
            }
            reported = count;
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** Read-only retirement wait; completion is not permission to admit gameplay. */
final class DrawerTextureRetirementGate {
    private DrawerTextureRetirementGate() { }

    @FunctionalInterface
    interface Pause {
        void run() throws InterruptedException;
    }

    static void await(BooleanSupplier acknowledged, BooleanSupplier owned, LongSupplier clock,
            Pause pause, long timeoutNanos) throws IOException, InterruptedException {
        if (timeoutNanos <= 0) throw new IllegalArgumentException("Invalid drawer retirement timeout");
        long started = clock.getAsLong();
        while (true) {
            requireOwner(owned);
            if (clock.getAsLong() - started >= timeoutNanos) {
                throw new IOException("Drawer core retirement acknowledgement timed out; keep startup sealed");
            }
            if (acknowledged.getAsBoolean()) {
                requireOwner(owned);
                if (clock.getAsLong() - started >= timeoutNanos) {
                    throw new IOException("Drawer core retirement acknowledgement arrived too late");
                }
                return;
            }
            pause.run();
        }
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Drawer retirement interrupted");
        if (!owned.getAsBoolean()) throw new IOException("Drawer retirement lost startup or database ownership");
    }
}

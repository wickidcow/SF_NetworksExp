package com.ytdd9527.networksexpansion.utils.databases;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Monotonic owner-generation gate for a single Networks startup.
 *
 * <p>Unlike a single enabled boolean, a maintenance-only generation cannot be
 * promoted to ordinary gameplay after a grant has touched private SQL.
 * A new server/plugin startup must allocate a new generation and reconcile all
 * durable receipts before ordinary admission. This class neither registers
 * Slimefun definitions nor opens a database: those remain explicit caller gates.
 */
public final class DrawerStartupGeneration {
    public enum Phase {
        BOOTSTRAP,
        MAINTENANCE_ONLY,
        RUNTIME,
        STOPPING,
        FAILED
    }

    private final AtomicReference<Phase> phase = new AtomicReference<>(Phase.BOOTSTRAP);

    public Phase phase() {
        return phase.get();
    }

    /** Reserve this boot solely for maintenance; it cannot become runtime. */
    public boolean enterMaintenanceOnly() {
        return phase.compareAndSet(Phase.BOOTSTRAP, Phase.MAINTENANCE_ONLY);
    }

    /** Publish gameplay once after all ordinary setup and SQL checks succeed. */
    public boolean publishRuntime() {
        return phase.compareAndSet(Phase.BOOTSTRAP, Phase.RUNTIME);
    }

    public boolean isRuntimeActive() {
        return phase.get() == Phase.RUNTIME;
    }

    public boolean isMaintenanceCurrent() {
        return phase.get() == Phase.MAINTENANCE_ONLY;
    }

    /** Terminal, idempotent shutdown retirement; old holders remain sealed. */
    public void retireStopping() {
        retire(Phase.STOPPING);
    }

    /** Terminal, idempotent failure retirement; never recover in the same boot. */
    public void retireFailed() {
        retire(Phase.FAILED);
    }

    private void retire(Phase terminal) {
        Objects.requireNonNull(terminal);
        if (terminal != Phase.STOPPING && terminal != Phase.FAILED) {
            throw new IllegalArgumentException("Only terminal startup phases may retire a generation");
        }
        phase.updateAndGet(current ->
            current == Phase.STOPPING || current == Phase.FAILED ? current : terminal);
    }
}

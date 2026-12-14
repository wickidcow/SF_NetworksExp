package com.ytdd9527.networksexpansion.utils.databases;

/**
 * A single-use admission fence for the Networks drawer database and its runtime.
 *
 * <p>This class does not own a SQL lease, register a Doctor callback or authorize a
 * numeric migration. Its sole purpose is to make an unobserved or previously
 * admitted database startup fail closed. An eventual Doctor maintenance owner must
 * establish independent quiescence, ownership and recovery before using SQL.
 * A plugin disable or startup failure is terminal for this JVM plugin instance.
 */
public final class DrawerDoctorLifecycle {

    public enum State {
        SEALED,
        MAINTENANCE_RUNNING,
        MAINTENANCE_VERIFIED,
        CHECKPOINT_CLEAR,
        DATABASE_STARTING,
        GAMEPLAY_ADMITTED,
        REVOKED
    }

    private State state = State.SEALED;

    // Package-private: only the pre-hydration maintenance worker/handoff may use these.
    synchronized void beginMaintenance() {
        transition(State.SEALED, State.MAINTENANCE_RUNNING);
    }

    synchronized void maintenanceVerified() {
        transition(State.MAINTENANCE_RUNNING, State.MAINTENANCE_VERIFIED);
    }

    synchronized void beginVerifiedDatabaseStartup() {
        transition(State.MAINTENANCE_VERIFIED, State.DATABASE_STARTING);
    }

    /** Called only after a three-state Doctor checkpoint preflight succeeded. */
    public synchronized void checkpointClear() {
        transition(State.SEALED, State.CHECKPOINT_CLEAR);
    }

    /** Call before any drawer database worker, transaction, backup or hydration. */
    public synchronized void beginDatabaseStartup() {
        transition(State.CHECKPOINT_CLEAR, State.DATABASE_STARTING);
    }

    /** Recheck at the actual DataSource connection boundary, before filesystem I/O. */
    public synchronized void requireDatabaseStarting() {
        require(State.DATABASE_STARTING);
    }

    /** Only after the database has recovered and all plugin startup steps succeeded. */
    public synchronized void admitGameplay() {
        transition(State.DATABASE_STARTING, State.GAMEPLAY_ADMITTED);
    }

    /** An active runtime is never a quiescent, exclusive Doctor maintenance owner. */
    public synchronized void requireUnopenedForMaintenance() {
        require(State.SEALED);
    }

    public synchronized State state() {
        return state;
    }

    /** Never reopen a failed instance; require a fresh, backed-up server startup. */
    public synchronized void revoke() {
        state = State.REVOKED;
    }

    private void transition(State expected, State next) {
        require(expected);
        state = next;
    }

    private void require(State expected) {
        if (state != expected) {
            throw new IllegalStateException("Networks drawer admission refused: expected " + expected
                + ", observed " + state + "; preserve database and Doctor receipts");
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Ordered completion boundary for the proposed SQLite-owned drawer receipts.
 *
 * <p>Core's existing grant.complete() ends SQL authority and permits the core
 * to remove its pending marker. Consequently every durable addon-owned
 * receipt transition and independent ledger verification must finish BEFORE
 * that call. The final acknowledgement is observed, never persisted as a
 * substitute for SQLite evidence. This class supplies ordering only; a caller
 * must implement the exact same-grant receipt, lease, schema and ledger checks.
 * It does not activate the SQL receipt backend or alter the existing file path.
 */
final class DrawerSqlFinalizationGate {
    private DrawerSqlFinalizationGate() { }

    interface Evidence {
        /** Fresh query-only proof of the fully classified final ledger and exact archive set. */
        void verifyUnacknowledgedLedger() throws Exception;

        /**
         * Atomic owner verification of the exact pending archive set and final
         * ledger, commit, and required checkpoint. The marker is an ADDON
         * verification state, NOT a claim that the core has retired its grant.
         * An uncertain outcome throws; never retry blindly.
         */
        void commitOwnerVerification() throws Exception;

        /**
         * Independent query-only readback of committed verification, archive
         * identities, ledger and absence of unresolved active receipts.
         */
        void verifyCommittedLedger() throws Exception;
    }

    static void finish(Evidence evidence, BooleanSupplier owned,
            BooleanSupplier authorized, BooleanSupplier complete,
            BooleanSupplier retirementAcknowledged, LongSupplier clock,
            DrawerTextureRetirementGate.Pause pause, long timeoutNanos) throws Exception {
        Objects.requireNonNull(evidence);
        Objects.requireNonNull(owned);
        Objects.requireNonNull(authorized);
        Objects.requireNonNull(complete);
        Objects.requireNonNull(retirementAcknowledged);
        Objects.requireNonNull(clock);
        Objects.requireNonNull(pause);
        if (timeoutNanos <= 0) throw new IllegalArgumentException("Invalid drawer finalization timeout");

        requireWritable(owned, authorized, retirementAcknowledged);
        evidence.verifyUnacknowledgedLedger();
        requireWritable(owned, authorized, retirementAcknowledged);
        evidence.commitOwnerVerification();
        requireWritable(owned, authorized, retirementAcknowledged);
        evidence.verifyCommittedLedger();
        requireWritable(owned, authorized, retirementAcknowledged);

        // Sole transition allowing core to remove its original pending marker.
        // There must be NO SQL, checkpoint, receipt mutation, archive deletion,
        // or ledger-verification callback following this transition.
        if (!complete.getAsBoolean()) {
            throw new IOException("Drawer finalization lost core authorization; preserve checkpoint and SQL proof");
        }

        // Completion deliberately ends write authority. Only the independent
        // startup generation and database lease remain required for this wait.
        DrawerTextureRetirementGate.await(retirementAcknowledged, owned,
            clock, pause, timeoutNanos);
    }

    private static void requireWritable(BooleanSupplier owned, BooleanSupplier authorized,
            BooleanSupplier retired) throws IOException, InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Drawer SQL finalization interrupted");
        }
        if (!owned.getAsBoolean() || !authorized.getAsBoolean() || retired.getAsBoolean()) {
            throw new IOException("Drawer SQL finalization lost original owner or fresh authorization");
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.Bukkit;

/** Pre-hydration pass on a dedicated worker. The caller retains the lease through runtime handoff. */
final class DrawerTextureMaintenanceRun {
    private DrawerTextureMaintenanceRun() { }

    record Result(int reviewed, int notTarget) { }

    /**
     * The scheduler must submit each callback to the current primary-thread owner on a later tick.
     * Existing receipts must be explicitly recovered before calling. Never invoke from onEnable's
     * primary thread, and never release the lease or admit cache hydration while this runs.
     * lifecycleCurrent must be a thread-safe, monotonic startup-generation predicate (no Bukkit reads).
     * Failure leaves admission sealed; success still requires the same lease and lifecycle at hydration.
     */
    static Result execute(DrawerTextureTransaction.ConnectionFactory factory, DrawerDatabaseLease lease,
            Path database, DrawerTextureCoreBridge.Grant grant, Consumer<Runnable> schedule,
            BooleanSupplier lifecycleCurrent, boolean sqlReceipts, DrawerMaintenanceCompletionFence fence) throws Exception {
        Objects.requireNonNull(grant);
        try {
            if (Bukkit.isPrimaryThread()) throw new IllegalStateException("Drawer maintenance requires a worker");
            Objects.requireNonNull(factory);
            Objects.requireNonNull(lease);
            Objects.requireNonNull(schedule);
            Objects.requireNonNull(lifecycleCurrent);
            if (!grant.supportsRetirementAcknowledgement() || grant.isRetirementAcknowledged()) {
                throw new IOException("Drawer maintenance requires a fresh core retirement contract");
            }
            Path db = database.toAbsolutePath().normalize();
            var binding = DrawerDatabasePath.capture(db);
            // Capture the owning worker once. Primary-thread review callbacks
            // must not substitute their own interrupt state for the SQL worker.
            Thread worker = Thread.currentThread();
            BooleanSupplier generationOwned = () ->
                lifecycleCurrent.getAsBoolean() && !worker.isInterrupted();
            BooleanSupplier startupOwned = () -> generationOwned.getAsBoolean()
                && lease.owns(db.getParent()) && binding.isCurrent();
            BooleanSupplier current = () -> startupOwned.getAsBoolean() && grant.authorized();
            var sql = sqlReceipts ? DrawerSqlMaintenance.open(factory, db, grant.authorization(), current) : null;
            int resumed = sql == null ? 0 : sql.pass().changes().size();
            var work = new DrawerTexturePassDriver.Work<DrawerTextureCandidateReview.Reviewed>() {
                private int notTarget;
                private final List<DrawerTextureRowUpdate.Change> committed = new ArrayList<>();
                private String baseline;

                @Override
                public DrawerTexturePassDriver.Batch<DrawerTextureCandidateReview.Reviewed> review() throws Exception {
                    var snapshot = sql == null
                        ? DrawerTextureReviewSnapshot.capturePass(factory, lease, grant.supplier(), generationOwned, db,
                            grant.authorization(), baseline, committed)
                        : DrawerTextureReviewSnapshot.captureSqlPass(factory, lease, grant.supplier(), generationOwned, db,
                            sql.pass());
                    if (baseline == null) baseline = snapshot.fingerprint();
                    var preparation = primary(schedule, snapshot, () -> new DrawerTextureCandidateReview.Preparation(snapshot, grant));
                    DrawerTextureCandidateReview.Reviewed reviewed;
                    do {
                        reviewed = primary(schedule, snapshot, preparation::step);
                        preparation.reportCompletedBatches();
                    } while (reviewed == null);
                    var coverage = Objects.requireNonNull(reviewed.coverage());
                    List<Integer> ids = reviewed.changes().stream().map(change -> Integer.valueOf(change.id())).toList();
                    if (coverage.selected() != ids.size()) throw new SQLException("Drawer review selection differs from proof");
                    int unresolved = coverage.unclassified() + coverage.protectedConflicts()
                        + coverage.deferred() + coverage.failed();
                    return new DrawerTexturePassDriver.Batch<>(reviewed, ids, coverage.scanned(), coverage.remaining(), unresolved);
                }

                @Override
                public void commitAndArchive(DrawerTexturePassDriver.Batch<DrawerTextureCandidateReview.Reviewed> batch)
                    throws SQLException, IOException {
                    if (sql != null) {
                        sql.commit(batch.proof());
                        return;
                    }
                    DrawerTextureTransaction.migrateReviewed(factory, batch.proof());
                    DrawerTextureTransaction.archiveReviewed(factory, batch.proof());
                    committed.addAll(batch.proof().changes());
                }

                @Override
                public void complete(DrawerTexturePassDriver.Batch<DrawerTextureCandidateReview.Reviewed> empty)
                    throws Exception {
                    var proof = empty.proof();
                    var snapshot = proof.snapshot();
                    if (!proof.changes().isEmpty() || !proof.coverage().fullySelected()) {
                        throw new SQLException("Drawer final verification is incomplete");
                    }
                    // Only the final complete scan counts. Each batch scans the same ledger.
                    notTarget = proof.coverage().notTarget();
                    if (sql != null) {
                        sql.finish(proof, startupOwned, grant);
                        return;
                    }
                    DrawerTextureStartupGuard.requireClear(db.getParent());
                    try (var connection = DrawerDatabaseConnection.verifyOpened(factory.open(), db, snapshot::owned)) {
                        connection.setAutoCommit(false);
                        snapshot.requireCurrent(connection);
                        connection.rollback();
                    }
                    DrawerTextureStartupGuard.requireClear(db.getParent());
                    if (grant.isItemUpdate()) {
                        // The core pending marker is the only durable pointer to the item checkpoint.
                        // Finish all addon work while it still exists, as on the SQL backend.
                        finishItemFiles(current, () -> verifyFinalLedger(factory, db, current, snapshot.fingerprint()),
                            () -> fence.retire(current), grant::complete);
                    } else if (!startupOwned.getAsBoolean() || !snapshot.owned() || !grant.complete()) {
                        throw new IOException("Drawer final authorization lost");
                    }
                    // Completion revokes SQL write authority. Keep the same lease while core
                    // retires its marker; neither a timeout nor a missing API admits gameplay.
                    DrawerTextureRetirementGate.await(grant::isRetirementAcknowledged, startupOwned,
                        System::nanoTime, () -> Thread.sleep(100), TimeUnit.SECONDS.toNanos(30));
                    if (!grant.isItemUpdate()) verifyFinalLedger(factory, db, startupOwned, snapshot.fingerprint());
                }
            };
            int reviewed = resumed + DrawerTexturePassDriver.run(work, current);
            return new Result(reviewed, work.notTarget);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw failure;
        } finally {
            // A completed grant remains verified; every other exit revokes it. No SQL replay.
            grant.close();
        }
    }

    @FunctionalInterface
    interface FileStep {
        void run() throws IOException, SQLException;
    }

    static void finishItemFiles(BooleanSupplier current, FileStep readback, FileStep retireFence,
            BooleanSupplier complete) throws IOException, SQLException {
        if (!current.getAsBoolean()) throw new IOException("Lost drawer owner before final readback");
        readback.run();
        if (!current.getAsBoolean()) throw new IOException("Lost drawer owner before fence retirement");
        retireFence.run();
        if (!current.getAsBoolean() || !complete.getAsBoolean()) {
            throw new IOException("Lost drawer owner before item update completion");
        }
    }

    /** A separate query-only connection must reproduce the final ledger. */
    private static void verifyFinalLedger(DrawerTextureTransaction.ConnectionFactory factory, Path db,
            BooleanSupplier startupOwned, String fingerprint) throws SQLException {
        DrawerTextureStartupGuard.requireClear(db.getParent());
        try (var connection = DrawerDatabaseConnection.verifyOpened(factory.open(), db, startupOwned)) {
            try (var statement = connection.createStatement()) {
                statement.execute("PRAGMA query_only = ON");
                try (var row = statement.executeQuery("PRAGMA query_only")) {
                    if (!row.next() || row.getInt(1) != 1) {
                        throw new SQLException("Drawer retirement readback is not query-only");
                    }
                }
            }
            connection.setAutoCommit(false);
            DrawerTextureAdmission.requireSupported(connection, DrawerRecoveryJournal.pathFor(db.getParent()),
                DrawerTemplateJournal.pathFor(db.getParent()));
            if (!startupOwned.getAsBoolean()
                    || !fingerprint.equals(DrawerTextureReceipt.snapshot(connection, List.of()))) {
                throw new SQLException("Drawer ledger changed during final readback");
            }
            connection.rollback();
        }
        DrawerTextureStartupGuard.requireClear(db.getParent());
        if (!startupOwned.getAsBoolean()) throw new SQLException("Drawer startup ownership lost during final readback");
    }

    private static <T> T primary(Consumer<Runnable> schedule, DrawerTextureReviewSnapshot snapshot, Callable<T> work)
        throws Exception {
        if (!snapshot.owned()) throw new IOException("Drawer review ownership lost before scheduling");
        var result = new CompletableFuture<T>();
        schedule.accept(() -> {
            if (result.isDone()) return;
            try {
                if (!Bukkit.isPrimaryThread() || !snapshot.authorized()) throw new IOException("Drawer review owner unavailable");
                result.complete(work.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        try {
            while (snapshot.owned()) {
                try {
                    T value = result.get(1, TimeUnit.SECONDS);
                    if (!snapshot.owned()) throw new IOException("Drawer review ownership lost after callback");
                    return value;
                } catch (TimeoutException pending) {
                    // No progress report for an idle or lost callback. The live grant bounds waiting.
                } catch (ExecutionException failure) {
                    if (failure.getCause() instanceof Exception cause) throw cause;
                    if (failure.getCause() instanceof Error cause) throw cause;
                    throw new IOException("Drawer primary callback failed", failure);
                }
            }
            throw new IOException("Drawer review ownership lost while waiting");
        } finally {
            result.cancel(false);
        }
    }
}

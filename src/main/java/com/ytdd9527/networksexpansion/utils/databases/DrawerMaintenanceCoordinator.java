package com.ytdd9527.networksexpansion.utils.databases;

import com.ytdd9527.networksexpansion.setup.SetupUtil;
import io.github.sefiraat.networks.Networks;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import org.bukkit.Bukkit;

/**
 * Exclusive, restart-only Networks drawer maintenance startup.
 *
 * <p>No ordinary DataSource, QueryQueue, gameplay listeners, Cargo handlers,
 * menu/tickers or auto-saves are started by this coordinator. A maintenance
 * generation is permanently ineligible for normal runtime; after core retires
 * its exact drawer receipt the operator must fully restart the server.
 *
 * <p>Known exact active and interrupted temporary receipt shapes are
 * independently reclassified against SQL and safely archived with no replay
 * before a new pass. Unrecognized/mixed/foreign/changed receipts remain
 * blocked; stopped-server backups are mandatory before upgrade.
 */
public final class DrawerMaintenanceCoordinator {
    private final Networks owner;
    private final DrawerStartupGeneration generation;
    private final DrawerDatabaseLease lease;
    private final DrawerDatabasePath binding;
    private final Path database;
    private final AtomicReference<Thread> worker = new AtomicReference<>();

    private DrawerMaintenanceCoordinator(Networks owner, DrawerStartupGeneration generation,
            DrawerDatabaseLease lease, DrawerDatabasePath binding, Path database) {
        this.owner = owner;
        this.generation = generation;
        this.lease = lease;
        this.binding = binding;
        this.database = database;
    }

    /**
     * Primary-thread preflight, performed before the normal drawer DB or
     * query queue are opened. A typed PENDING core status automatically selects
     * maintenance-only. An operator may also request it for a first numeric
     * pass, but older/missing/UNAVAILABLE core APIs never authorize SQL work.
     */
    public static DrawerMaintenanceCoordinator enterIfNeeded(
            Networks owner, DrawerStartupGeneration generation, boolean requested,
            Runnable prepareReadOnlyDefinitions) {
        Objects.requireNonNull(prepareReadOnlyDefinitions);
        if (owner == null || generation == null || !owner.isEnabled() || !Bukkit.isPrimaryThread()
                || owner != Networks.getInstance()) {
            throw new IllegalStateException("Networks maintenance startup requires its primary-thread owner");
        }
        final boolean completionPending =
            DrawerMaintenanceCompletionFence.isPending(owner.getDataFolder().toPath());
        final DrawerTextureCoreBridge bridge;
        final DrawerTextureStartupObservation.Status status;
        try {
            var candidate = DrawerTextureCoreBridge.discover(owner);
            if (candidate.isEmpty()) {
                if (requested || completionPending) {
                    throw new IllegalStateException("Core lacks the typed Networks Doctor maintenance API");
                }
                return null; // Older core retains the existing ordinary startup.
            }
            bridge = candidate.get();
            status = bridge.startupObservation();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Networks core maintenance API is incompatible", failure);
        }
        if (!shouldEnterMaintenance(requested || completionPending, status)) return null;
        if (!bridge.supportsRetirementAcknowledgement()) {
            throw new IllegalStateException("Core lacks the Networks drawer retirement acknowledgement contract");
        }
        bridge.requireStartupMaintenanceContract();
        if (!Bukkit.getOnlinePlayers().isEmpty()) {
            throw new IllegalStateException("Networks Doctor maintenance requires a stopped-server, player-free restart");
        }
        if (!generation.enterMaintenanceOnly()) {
            throw new IllegalStateException("Cannot reuse a Networks startup generation for maintenance");
        }

        // Acquire and retain a single cooperative owner before viewing any
        // private database rows. A missing DB is NOT proof of empty drawer stock.
        DrawerDatabaseLease held = null;
        try {
            Path directory = owner.getDataFolder().toPath().toRealPath();
            Path database = directory.resolve("CargoStorageUnits.db");
            if (!Files.isRegularFile(database, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Networks historical private drawer DB is missing; maintenance refused");
            }
            held = DrawerDatabasePath.windows()
                ? DrawerDatabaseLease.acquire(directory, DrawerWindowsFile::identity)
                : DrawerDatabaseLease.acquire(directory);
            DrawerDatabasePath binding = DrawerDatabasePath.capture(database);
            if (!held.owns(directory) || !binding.isCurrent()) {
                throw new IOException("Networks private drawer DB ownership changed before maintenance registration");
            }
            // Refuse unsupported directory durability before registering an owner
            // that could cause core to persist a new pending checkpoint.
            if (useSqlReceipts()) {
                requireNoFileRecovery(directory);
            } else {
                DrawerTextureReceiptFiles.forceDirectory(directory);
            }
            DataSource.prepareTemplateCodec();
            // Protection-only events must be installed before publishing any
            // sterile definition. They stay active until the plugin shuts down.
            Bukkit.getPluginManager().registerEvents(new DrawerMaintenanceProtection(), owner);
            // Only maintenance admission may initialize read-only template inputs.
            prepareReadOnlyDefinitions.run();
            // Prepare the *actual* known Slimefun item IDs via sterile templates.
            // No original machine or add-on integration class is instantiated.
            int count = SetupUtil.setupDoctorMaintenanceDefinitions();
            if (count <= 0 || !generation.isMaintenanceCurrent()) {
                throw new IOException("Networks Doctor has no verified maintenance item definitions");
            }
            var coordinator = new DrawerMaintenanceCoordinator(owner, generation, held, binding, database);
            if (!bridge.register(coordinator::acceptGrant)) {
                throw new IOException("Slimefun Doctor refused the Networks drawer maintenance owner");
            }
            owner.getLogger().warning("Networks sterile Doctor definitions registered: " + count
                    + "; private database lease retained and gameplay disabled.");
            if (completionPending) {
                owner.getLogger().warning("Networks has an unresolved completion receipt. Resume the ORIGINAL "
                    + "Doctor checkpoint; do not confirm a different pass or delete the receipt.");
            }
            return coordinator;
        } catch (IOException | RuntimeException | LinkageError failure) {
            if (held != null) {
                try {
                    held.close();
                } catch (IOException | RuntimeException closeError) {
                    if (closeError != failure) failure.addSuppressed(closeError);
                }
            }
            generation.retireFailed();
            throw new IllegalStateException(
                    "Networks maintenance-only admission refused; preserve private DB and Doctor checkpoint",
                    failure);
        }
    }

    private static boolean useSqlReceipts() {
        return DrawerDatabasePath.windows();
    }

    private static void requireNoFileRecovery(Path directory) throws IOException {
        try {
            DrawerMaintenanceCompletionFence.requireClear(directory);
            DrawerTextureStartupGuard.requireClear(directory);
        } catch (SQLException pending) {
            throw new IOException("File recovery must finish with its original receipt backend", pending);
        }
    }

    /** Pure admission decision. A missing or unavailable typed status never authorizes work. */
    static boolean shouldEnterMaintenance(
            boolean requested, DrawerTextureStartupObservation.Status status) {
        if (status == null || status == DrawerTextureStartupObservation.Status.UNAVAILABLE) {
            throw new IllegalStateException(
                    "Networks core maintenance checkpoint is unavailable; preserve all receipts");
        }
        return requested || status == DrawerTextureStartupObservation.Status.PENDING;
    }

    /** The core invokes this on its primary thread. Return immediately. */
    private void acceptGrant(DrawerTextureCoreBridge.Grant grant) {
        Objects.requireNonNull(grant);
        if (!Bukkit.isPrimaryThread() || !generation.isMaintenanceCurrent()
                || !lease.owns(database.getParent()) || !binding.isCurrent()) {
            grant.close();
            throw new IllegalStateException("Networks drawer maintenance grant is not current");
        }
        if (!grant.supportsRetirementAcknowledgement() || grant.isRetirementAcknowledged()
                || !grant.authorized()) {
            grant.close();
            throw new IllegalStateException("Networks drawer maintenance requires a fresh retirement contract");
        }
        Thread task = new Thread(() -> executeGrant(grant), "Networks-Drawer-Doctor-Maintenance");
        task.setDaemon(true);
        if (!worker.compareAndSet(null, task)) {
            grant.close();
            throw new IllegalStateException("Networks drawer maintenance already claimed this startup");
        }
        try {
            task.start();
        } catch (RuntimeException | Error failure) {
            grant.close();
            throw failure;
        }
    }

    private void executeGrant(DrawerTextureCoreBridge.Grant grant) {
        try {
            if (!generation.isMaintenanceCurrent() || !lease.owns(database.getParent())
                    || !binding.isCurrent()) {
                throw new IOException("Networks maintenance generation or database owner lost");
            }
            // This dedicated factory is intentionally NOT the ordinary
            // DataSource/QueryQueue. All connections are bounded to the one
            // leased database and SQL receipts are checked by the worker.
            // Recheck before recovery: an already retired or revoked grant must
            // not even attempt to archive an existing receipt.
            if (!grant.supportsRetirementAcknowledgement() || grant.isRetirementAcknowledged()
                    || !grant.authorized()) {
                throw new IOException("Networks maintenance grant is no longer fresh");
            }
            boolean sqlReceipts = useSqlReceipts();
            if (sqlReceipts) requireNoFileRecovery(database.getParent());
            else DrawerTextureReceiptFiles.forceDirectory(database.getParent());
            Thread currentWorker = Thread.currentThread();
            java.util.function.BooleanSupplier current = () -> generation.isMaintenanceCurrent()
                    && !currentWorker.isInterrupted() && grant.authorized()
                    && lease.owns(database.getParent()) && binding.isCurrent();
            // File mode needs a separate fence through post-retirement readback.
            // SQL mode commits and verifies its owner state before core completion.
            var completionFence = sqlReceipts ? null : DrawerMaintenanceCompletionFence.arm(
                database, lease, grant.authorization(), current);
            // Back up before the first recovery connection or transaction, even
            // when ordinary startup backups are disabled. Do not prune old receipts.
            Path backup = DrawerDoctorMaintenanceBackup.create(database, lease, current);
            owner.getLogger().warning("Verified independent Networks Doctor drawer backup: " + backup);
            if (!current.getAsBoolean()) throw new IOException("Drawer owner lost before opening maintenance SQL");
            Class.forName("org.sqlite.JDBC");
            DrawerTextureTransaction.ConnectionFactory factory = () -> {
                if (!generation.isMaintenanceCurrent() || currentWorker.isInterrupted()
                        || !lease.owns(database.getParent()) || !binding.isCurrent()) {
                    throw new SQLException("Drawer maintenance connection ownership lost");
                }
                // Existing database only, including the independent readback
                // after grant retirement; never create a replacement database.
                return DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString() + "?mode=rw");
            };
            if (!sqlReceipts && DrawerMaintenanceRecovery.reconcileActive(
                    factory, lease,
                    current, database, grant.authorization())) {
                owner.getLogger().warning("Networks resumed an exact before/after drawer receipt "
                        + "without replaying SQL; new review starts from verified saved rows.");
            }
            var result = DrawerTextureMaintenanceRun.execute(
                    factory,
                    lease, database, grant,
                    callback -> Bukkit.getScheduler().runTask(owner, callback),
                    generation::isMaintenanceCurrent, sqlReceipts, completionFence);
            if (completionFence != null && !grant.isItemUpdate()) {
                completionFence.retire(() -> generation.isMaintenanceCurrent()
                    && !currentWorker.isInterrupted() && grant.isRetirementAcknowledged());
            }
            if (grant.isItemUpdate()) {
                owner.getLogger().warning("Networks private drawer item update Doctor verified " + result.reviewed()
                        + " template(s). NOT_TARGET exclusions " + result.notTarget()
                        + ". Gameplay remains OFF until a full stopped-server restart.");
            } else {
                owner.getLogger().warning("Networks private drawer numeric Doctor verified " + result.reviewed()
                        + " template(s). Gameplay remains OFF until a full stopped-server restart.");
            }
        } catch (Exception | LinkageError failure) {
            owner.getLogger().log(Level.SEVERE,
                    "Networks private drawer maintenance was NOT verified. "
                            + "Preserve its SQLite files, receipts, and Slimefun Doctor backup; "
                            + "do not enable ordinary startup until the original checkpoint is reconciled.",
                    failure);
            try {
                grant.close();
            } catch (RuntimeException | Error ignored) {
                // Keep the original failure and all durable receipts.
            }
        }
    }

    /** Only on disable, after the generation is retired. Never close over a running worker. */
    public void stopAndClose() {
        generation.retireStopping();
        Thread pending = worker.get();
        if (pending != null && pending.isAlive()) {
            pending.interrupt();
            try {
                pending.join(15_000L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            if (pending.isAlive()) {
                owner.getLogger().severe("Networks maintenance SQL worker did not stop; "
                        + "keeping its DB lease held until process exit. Preserve receipts.");
                return;
            }
        }
        try {
            lease.close();
        } catch (IOException | RuntimeException failure) {
            owner.getLogger().log(Level.SEVERE,
                    "Networks private drawer lease could not be closed; full restart required", failure);
        }
    }
}

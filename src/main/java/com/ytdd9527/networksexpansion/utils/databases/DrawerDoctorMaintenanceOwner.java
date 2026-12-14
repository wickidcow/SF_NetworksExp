package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * The actual optional core registration and one-shot grant-to-worker dispatch.
 * Install only from a separately sealed pre-hydration startup, not from an
 * admitted runtime. The caller must hold gameplay and item/menu/ticker
 * admission closed until the success callback has finished ordinary startup.
 */
final class DrawerDoctorMaintenanceOwner implements AutoCloseable {
    private enum State { WAITING, RUNNING, READY, DELIVERING, COMPLETE, CLOSED }

    @FunctionalInterface
    interface Work {
        DrawerTextureHydrationHandoff run(DrawerTextureCoreBridge.Grant grant,
            Consumer<Runnable> primary) throws Exception;
    }

    @FunctionalInterface
    interface Hydration {
        void start(DrawerTextureHydrationHandoff handoff) throws Exception;
    }

    private final DrawerDoctorLifecycle lifecycle;
    private final BooleanSupplier primaryThread;
    private final Consumer<Runnable> primary;
    private final Work work;
    private final Hydration hydration;
    private final Consumer<Throwable> failure;
    private final Logger logger;
    private State state = State.WAITING;
    private DrawerTextureCoreBridge.Grant grant;
    private Thread worker;
    private DrawerTextureHydrationHandoff ready;

    DrawerDoctorMaintenanceOwner(DrawerDoctorLifecycle lifecycle, BooleanSupplier primaryThread,
            Consumer<Runnable> primary, Work work, Hydration hydration, Consumer<Throwable> failure, Logger logger) {
        this.lifecycle = Objects.requireNonNull(lifecycle);
        this.primaryThread = Objects.requireNonNull(primaryThread);
        this.primary = Objects.requireNonNull(primary);
        this.work = Objects.requireNonNull(work);
        this.hydration = Objects.requireNonNull(hydration);
        this.failure = Objects.requireNonNull(failure);
        this.logger = Objects.requireNonNull(logger);
    }

    /** Register the real worker callback only against an unopened drawer lifecycle. */
    static DrawerDoctorMaintenanceOwner register(Plugin plugin, DrawerDoctorLifecycle lifecycle,
            Hydration hydration, Consumer<Throwable> failure) throws ReflectiveOperationException {
        lifecycle.requireUnopenedForMaintenance();
        var bridge = DrawerTextureCoreBridge.discover(plugin).orElseThrow(
            () -> new IllegalStateException("Slimefun Doctor does not advertise the numeric drawer API"));
        bridge.requireStartupMaintenanceContract();
        Path directory = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        Logger log = plugin.getLogger();
        var owner = new DrawerDoctorMaintenanceOwner(lifecycle,
            () -> Bukkit.isPrimaryThread() && plugin.isEnabled()
                && Bukkit.getPluginManager().getPlugin("Networks") == plugin,
            task -> Bukkit.getScheduler().runTask(plugin, task),
            (grant, primary) -> migrate(directory, lifecycle, grant, primary, log),
            hydration, failure, log);
        try {
            if (!bridge.register(owner::accept)) {
                throw new IllegalStateException("Slimefun Doctor refused the Networks maintenance owner");
            }
            return owner;
        } catch (RuntimeException | Error rejected) {
            owner.close();
            throw rejected;
        }
    }

    private static DrawerTextureHydrationHandoff migrate(Path directory, DrawerDoctorLifecycle lifecycle,
            DrawerTextureCoreBridge.Grant grant, Consumer<Runnable> primary, Logger logger) throws Exception {
        if (!directory.equals(directory.toRealPath())) throw new IOException("Aliased Networks data directory");
        Path database = directory.resolve("CargoStorageUnits.db");
        var binding = DrawerDatabasePath.capture(database);
        var lease = DrawerDatabaseLease.acquire(directory);
        // On an uncertain JDBC or receipt failure, deliberately retain this
        // lease in the process-wide registry until shutdown. Never reopen a
        // failed instance, even if a worker or JDBC close threw.
        BooleanSupplier current = () -> !Thread.currentThread().isInterrupted()
            && lifecycle.state() == DrawerDoctorLifecycle.State.SEALED
            && grant.authorized() && lease.owns(directory) && binding.isCurrent(database);
        Path backup = DrawerDoctorMaintenanceBackup.create(database, lease, current);
        logger.info("Verified Networks Doctor drawer backup: " + backup.getFileName());
        if (!current.getAsBoolean()) throw new IOException("Drawer owner lost before opening maintenance SQL");
        Class.forName("org.sqlite.JDBC");
        return DrawerTextureMaintenanceRun.executeForStartup(() -> {
            if (!lease.owns(directory) || !binding.isCurrent(database)
                    || Thread.currentThread().isInterrupted()) {
                throw new SQLException("Drawer maintenance connection ownership lost");
            }
            // Existing database only: never create an empty replacement.
            return DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString() + "?mode=rw");
        }, lease, database, grant, primary, lifecycle);
    }

    synchronized void accept(DrawerTextureCoreBridge.Grant issued) {
        if (!primaryThread.getAsBoolean() || state != State.WAITING || !issued.authorized()
                || !issued.supportsRetirementAcknowledgement() || issued.isRetirementAcknowledged()) {
            throw new IllegalStateException("Networks drawer grant is stale, duplicate or not on the owner thread");
        }
        lifecycle.requireUnopenedForMaintenance();
        grant = issued;
        state = State.RUNNING;
        worker = new Thread(() -> execute(issued), "Networks-Doctor-drawers");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException | Error rejected) {
            state = State.CLOSED;
            lifecycle.revoke();
            issued.close();
            throw rejected;
        }
    }

    private void execute(DrawerTextureCoreBridge.Grant issued) {
        DrawerTextureHydrationHandoff result = null;
        try {
            result = Objects.requireNonNull(work.run(issued, this::scheduleReview));
            synchronized (this) {
                if (state != State.RUNNING || lifecycle.state() != DrawerDoctorLifecycle.State.MAINTENANCE_VERIFIED
                        || !issued.isRetirementAcknowledged()) {
                    throw new IOException("Networks Doctor worker result lost its startup owner");
                }
                ready = result;
                result = null;
                state = State.READY;
            }
            primary.accept(this::deliver);
        } catch (Exception | Error failed) {
            if (result != null) closeHandoff(result);
            fail(failed);
        }
    }

    private void scheduleReview(Runnable task) {
        synchronized (this) {
            if (state != State.RUNNING) throw new IllegalStateException("Drawer review worker is no longer current");
        }
        primary.accept(() -> {
            synchronized (this) {
                if (state != State.RUNNING) return;
            }
            if (!primaryThread.getAsBoolean()) {
                fail(new IllegalStateException("Drawer review callback is not on the current primary owner"));
                return;
            }
            task.run();
        });
    }

    private void deliver() {
        DrawerTextureHydrationHandoff handoff;
        synchronized (this) {
            if (state != State.READY) return;
            handoff = ready;
            ready = null;
            state = State.DELIVERING;
        }
        try (handoff) {
            if (!primaryThread.getAsBoolean()
                    || lifecycle.state() != DrawerDoctorLifecycle.State.MAINTENANCE_VERIFIED) {
                throw new IllegalStateException("Drawer hydration callback is not on the current primary owner");
            }
            hydration.start(handoff);
            if (!handoff.isClaimed() || lifecycle.state() != DrawerDoctorLifecycle.State.GAMEPLAY_ADMITTED) {
                throw new IllegalStateException("Verified drawer startup did not consume the handoff and admit gameplay");
            }
            synchronized (this) {
                if (state != State.DELIVERING) throw new IllegalStateException("Drawer startup was revoked");
                state = State.COMPLETE;
            }
        } catch (Exception | Error failed) {
            fail(failed);
        }
    }

    private void fail(Throwable cause) {
        boolean notify = cancel();
        logger.log(Level.SEVERE, "Networks Doctor drawer startup refused; preserve its database and receipts.", cause);
        if (!notify) return;
        try {
            primary.accept(() -> {
                if (primaryThread.getAsBoolean()) failure.accept(cause);
            });
        } catch (RuntimeException | Error rejected) {
            logger.log(Level.SEVERE, "Networks Doctor failure callback rejected; gameplay remains sealed.", rejected);
        }
    }

    private boolean cancel() {
        DrawerTextureHydrationHandoff handoff;
        DrawerTextureCoreBridge.Grant issued;
        Thread running;
        synchronized (this) {
            if (state == State.CLOSED) return false;
            state = State.CLOSED;
            lifecycle.revoke();
            handoff = ready;
            ready = null;
            issued = grant;
            running = worker;
        }
        if (issued != null) {
            try {
                issued.close();
            } catch (RuntimeException | Error failed) {
                logger.log(Level.SEVERE, "Could not revoke Networks Doctor grant", failed);
            }
        }
        if (running != null && running != Thread.currentThread()) running.interrupt();
        if (handoff != null) closeHandoff(handoff);
        return true;
    }

    private void closeHandoff(DrawerTextureHydrationHandoff handoff) {
        try {
            handoff.close();
        } catch (IOException | RuntimeException failed) {
            logger.log(Level.SEVERE, "Could not release unclaimed Networks Doctor owner; restart required.", failed);
        }
    }

    /** Plugin disable cancels the live grant and any unclaimed result. Never wait on the main thread. */
    @Override public void close() {
        cancel();
    }
}

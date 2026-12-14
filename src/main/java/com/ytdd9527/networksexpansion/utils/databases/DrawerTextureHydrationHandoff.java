package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Single-use transfer of the SAME exclusive drawer lease after a verified,
 * acknowledged Doctor maintenance pass. No SQL authority is conveyed.
 * Until claim, the worker's caller must own and close this token on abandonment.
 */
final class DrawerTextureHydrationHandoff implements AutoCloseable {
    private final DrawerDoctorLifecycle lifecycle;
    private final DrawerDatabaseLease lease;
    private final Path database;
    private final DrawerDatabasePath binding;
    private final BooleanSupplier retired;
    private boolean consumed;
    private boolean abandoned;

    private DrawerTextureHydrationHandoff(DrawerDoctorLifecycle lifecycle, DrawerDatabaseLease lease,
            Path database, DrawerDatabasePath binding, BooleanSupplier retired) {
        this.lifecycle = Objects.requireNonNull(lifecycle);
        this.lease = Objects.requireNonNull(lease);
        this.database = Objects.requireNonNull(database);
        this.binding = Objects.requireNonNull(binding);
        this.retired = Objects.requireNonNull(retired);
    }

    // Called only after the maintenance worker's final ledger readback and
    // retirement acknowledgement. Test fixtures exercise this boundary separately.
    static DrawerTextureHydrationHandoff afterRetirement(DrawerDoctorLifecycle lifecycle,
            DrawerDatabaseLease lease, Path database, DrawerDatabasePath binding,
            BooleanSupplier retired) throws IOException, SQLException {
        var token = new DrawerTextureHydrationHandoff(lifecycle, lease, database, binding, retired);
        if (lifecycle.state() != DrawerDoctorLifecycle.State.MAINTENANCE_RUNNING) {
            throw new IOException("Drawer maintenance lifecycle is not current");
        }
        token.requireCurrent();
        lifecycle.maintenanceVerified();
        return token;
    }

    // Only DataSource startup claims this token. A different owner/path cannot
    // consume it. Any changed recovery evidence prevents hydration.
    synchronized DrawerDatabaseLease claim(DrawerDoctorLifecycle current, Path dataDirectory)
            throws IOException, SQLException {
        if (consumed || abandoned || current != lifecycle
                || !database.getParent().equals(dataDirectory.toRealPath())
                || lifecycle.state() != DrawerDoctorLifecycle.State.MAINTENANCE_VERIFIED) {
            throw new IOException("Drawer hydration handoff is stale, consumed or for another owner");
        }
        try {
            requireCurrent();
            lifecycle.beginVerifiedDatabaseStartup();
            consumed = true;
            return lease;
        } catch (IOException | SQLException | RuntimeException | Error failure) {
            lifecycle.revoke();
            throw failure;
        }
    }

    synchronized boolean isClaimed() {
        return consumed;
    }

    private void requireCurrent() throws IOException, SQLException {
        if (!retired.getAsBoolean() || !lease.owns(database.getParent()) || !binding.isCurrent(database)) {
            throw new IOException("Drawer retirement or exclusive database ownership is not verified");
        }
        DrawerTextureStartupGuard.requireClear(database.getParent());
        requireAbsent(DrawerRecoveryJournal.pathFor(database.getParent()));
        requireAbsent(DrawerTemplateJournal.pathFor(database.getParent()));
        if (!retired.getAsBoolean() || !lease.owns(database.getParent()) || !binding.isCurrent(database)) {
            throw new IOException("Drawer ownership changed while checking recovery receipts");
        }
    }

    private static void requireAbsent(Path journal) throws SQLException {
        if (!Files.notExists(journal, LinkOption.NOFOLLOW_LINKS)
                || !Files.notExists(journal.resolveSibling(journal.getFileName() + ".tmp"),
                    LinkOption.NOFOLLOW_LINKS)) {
            throw new SQLException("Drawer hydration refused: recovery journal reappeared or is inaccessible");
        }
    }

    @Override
    public synchronized void close() throws IOException {
        // Once transferred, ONLY DataSource may close this lease. Before
        // transfer, abandoning the token permanently seals the lifecycle.
        if (consumed) return;
        abandoned = true;
        lifecycle.revoke();
        lease.close();
    }
}

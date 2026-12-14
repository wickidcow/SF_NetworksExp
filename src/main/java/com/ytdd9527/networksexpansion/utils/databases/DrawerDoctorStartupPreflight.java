package com.ytdd9527.networksexpansion.utils.databases;

import java.util.Objects;
import java.util.Optional;
import org.bukkit.plugin.Plugin;

/**
 * Refuse to hydrate the private drawer database while a Slimefun Doctor numeric
 * migration checkpoint is unresolved. This is a read-only startup interlock,
 * NOT a migration owner, callback registration or evidence of drawer repair.
 *
 * The owner must not recover by deleting a checkpoint or by switching back to
 * an older Networks JAR while a numeric pass is pending.
 */
public final class DrawerDoctorStartupPreflight {

    /** Exact three-state core observation; NOT authorization to mutate drawer contents. */
    enum MaintenanceStatus {
        NO_PENDING_CHECKPOINT, PENDING, UNAVAILABLE
    }

    @FunctionalInterface
    interface Probe {
        Optional<MaintenanceStatus> inspect() throws ReflectiveOperationException;
    }

    private DrawerDoctorStartupPreflight() {
    }

    /** Must run on the server's owning thread, before any drawer database/queue opens. */
    public static void requireNoPendingCheckpoint(Plugin owner) {
        Objects.requireNonNull(owner, "Networks owner");
        requireNoPendingCheckpoint(() -> DrawerTextureCoreBridge.discover(owner)
            .map(DrawerTextureCoreBridge::observeMaintenanceStatus));
    }

    /** Pure policy: absent is an older core; errors or a pending v84 marker refuse startup. */
    static void requireNoPendingCheckpoint(Probe probe) {
        Objects.requireNonNull(probe, "Doctor pending-checkpoint probe");
        final Optional<MaintenanceStatus> result;
        try {
            result = Objects.requireNonNull(probe.inspect(), "Doctor checkpoint status");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            throw new IllegalStateException(
                "Networks cannot establish the Slimefun Doctor drawer recovery state. "
                    + "Private drawer database startup is refused; preserve its original backups and receipts.",
                failure);
        }
        if (result.isEmpty() || result.get() == MaintenanceStatus.NO_PENDING_CHECKPOINT) {
            // Missing on old cores: no v84 drawer contract was advertised. This
            // does NOT claim repair ownership or permit a future numeric sweep.
            return;
        }
        if (result.get() == MaintenanceStatus.PENDING) {
            throw new IllegalStateException(
                "Slimefun Doctor has a pending Networks drawer recovery checkpoint. "
                    + "Private drawer database startup is refused until a paired, qualified Networks owner "
                    + "recovers the same checkpoint. Preserve all drawer database and Doctor receipt files.");
        }
        throw new IllegalStateException(
            "Slimefun Doctor Networks drawer checkpoint status is UNAVAILABLE. "
                + "Private drawer database startup is refused; preserve the original backups and receipts.");
    }
}

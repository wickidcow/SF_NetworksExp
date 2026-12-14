package com.ytdd9527.networksexpansion.utils.databases;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import static com.ytdd9527.networksexpansion.utils.databases.DrawerDoctorStartupPreflight.MaintenanceStatus.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DrawerDoctorStartupPreflightTest {

    @Test void noPublishedCoreApiIsNotARepairGrant() {
        assertDoesNotThrow(() -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(Optional::empty));
    }

    @Test void explicitClearCoreCheckpointPermitsOrdinaryStartupOnly() {
        assertDoesNotThrow(() ->
            DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> Optional.of(NO_PENDING_CHECKPOINT)));
    }

    @Test void unfinishedCoreCheckpointRefusesDatabaseBeforeHydration() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> Optional.of(PENDING)));
        assertTrue(failure.getMessage().contains("pending Networks drawer recovery"));
        assertTrue(failure.getMessage().contains("preserve") || failure.getMessage().contains("Preserve"));
    }

    @Test void unavailableCoreStatusCannotMasqueradeAsNoPendingCheckpoint() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> Optional.of(UNAVAILABLE)));
        assertTrue(failure.getMessage().contains("UNAVAILABLE"));
    }

    @Test void partialOrUnreadableCoreContractFailsClosed() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> {
                throw new NoSuchMethodException("incompatible owner interface");
            }));
        assertInstanceOf(NoSuchMethodException.class, failure.getCause());
    }

    @Test void unexpectedRuntimeErrorCannotBecomeClear() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> {
                throw new IllegalArgumentException("invalid checkpoint");
            }));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
    }

    @Test void classLinkageFailureCannotBecomeClear() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> {
                throw new NoClassDefFoundError("missing shared Doctor class");
            }));
        assertInstanceOf(NoClassDefFoundError.class, failure.getCause());
    }

    @Test void nullObservationFailsClosed() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
            () -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> null));
        assertNotNull(failure.getCause());
    }

    @Test void checkpointObservedExactlyOnce() {
        AtomicInteger calls = new AtomicInteger();
        assertDoesNotThrow(() -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint(() -> {
            calls.incrementAndGet();
            return Optional.of(NO_PENDING_CHECKPOINT);
        }));
        assertEquals(1, calls.get());
    }

    @Test void nullProbeCannotSilentlyPass() {
        assertThrows(NullPointerException.class,
            () -> DrawerDoctorStartupPreflight.requireNoPendingCheckpoint((DrawerDoctorStartupPreflight.Probe) null));
    }
}

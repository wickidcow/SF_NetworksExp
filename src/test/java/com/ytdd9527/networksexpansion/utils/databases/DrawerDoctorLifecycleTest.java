package com.ytdd9527.networksexpansion.utils.databases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DrawerDoctorLifecycleTest {
    @Test void cleanStartupRequiresOrderedCheckpointDatabaseAndGameplay() {
        var gate = new DrawerDoctorLifecycle();
        assertEquals(DrawerDoctorLifecycle.State.SEALED, gate.state());
        gate.checkpointClear();
        gate.beginDatabaseStartup();
        gate.requireDatabaseStarting();
        gate.admitGameplay();
        assertEquals(DrawerDoctorLifecycle.State.GAMEPLAY_ADMITTED, gate.state());
    }

    @Test void databaseCannotOpenWithoutDoctorObservation() {
        var gate = new DrawerDoctorLifecycle();
        assertThrows(IllegalStateException.class, gate::beginDatabaseStartup);
        assertThrows(IllegalStateException.class, gate::requireDatabaseStarting);
        assertEquals(DrawerDoctorLifecycle.State.SEALED, gate.state());
    }

    @Test void duplicateCheckpointOrDuplicateDatabaseStartupAreRejected() {
        var gate = new DrawerDoctorLifecycle();
        gate.checkpointClear();
        assertThrows(IllegalStateException.class, gate::checkpointClear);
        gate.beginDatabaseStartup();
        assertThrows(IllegalStateException.class, gate::beginDatabaseStartup);
    }

    @Test void gameplayCannotBeginBeforeDatabaseRecovery() {
        var gate = new DrawerDoctorLifecycle();
        assertThrows(IllegalStateException.class, gate::admitGameplay);
        gate.checkpointClear();
        assertThrows(IllegalStateException.class, gate::admitGameplay);
    }

    @Test void liveDatabaseIsNeverQuiescentMaintenance() {
        var gate = new DrawerDoctorLifecycle();
        gate.checkpointClear();
        assertThrows(IllegalStateException.class, gate::requireUnopenedForMaintenance);
        gate.beginDatabaseStartup();
        assertThrows(IllegalStateException.class, gate::requireUnopenedForMaintenance);
        gate.admitGameplay();
        assertThrows(IllegalStateException.class, gate::requireUnopenedForMaintenance);
    }

    @Test void firstUnopenedStateStillDoesNotIssueAnyDoctorGrant() {
        var gate = new DrawerDoctorLifecycle();
        gate.requireUnopenedForMaintenance();
        assertEquals(DrawerDoctorLifecycle.State.SEALED, gate.state());
    }

    @Test void revocationCannotBeUndoneByStaleCallbacks() {
        var gate = new DrawerDoctorLifecycle();
        gate.checkpointClear();
        gate.beginDatabaseStartup();
        gate.revoke();
        assertEquals(DrawerDoctorLifecycle.State.REVOKED, gate.state());
        assertThrows(IllegalStateException.class, gate::requireDatabaseStarting);
        assertThrows(IllegalStateException.class, gate::admitGameplay);
        assertThrows(IllegalStateException.class, gate::checkpointClear);
        assertThrows(IllegalStateException.class, gate::beginDatabaseStartup);
        assertThrows(IllegalStateException.class, gate::requireUnopenedForMaintenance);
    }

    @Test void revocationIsTerminalAfterGameplayAdmission() {
        var gate = new DrawerDoctorLifecycle();
        gate.checkpointClear();
        gate.beginDatabaseStartup();
        gate.admitGameplay();
        gate.revoke();
        assertThrows(IllegalStateException.class, gate::beginDatabaseStartup);
        assertEquals(DrawerDoctorLifecycle.State.REVOKED, gate.state());
    }

    @Test void errorReportsCurrentStateWithoutReopening() {
        var gate = new DrawerDoctorLifecycle();
        gate.checkpointClear();
        var ex = assertThrows(IllegalStateException.class, gate::requireDatabaseStarting);
        assertTrue(ex.getMessage().contains("CHECKPOINT_CLEAR"));
        assertTrue(ex.getMessage().contains("preserve database and Doctor receipts"));
    }
}

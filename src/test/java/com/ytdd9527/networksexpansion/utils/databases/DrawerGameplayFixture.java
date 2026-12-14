package com.ytdd9527.networksexpansion.utils.databases;

import io.github.sefiraat.networks.Networks;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Models an already hydrated ordinary runtime at the plugin/SQL boundary.
 * The actual drawer admission predicate, generation transitions, item
 * transfers and receipt assertions remain production code. No SQL is opened
 * and this fixture is never included in the distributed JAR.
 */
public final class DrawerGameplayFixture {
    private DrawerGameplayFixture() {}

    public static DrawerStartupGeneration admit(MockedStatic<Networks> networks) {
        var generation = new DrawerStartupGeneration();
        assertTrue(generation.beginOrdinaryDatabaseStartup());
        assertTrue(generation.claimOrdinaryDatabaseOpen());
        assertTrue(generation.publishDatabaseRuntime());
        networks.when(Networks::isDrawerRuntimeActive).thenAnswer(call -> generation.isRuntimeActive());
        readySource(networks);
        assertFalse(DataSource.isDrawerStorageUnavailable());
        return generation;
    }

    /** Substitute only the SQL readiness observation for an isolated gameplay test. */
    public static DataSource readySource(MockedStatic<Networks> networks) {
        DataSource source = mock(DataSource.class);
        when(source.isDrawerRuntimeReady()).thenReturn(true);
        when(source.isQuarantined()).thenReturn(false);
        networks.when(Networks::getDataSource).thenReturn(source);
        return source;
    }
}

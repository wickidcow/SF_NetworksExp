package com.ytdd9527.networksexpansion.utils.databases;

import com.balugaq.netex.api.data.StorageUnitData;
import com.balugaq.netex.api.enums.StorageUnitType;
import io.github.sefiraat.networks.Networks;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DrawerLifecycleAdmissionTest {
    private final DataSource source = mock(DataSource.class);
    private final World world = mock(World.class);
    private final Location before = new Location(world, 1, 64, 1);
    private final Location after = new Location(world, 2, 64, 1);
    private MockedStatic<Networks> networks;

    @BeforeEach
    void setUp() {
        DataStorage.clearRuntimeCache();
        networks = mockStatic(Networks.class);
        networks.when(Networks::getDataSource).thenReturn(source);
        when(world.getUID()).thenReturn(new UUID(0, 1));
    }

    @AfterEach
    void tearDown() {
        DataStorage.clearRuntimeCache();
        networks.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"withdrawalPreparing", "sourceTransferActive", "sourceTransferUnverified"})
    void publicDatabaseFacadeCannotBypassOwnerAdmission(String fieldName) throws Exception {
        StorageUnitData owner = installOwner(7);
        Field field = StorageUnitData.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.setBoolean(owner, true);
        requestChanges(7);
        assertOriginal(owner);
        verify(source, never()).updateContainer(anyInt(), anyString(), anyString());
    }

    @Test
    void quarantineRejectsLoadedAndColdWrites() throws Exception {
        StorageUnitData owner = installOwner(7);
        when(source.isQuarantined()).thenReturn(true);
        requestChanges(7);
        requestChanges(8);
        assertOriginal(owner);
        verify(source, never()).updateContainer(anyInt(), anyString(), anyString());
    }

    @Test
    void healthyOwnerPublishesEachChangedFieldOnceAndNoOpPublishesNothing() throws Exception {
        StorageUnitData owner = installOwner(7);
        requestChanges(7);
        requestChanges(7);
        assertFalse(owner.isPlaced());
        assertEquals(StorageUnitType.MINI, owner.getSizeType());
        assertEquals(after, owner.getLastLocation());
        verify(source, times(1)).updateContainer(7, "IsPlaced", "0");
        verify(source, times(1)).updateContainer(7, "SizeType", String.valueOf(StorageUnitType.MINI.ordinal()));
        verify(source, times(1)).updateContainer(7, "LastLocation", DataStorage.formatLocation(after));
    }

    @Test
    void queueRejectionLeavesAllCachedMetadataUnchanged() throws Exception {
        StorageUnitData owner = installOwner(7);
        doThrow(new IllegalStateException("queue rejected")).when(source)
            .updateContainer(anyInt(), anyString(), anyString());
        assertThrows(IllegalStateException.class, () -> owner.setPlaced(false));
        assertThrows(IllegalStateException.class, () -> owner.setSizeType(StorageUnitType.MINI));
        assertThrows(IllegalStateException.class, () -> owner.setLastLocation(after));
        assertOriginal(owner);
    }

    @Test
    void staleOwnerAndUnownedDirectPublicationCannotSubmitSql() throws Exception {
        StorageUnitData oldOwner = installOwner(7);
        StorageUnitData current = installOwner(7);
        assertThrows(IllegalStateException.class, () -> oldOwner.setPlaced(false));
        assertThrows(IllegalStateException.class, () -> oldOwner.setSizeType(StorageUnitType.MINI));
        assertThrows(IllegalStateException.class, () -> oldOwner.setLastLocation(after));
        assertThrows(IllegalStateException.class, () -> DataStorage.persistContainerStatus(current, false));
        assertOriginal(oldOwner);
        assertOriginal(current);
        verify(source, never()).updateContainer(anyInt(), anyString(), anyString());
    }

    @Test
    void knownMissingRowCannotSubmitPlacementMetadata() throws Exception {
        cache().put(7, Optional.empty());
        DataStorage.setContainerLoaded(7);
        requestChanges(7);
        verify(source, never()).updateContainer(anyInt(), anyString(), anyString());
    }

    @Test
    void queuedIdLookupCannotReplaceOwnerHydratedByEarlierLocationRestore() throws Exception {
        QueryQueue queue = mock(QueryQueue.class);
        networks.when(Networks::getQueryQueue).thenReturn(queue);
        var tasks = new java.util.ArrayList<QueuedTask>();
        doAnswer(call -> { tasks.add(call.getArgument(0)); return null; }).when(queue).scheduleQuery(any());
        StorageUnitData owner = new StorageUnitData(7, mock(OfflinePlayer.class), StorageUnitType.TINY,
            true, before.clone(), new ConcurrentHashMap<>());
        StorageUnitData stale = new StorageUnitData(7, mock(OfflinePlayer.class), StorageUnitType.TINY,
            true, before.clone(), new ConcurrentHashMap<>());
        when(source.getIdFromLocation(before)).thenReturn(7);
        when(source.getStorageData(7)).thenReturn(owner, stale);
        DataStorage.restoreFromLocation(before, ignored -> fail("No Bukkit callback in this fixture"));
        DataStorage.requestStorageData(7);
        assertEquals(2, tasks.size());
        assertTrue(tasks.get(0).execute());
        assertSame(owner, DataStorage.getCachedStorageData(7).orElseThrow());
        owner.setPlaced(false);
        assertFalse(tasks.get(1).execute());
        assertSame(owner, DataStorage.getCachedStorageData(7).orElseThrow());
        assertFalse(owner.isPlaced());
        verify(source, times(1)).getStorageData(7);
        verify(source, times(1)).updateContainer(7, "IsPlaced", "0");
    }

    @Test
    void delayedLookupCannotOverwriteOwnerPublishedDuringRead() throws Exception {
        QueryQueue queue = mock(QueryQueue.class);
        networks.when(Networks::getQueryQueue).thenReturn(queue);
        var tasks = new java.util.ArrayList<QueuedTask>();
        doAnswer(call -> { tasks.add(call.getArgument(0)); return null; }).when(queue).scheduleQuery(any());
        StorageUnitData stale = new StorageUnitData(7, mock(OfflinePlayer.class), StorageUnitType.TINY,
            true, before.clone(), new ConcurrentHashMap<>());
        var published = new java.util.concurrent.atomic.AtomicReference<StorageUnitData>();
        when(source.getStorageData(7)).thenAnswer(call -> {
            published.set(installOwner(7));
            return stale;
        });
        DataStorage.requestStorageData(7);
        assertEquals(1, tasks.size());
        assertFalse(tasks.get(0).execute());
        assertSame(published.get(), DataStorage.getCachedStorageData(7).orElseThrow());
        assertTrue(DataStorage.isContainerLoaded(7));
    }

    @Test
    void failedLookupAllowsRetryWithoutPublishingMissingRow() throws Exception {
        QueryQueue queue = mock(QueryQueue.class);
        networks.when(Networks::getQueryQueue).thenReturn(queue);
        var tasks = new java.util.ArrayList<QueuedTask>();
        doAnswer(call -> { tasks.add(call.getArgument(0)); return null; }).when(queue).scheduleQuery(any());
        when(source.getStorageData(7)).thenThrow(new IllegalStateException("injected read failure"))
            .thenReturn(null);
        DataStorage.requestStorageData(7);
        assertThrows(IllegalStateException.class, () -> tasks.get(0).execute());
        assertFalse(DataStorage.isContainerLoaded(7));
        DataStorage.requestStorageData(7);
        assertEquals(2, tasks.size());
        assertFalse(tasks.get(1).execute());
        assertTrue(DataStorage.isContainerLoaded(7));
        assertTrue(DataStorage.getCachedStorageData(7).isEmpty());
        DataStorage.requestStorageData(7);
        assertEquals(2, tasks.size());
        verify(source, times(2)).getStorageData(7);
    }

    private void requestChanges(int id) {
        DataStorage.setContainerStatus(id, false);
        DataStorage.setContainerSizeType(id, StorageUnitType.MINI);
        DataStorage.setContainerLocation(id, after);
    }

    private void assertOriginal(StorageUnitData owner) {
        assertTrue(owner.isPlaced());
        assertEquals(StorageUnitType.TINY, owner.getSizeType());
        assertEquals(before, owner.getLastLocation());
    }

    private StorageUnitData installOwner(int id) throws Exception {
        StorageUnitData owner = new StorageUnitData(id, mock(OfflinePlayer.class), StorageUnitType.TINY,
            true, before.clone(), new ConcurrentHashMap<>());
        cache().put(id, Optional.of(owner));
        DataStorage.setContainerLoaded(id);
        return owner;
    }

    @SuppressWarnings("unchecked")
    private static ConcurrentMap<Integer, Optional<StorageUnitData>> cache() throws Exception {
        Field field = DataStorage.class.getDeclaredField("CACHE");
        field.setAccessible(true);
        return (ConcurrentMap<Integer, Optional<StorageUnitData>>) field.get(null);
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import io.github.sefiraat.networks.Networks;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DrawerAbsentOwnerAdmissionTest {

    @Test
    void absentExpansionDatabaseIsNotAHealthyDrawerOwner() {
        try (MockedStatic<Networks> networks = mockStatic(Networks.class)) {
            networks.when(Networks::getDataSource).thenReturn(null);
            assertTrue(DataSource.isDrawerStorageUnavailable());
            // Preserve historical semantics for the original Networks features:
            // Expansion can be disabled intentionally with no drawer database.
            assertFalse(DataSource.isGameplayQuarantined());
        }
    }

    @Test
    void activeDatabaseAdmitsDrawersButQuarantinedDatabaseRefusesThem() {
        DataSource source = mock(DataSource.class);
        try (MockedStatic<Networks> networks = mockStatic(Networks.class)) {
            networks.when(Networks::getDataSource).thenReturn(source);
            networks.when(Networks::isDrawerRuntimeActive).thenReturn(true);
            when(source.isQuarantined()).thenReturn(false);
            when(source.isDrawerRuntimeReady()).thenReturn(true);
            assertFalse(DataSource.isDrawerStorageUnavailable());
            assertFalse(DataSource.isGameplayQuarantined());
            when(source.isQuarantined()).thenReturn(true);
            assertTrue(DataSource.isDrawerStorageUnavailable());
            assertTrue(DataSource.isGameplayQuarantined());
        }
    }

    @Test
    void unpublishedOrRetiredDatabaseIsNeverAHealthyDrawerOwner() {
        DataSource source = mock(DataSource.class);
        try (MockedStatic<Networks> networks = mockStatic(Networks.class)) {
            networks.when(Networks::getDataSource).thenReturn(source);
            networks.when(Networks::isDrawerRuntimeActive).thenReturn(true);
            when(source.isQuarantined()).thenReturn(false);
            when(source.isDrawerRuntimeReady()).thenReturn(false);
            assertTrue(DataSource.isDrawerStorageUnavailable());
            assertFalse(DataSource.isGameplayQuarantined(),
                "Original Networks features must not inherit expansion-only readiness");
            when(source.isDrawerRuntimeReady()).thenReturn(true);
            assertFalse(DataSource.isDrawerStorageUnavailable());
            when(source.isDrawerRuntimeReady()).thenReturn(false);
            assertTrue(DataSource.isDrawerStorageUnavailable());
        }
    }

    @Test
    void aPublishedSqlInstanceWithoutAnActiveStartupGenerationIsStillQuarantined() {
        DataSource source = mock(DataSource.class);
        try (MockedStatic<Networks> networks = mockStatic(Networks.class)) {
            networks.when(Networks::getDataSource).thenReturn(source);
            when(source.isDrawerRuntimeReady()).thenReturn(true);
            when(source.isQuarantined()).thenReturn(false);
            networks.when(Networks::isDrawerRuntimeActive).thenReturn(false);
            assertTrue(DataSource.isDrawerStorageUnavailable());
            networks.when(Networks::isDrawerRuntimeActive).thenReturn(true);
            assertFalse(DataSource.isDrawerStorageUnavailable());
            networks.when(Networks::isDrawerRuntimeActive).thenReturn(false);
            assertTrue(DataSource.isDrawerStorageUnavailable());
            assertFalse(DataSource.isGameplayQuarantined());
        }
    }

    @Test
    void shutdownAndFailureRetireDrawerAdmissionBeforeCallbacksOrPluginDisable() throws IOException {
        String addon = Files.readString(Path.of("src/main/java/io/github/sefiraat/networks/Networks.java"));
        String disable = section(addon, "public void onDisable()", "private void failStartup(");
        assertTrue(disable.indexOf("owned.retireDrawerGameplayAdmission()")
            < disable.indexOf("LegacyDoctorBridge.unregister(this)"));
        assertTrue(disable.indexOf("owned.retireDrawerGameplayAdmission()")
            < disable.indexOf("queryQueue.shutdown(timeoutMillis)"));
        String failed = section(addon, "private void failStartup(", "private void loadLanguage(");
        assertTrue(failed.indexOf("owned.retireDrawerGameplayAdmission()")
            < failed.indexOf("disablePlugin(this)"));
        String sql = Files.readString(Path.of(
            "src/main/java/com/ytdd9527/networksexpansion/utils/databases/DataSource.java"));
        assertTrue(section(sql, "public synchronized void close()", "private void connect(")
            .contains("retireDrawerGameplayAdmission();"));
        assertTrue(sql.indexOf("drawerRuntimeReady = true;") > sql.indexOf("initCounters();"),
            "Only a fully initialized private SQLite database may admit gameplay");
    }

    @Test
    void placementRefusesBeforeReadingOrChangingTheWorld() throws IOException {
        String body = section("public void onPlace(@NotNull BlockPlaceEvent e)", "public void onBreak(");
        int gate = body.indexOf("if (DataSource.isDrawerStorageUnavailable())");
        int block = body.indexOf("e.getBlock()");
        int cancel = body.indexOf("e.setCancelled(true)");
        int stop = body.indexOf("return;", cancel);
        assertTrue(gate >= 0 && cancel > gate && stop > cancel && stop < block,
            "Placement must refuse before any block, player, or persistence access");
    }

    @Test
    void breakupAndTickerBothRefuseUnownedDrawersBeforeMutation() throws IOException {
        String onBreak = section("public void onBreak(@NotNull BlockBreakEvent e)", "public void preRegister()");
        String onTick = section("private void onTick(@NotNull Block block)", "private void switchLock(");
        assertTrue(onBreak.indexOf("DataSource.isDrawerStorageUnavailable()")
            < onBreak.indexOf("e.getBlock()"));
        assertTrue(onTick.indexOf("DataSource.isDrawerStorageUnavailable()")
            < onTick.indexOf("block.getLocation()"));
    }

    @Test
    void menuAndCargoAdmissionDoNotPublishWhileOwnerIsMissing() throws IOException {
        String source = drawerSource();
        String menu = section(source, "public void newInstance(@NotNull BlockMenu menu", "public boolean canOpen");
        String open = section(source, "public boolean canOpen", "public int[] getSlotsAccessedByItemTransport");
        String insert = section(source, "private static ItemStack insertCargoItem0", "public static ItemStack withdrawCargoItem");
        String withdraw = section(source, "public static ItemStack withdrawCargoItem", "public static int getCargoStoredAmount");
        assertTrue(menu.contains("if (DataSource.isDrawerStorageUnavailable())"));
        assertTrue(menu.contains("menu.lock();"));
        assertTrue(open.contains("!DataSource.isDrawerStorageUnavailable()"));
        assertTrue(insert.contains("if (DataSource.isDrawerStorageUnavailable())"));
        assertTrue(insert.contains("return item.clone();"),
            "Failed cargo deposits must return the full input for rollback");
        assertTrue(withdraw.contains("if (DataSource.isDrawerStorageUnavailable()) return null;"));
    }

    @Test
    void oldInstalledCallbacksAlsoRecheckTheStorageOwner() throws IOException {
        String source = drawerSource();
        assertTrue(section(source, "private static void addClickHandler(", "private static void setVoidExcess(")
            .contains("DataSource.isDrawerStorageUnavailable()"));
        assertTrue(section(source, "public static void requestData(", "private static void addClickHandler(")
            .contains("DataSource.isDrawerStorageUnavailable()"));
        assertTrue(section(source, "public static void update(", "public static boolean contains(")
            .contains("DataSource.isDrawerStorageUnavailable()"));
    }

    private static String section(String start, String end) throws IOException {
        return section(drawerSource(), start, end);
    }

    private static String section(String source, String start, String end) {
        int begin = source.indexOf(start);
        int finish = source.indexOf(end, begin + start.length());
        assertTrue(begin >= 0 && finish > begin,
            "Cannot locate the exact drawer callback boundary: " + start + " / " + end);
        return source.substring(begin, finish);
    }

    private static String drawerSource() throws IOException {
        return Files.readString(Path.of(
            "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/unit/NetworksDrawer.java"));
    }
}

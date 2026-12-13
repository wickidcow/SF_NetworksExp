package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exact startup wiring contract: ordinary addon integrations cannot be
 * constructed before core maintenance selection and verified definitions.
 * Pure policy tests do not require a live Bukkit server or private database.
 */
class DrawerMaintenanceCoordinatorTest {
    @Test
    void pendingCoreCheckpointSelectsMaintenanceAutomatically() {
        assertTrue(DrawerMaintenanceCoordinator.shouldEnterMaintenance(
            false, DrawerTextureStartupObservation.Status.PENDING));
        assertTrue(DrawerMaintenanceCoordinator.shouldEnterMaintenance(
            true, DrawerTextureStartupObservation.Status.PENDING));
    }

    @Test
    void cleanCoreOnlyEntersWhenOperatorExplicitlyOptedIn() {
        assertFalse(DrawerMaintenanceCoordinator.shouldEnterMaintenance(
            false, DrawerTextureStartupObservation.Status.NO_PENDING_CHECKPOINT));
        assertTrue(DrawerMaintenanceCoordinator.shouldEnterMaintenance(
            true, DrawerTextureStartupObservation.Status.NO_PENDING_CHECKPOINT));
    }

    @Test
    void unavailableOrMissingCoreContractCannotAuthorizeAnyMaintenanceSql() {
        assertThrows(IllegalStateException.class, () ->
            DrawerMaintenanceCoordinator.shouldEnterMaintenance(
                true, DrawerTextureStartupObservation.Status.UNAVAILABLE));
        assertThrows(IllegalStateException.class, () ->
            DrawerMaintenanceCoordinator.shouldEnterMaintenance(
                false, DrawerTextureStartupObservation.Status.UNAVAILABLE));
        assertThrows(IllegalStateException.class, () ->
            DrawerMaintenanceCoordinator.shouldEnterMaintenance(false, null));
    }

    @Test
    void startupSelectsMaintenanceBeforeConstructingAnyOrdinaryWorker() throws IOException {
        String source = read("src/main/java/io/github/sefiraat/networks/Networks.java");
        String enable = section(source, "public void onEnable()", "public void onDisable()");
        int inspect = enable.indexOf("DrawerMaintenanceCoordinator.enterIfNeeded(");
        int ordinaryIntegration = enable.indexOf("supportedPluginManager = new SupportedPluginManager()");
        int queryWorker = enable.indexOf("queryQueue = new QueryQueue()");
        int sqlOwner = enable.indexOf("dataSource = new DataSource()");
        int normalSetup = enable.indexOf("SetupUtil.setupAll()");
        int exit = enable.indexOf("return;", inspect);
        assertTrue(inspect > 0 && exit > inspect
            && ordinaryIntegration > exit && queryWorker > exit
            && sqlOwner > exit && normalSetup > exit,
            "Maintenance must return before every ordinary worker, integration and machine setup");
    }

    @Test
    void stopRetiresGenerationAndLeaseBeforeOrdinaryDatabaseShutdown() throws IOException {
        String source = read("src/main/java/io/github/sefiraat/networks/Networks.java");
        String stop = section(source, "public void onDisable()", "private void failStartup(");
        int retire = stop.indexOf("generation.retireStopping()");
        int close = stop.indexOf("maintenance.stopAndClose()");
        int workers = stop.indexOf("queryQueue.shutdown(timeoutMillis)");
        assertTrue(retire >= 0 && close > retire && workers > close);
        assertTrue(stop.contains("if (!wasMaintenanceOnly && configManager != null"));
        assertTrue(section(source, "private void failStartup(", "private void loadLanguage(")
            .contains("generation.retireFailed()"));
    }

    @Test
    void onlyLeasedAndRegisteredSterileDefinitionsMayReceiveCoreGrant() throws IOException {
        String source = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/"
                + "DrawerMaintenanceCoordinator.java");
        String startup = section(source, "public static DrawerMaintenanceCoordinator enterIfNeeded(",
            "/** Pure admission decision.");
        int lease = startup.indexOf("DrawerDatabaseLease.acquire(directory)");
        int identity = startup.indexOf("DrawerDatabasePath.capture(database)");
        int definitions = startup.indexOf("SetupUtil.setupDoctorMaintenanceDefinitions()");
        int register = startup.indexOf("bridge.register(coordinator::acceptGrant)");
        assertTrue(lease >= 0 && identity > lease && definitions > identity && register > definitions);
        assertTrue(startup.contains("Files.isRegularFile(database, LinkOption.NOFOLLOW_LINKS)"));
        assertFalse(startup.contains("new DataSource("));
        assertFalse(startup.contains("new QueryQueue("));
        String grant = section(source, "private void executeGrant(", "/** Only on disable,");
        assertTrue(grant.contains("DrawerTextureMaintenanceRun.execute("));
        assertTrue(grant.indexOf("DrawerMaintenanceRecovery.reconcileActive(") >= 0
            && grant.indexOf("DrawerMaintenanceRecovery.reconcileActive(")
                < grant.indexOf("DrawerTextureMaintenanceRun.execute("),
            "Exact receipt reconciliation must happen before any new migration batch");
        assertTrue(grant.contains("generation::isMaintenanceCurrent"));
        assertFalse(grant.contains("SlimefunItem.register"));
    }

    @Test
    void defaultModeIsOptInAndWarnsToBackupAndRestart() throws IOException {
        String config = read("src/main/resources/config.yml");
        assertTrue(config.contains("doctor-maintenance-only: false"));
        assertTrue(config.contains("stopped-server backup"));
        String source = read("src/main/java/io/github/sefiraat/networks/Networks.java");
        assertTrue(source.contains("getConfig().getBoolean(\"database.doctor-maintenance-only\", false)"));
        assertTrue(source.contains("Ordinary gameplay, Cargo, menus, tickers and automatic saves remain OFF"));
        assertTrue(source.contains("restart before admitting players"));
    }

    private static String read(String file) throws IOException {
        return Files.readString(Path.of(file));
    }

    private static String section(String src, String start, String end) {
        int begin = src.indexOf(start);
        int finish = src.indexOf(end, begin + start.length());
        assertTrue(begin >= 0 && finish > begin, "Missing source control " + start + " / " + end);
        return src.substring(begin, finish);
    }
}

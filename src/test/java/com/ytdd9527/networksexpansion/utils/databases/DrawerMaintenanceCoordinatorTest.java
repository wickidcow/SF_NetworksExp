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
        int playerFree = startup.indexOf("Bukkit.getOnlinePlayers().isEmpty()");
        int protection = startup.indexOf("registerEvents(new DrawerMaintenanceProtection(), owner)");
        assertTrue(playerFree >= 0 && lease > playerFree && identity > lease
            && protection > identity && definitions > protection && register > definitions);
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

    @Test
    void maintenanceSelectionPrecedesNormalConfigAndLanguagePublication() throws IOException {
        String enable = section(read("src/main/java/io/github/sefiraat/networks/Networks.java"),
            "public void onEnable()", "public void onDisable()");
        int inspect = enable.indexOf("DrawerMaintenanceCoordinator.enterIfNeeded(");
        int readOnly = enable.indexOf("loadLanguage(false)");
        int exit = enable.indexOf("return;", inspect);
        assertTrue(inspect >= 0 && readOnly > inspect && exit > readOnly);
        assertTrue(enable.indexOf("ordinaryStartupSelected = true") > exit);
        assertTrue(enable.indexOf("saveDefaultConfig()") > exit);
        assertTrue(enable.indexOf("loadLanguage(true)") > exit);
        assertTrue(enable.indexOf("reloadConfig()") > enable.indexOf("loadLanguage(true)"));
    }

    @Test
    void retirementContractAndDirectoryDurabilityPrecedeReceiptRecovery() throws IOException {
        String source = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/"
                + "DrawerMaintenanceCoordinator.java");
        String startup = section(source, "public static DrawerMaintenanceCoordinator enterIfNeeded(",
            "/** Pure admission decision.");
        int contract = startup.indexOf("!bridge.supportsRetirementAcknowledgement()");
        int force = startup.indexOf("DrawerTextureReceiptFiles.forceDirectory(directory)");
        int prepare = startup.indexOf("prepareReadOnlyDefinitions.run()");
        int definitions = startup.indexOf("SetupUtil.setupDoctorMaintenanceDefinitions()");
        int register = startup.indexOf("bridge.register(coordinator::acceptGrant)");
        assertTrue(contract >= 0 && force > contract && prepare > force
            && definitions > prepare && register > definitions);
        String accept = section(source, "private void acceptGrant(", "private void executeGrant(");
        int fresh = accept.indexOf("!grant.supportsRetirementAcknowledgement()");
        assertTrue(fresh >= 0 && accept.indexOf("new Thread(") > fresh);
        String worker = section(source, "private void executeGrant(", "/** Only on disable,");
        int check = worker.indexOf("!grant.supportsRetirementAcknowledgement()");
        int durable = worker.indexOf("DrawerTextureReceiptFiles.forceDirectory(database.getParent())");
        int jdbc = worker.indexOf("Class.forName(");
        int recovery = worker.indexOf("DrawerMaintenanceRecovery.reconcileActive(");
        int backup = worker.indexOf("DrawerDoctorMaintenanceBackup.create(");
        int arm = worker.indexOf("DrawerMaintenanceCompletionFence.arm(");
        int migrate = worker.indexOf("DrawerTextureMaintenanceRun.execute(");
        int retire = worker.indexOf("completionFence.retire(");
        assertTrue(check >= 0 && durable > check && arm > durable && backup > arm
            && jdbc > backup && recovery > jdbc && migrate > recovery && retire > migrate);
        assertTrue(startup.contains("requested || completionPending"));
        String dataSource = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DataSource.java");
        String connect = section(dataSource, "private void connect(", "private void verifyIntegrity()");
        int ordinaryFence = connect.indexOf("DrawerMaintenanceCompletionFence.requireClear(dataPath)");
        assertTrue(ordinaryFence > connect.indexOf("DrawerDatabaseLease.acquire(dataPath)")
            && ordinaryFence < connect.indexOf("startupObservation.verify()")
            && ordinaryFence < connect.indexOf("DriverManager.getConnection("));
        assertTrue(worker.contains("?mode=rw"), "Never create an empty replacement drawer database");
    }

    @Test
    void maintenanceRegistrationRequiresExactSavedBooleanTrue() {
        assertTrue(DrawerMaintenanceDefinitions.maintenanceConfiguredEnabled(Boolean.TRUE));
        for (Object denied : new Object[] {null, Boolean.FALSE, "true", 1, 0}) {
            assertFalse(DrawerMaintenanceDefinitions.maintenanceConfiguredEnabled(denied));
        }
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

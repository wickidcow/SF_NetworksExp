package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.function.BooleanSupplier;

/**
 * One actual maintenance-only recovery entry. The receipt dispatcher authenticates
 * the exact original grant, classifies the retained ledger on a query-only
 * connection, and rechecks the same bytes during one verified archival protocol.
 * No SQL replay or speculative alternate protocol is permitted.
 */
final class DrawerMaintenanceRecovery {
    private DrawerMaintenanceRecovery() {}

    static boolean reconcileActive(
            DrawerTextureTransaction.ConnectionFactory factory,
            DrawerDatabaseLease lease,
            BooleanSupplier authorizationCurrent,
            Path database,
            String authorization) throws SQLException, IOException {
        return DrawerTextureReceiptRecovery.recoverForStartup(factory, lease,
                authorizationCurrent, database, authorization) != null;
    }
}

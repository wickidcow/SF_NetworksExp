package com.ytdd9527.networksexpansion.utils.databases;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;

/** Disposable test-only subprocess. halt intentionally bypasses JDBC close/shutdown hooks. */
public final class DrawerSqlReceiptCrashProbe {
    private DrawerSqlReceiptCrashProbe() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("Expected disposable test database, ledger, operation, commit");
        Path db = Path.of(args[0]);
        if (!"CargoStorageUnits.db".equals(db.getFileName().toString())) throw new IllegalArgumentException("Unexpected fixture database");
        var c = DriverManager.getConnection("jdbc:sqlite:" + db);
        try (var s = c.createStatement()) {
            s.execute("PRAGMA synchronous=FULL");
            s.execute("PRAGMA foreign_keys=ON");
        }
        c.setAutoCommit(false);
        var amounts = DrawerRecoveryJournal.pathFor(db.getParent());
        var templates = DrawerTemplateJournal.pathFor(db.getParent());
        switch (args[2]) {
            case "batch" -> DrawerSqlReceiptStore.append(c, db, amounts, templates, "a".repeat(64), args[1],
                List.of(new DrawerTextureRowUpdate.Change("10", "b2xk\r\nLWE=", "bmV3LWE=")), () -> true);
            case "owner" -> DrawerSqlReceiptStore.markOwnerVerified(c, db, amounts, templates,
                "a".repeat(64), args[1], () -> true);
            default -> throw new IllegalArgumentException("Unexpected crash phase");
        }
        if (Boolean.parseBoolean(args[3])) c.commit();
        Runtime.getRuntime().halt(73);
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;

/** Disposable test-only subprocess. halt intentionally bypasses JDBC close/shutdown hooks. */
public final class DrawerSqlReceiptCrashProbe {
    private DrawerSqlReceiptCrashProbe() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Expected disposable test database, ledger, commit");
        Path db = Path.of(args[0]);
        if (!"CargoStorageUnits.db".equals(db.getFileName().toString())) throw new IllegalArgumentException("Unexpected fixture database");
        var c = DriverManager.getConnection("jdbc:sqlite:" + db);
        try (var s = c.createStatement()) {
            s.execute("PRAGMA synchronous=FULL");
            s.execute("PRAGMA foreign_keys=ON");
        }
        c.setAutoCommit(false);
        DrawerSqlReceiptStore.append(c, db, DrawerRecoveryJournal.pathFor(db.getParent()),
            DrawerTemplateJournal.pathFor(db.getParent()), "a".repeat(64), args[1],
            List.of(new DrawerTextureRowUpdate.Change("10", "b2xk\r\nLWE=", "bmV3LWE=")), () -> true);
        if (Boolean.parseBoolean(args[2])) c.commit();
        Runtime.getRuntime().halt(73);
    }
}

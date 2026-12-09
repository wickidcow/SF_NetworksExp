package com.ytdd9527.networksexpansion.utils.databases;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.SQLException;

/**
 * Fail-closed startup boundary for an unfinished numeric drawer migration.
 * Until the exclusive recovery owner classifies and resolves its receipt,
 * ordinary DataSource startup must not replay journals or hydrate templates.
 * This is a refusal check, not a lock against another process or permission
 * to remove either file.
 */
final class DrawerTextureStartupGuard {
    static final String FILE_NAME = "CargoStorageUnits.texture-refresh.tsv";

    private DrawerTextureStartupGuard() { }

    static void requireClear(Path dataDirectory) throws SQLException {
        Path receipt = dataDirectory.resolve(FILE_NAME);
        Path temporary = receipt.resolveSibling(FILE_NAME + ".tmp");
        if (!Files.notExists(receipt, LinkOption.NOFOLLOW_LINKS)
            || !Files.notExists(temporary, LinkOption.NOFOLLOW_LINKS)) {
            throw new SQLException("Unresolved Networks drawer texture migration receipt; "
                + "database startup refused. Preserve the database and both receipt paths for recovery: "
                + receipt.toAbsolutePath().normalize());
        }
    }
}

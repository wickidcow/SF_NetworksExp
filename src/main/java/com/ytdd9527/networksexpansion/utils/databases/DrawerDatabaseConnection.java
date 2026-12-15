package com.ytdd9527.networksexpansion.utils.databases;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Refuse a misrouted dedicated connection before configuring or starting SQL work. */
final class DrawerDatabaseConnection {
    private DrawerDatabaseConnection() { }

    static Connection verifyOpened(Connection connection, Path database, BooleanSupplier owned) throws SQLException {
        Objects.requireNonNull(connection, "Missing dedicated drawer connection");
        try {
            if (!owned.getAsBoolean() || !connection.getAutoCommit()) {
                throw new SQLException("Drawer connection requires current ownership and idle auto-commit");
            }
            String main = null;
            try (var sql = connection.createStatement(); var rows = sql.executeQuery("PRAGMA database_list")) {
                while (rows.next()) {
                    if ("main".equals(rows.getString("name"))) {
                        if (main != null) throw new SQLException("Ambiguous drawer main database");
                        main = rows.getString("file");
                        if (main == null || main.isBlank()) throw new SQLException("Missing drawer main database path");
                    }
                }
            }
            if (main == null || !database.equals(Path.of(main).toAbsolutePath().normalize()) || !owned.getAsBoolean()) {
                throw new SQLException("Drawer connection is not bound to the current owned database");
            }
            return connection;
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                connection.close();
            } catch (SQLException | RuntimeException | Error closeFailure) {
                if (closeFailure != failure) failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }
}

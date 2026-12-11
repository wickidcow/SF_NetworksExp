package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Read complete persisted identities before publishing a drawer cache. */
final class DrawerStartupSnapshot {
    @FunctionalInterface
    interface Decoder<T> {
        T decode(String payload) throws IOException, ClassNotFoundException;
    }

    private DrawerStartupSnapshot() { }

    static <T> Map<Integer, T> templates(Connection connection, Decoder<T> decoder) throws SQLException {
        Map<Integer, T> snapshot = new LinkedHashMap<>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT ItemID, Item FROM main.ItemStack")) {
            while (rows.next()) {
                int id = canonicalId(rows.getString(1));
                String payload = rows.getString(2);
                if (payload == null || snapshot.containsKey(id)) {
                    throw new SQLException("Invalid or duplicate Networks drawer template: " + id);
                }
                T item;
                try {
                    item = decoder.decode(payload);
                } catch (IOException | ClassNotFoundException | RuntimeException failure) {
                    throw new SQLException("Could not decode Networks drawer template: " + id, failure);
                }
                if (item == null) throw new SQLException("Missing Networks drawer template: " + id);
                snapshot.put(id, item);
            }
        }
        return snapshot;
    }

    static Map<String, String> environment(Connection connection) throws SQLException {
        Map<String, String> snapshot = new LinkedHashMap<>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT VarName, VarValue FROM main.Environment")) {
            while (rows.next()) {
                String key = rows.getString(1);
                String value = rows.getString(2);
                if (key == null || value == null || snapshot.putIfAbsent(key, value) != null) {
                    throw new SQLException("Invalid or duplicate Networks environment entry");
                }
            }
        }
        return snapshot;
    }

    record ContainerHeader(int id, String owner, int tier, boolean placed, String location) { }

    static ContainerHeader container(Connection connection, int id, int tierCount) throws SQLException {
        String sql = "SELECT ContainerID, PlayerUUID, SizeType, IsPlaced, LastLocation,"
            + " typeof(ContainerID), typeof(PlayerUUID), typeof(SizeType), typeof(IsPlaced), typeof(LastLocation)"
            + " FROM main.Container WHERE ContainerID = ?";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, id);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return null;
                if (!"text".equals(rows.getString(6)) || !"text".equals(rows.getString(7))
                    || !"integer".equals(rows.getString(8)) || !"integer".equals(rows.getString(9))
                    || !"text".equals(rows.getString(10))) {
                    throw new SQLException("Invalid Networks drawer header encoding: " + id);
                }
                int actualId = canonicalId(rows.getString(1));
                String owner = rows.getString(2);
                try {
                    if (owner == null || !UUID.fromString(owner).toString().equalsIgnoreCase(owner)) {
                        throw new IllegalArgumentException("Noncanonical UUID");
                    }
                } catch (IllegalArgumentException failure) {
                    throw new SQLException("Invalid Networks drawer owner: " + id, failure);
                }
                int tier = canonicalId(rows.getString(3));
                int placed = canonicalId(rows.getString(4));
                String location = rows.getString(5);
                if (actualId != id || tier >= tierCount || placed > 1 || location == null || rows.next()) {
                    throw new SQLException("Invalid or ambiguous Networks drawer header: " + id);
                }
                return new ContainerHeader(actualId, owner, tier, placed == 1, location);
            }
        }
    }

    static int locationId(Connection connection, String location) throws SQLException {
        try (var statement = connection.prepareStatement(
            "SELECT ContainerID, typeof(ContainerID) FROM main.Container WHERE IsPlaced = 1 AND LastLocation = ?")) {
            statement.setString(1, location);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return -1;
                if (!"text".equals(rows.getString(2))) {
                    throw new SQLException("Invalid Networks drawer location identity");
                }
                int id = canonicalId(rows.getString(1));
                if (rows.next()) {
                    throw new SQLException("Multiple placed Networks drawers at one location; original rows retained");
                }
                return id;
            }
        }
    }

    static Map<Integer, Integer> stock(Connection connection, int containerId, Map<Integer, ?> templates)
        throws SQLException {
        Map<Integer, Integer> snapshot = new LinkedHashMap<>();
        try (var statement = connection.prepareStatement(
            "SELECT ItemID, Amount, typeof(ItemID), typeof(Amount) FROM main.ItemStored WHERE ContainerID = ?")) {
            statement.setInt(1, containerId);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    if (!"text".equals(rows.getString(3)) || !"text".equals(rows.getString(4))) {
                        throw new SQLException("Invalid Networks drawer stock encoding: " + containerId);
                    }
                    int itemId = canonicalId(rows.getString(1));
                    int amount = canonicalId(rows.getString(2));
                    if (!templates.containsKey(itemId) || snapshot.putIfAbsent(itemId, amount) != null) {
                        throw new SQLException("Unresolved or duplicate Networks drawer stock: " + containerId + "/" + itemId);
                    }
                }
            }
        }
        return snapshot;
    }

    static int canonicalId(String value) throws SQLException {
        try {
            int id = Integer.parseInt(value);
            if (id >= 0 && Integer.toString(id).equals(value)) return id;
        } catch (NumberFormatException ignored) {
            // Never allow JDBC getInt to collapse malformed or out-of-range keys.
        }
        throw new SQLException("Noncanonical Networks drawer template ID");
    }
}

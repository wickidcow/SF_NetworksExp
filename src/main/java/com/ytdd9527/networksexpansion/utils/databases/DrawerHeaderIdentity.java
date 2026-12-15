package com.ytdd9527.networksexpansion.utils.databases;

import java.util.UUID;

/** SQL-worker-safe syntactic checks shared with ordinary drawer header hydration. */
final class DrawerHeaderIdentity {
    private DrawerHeaderIdentity() { }

    static boolean canonicalOwner(String value) {
        if (value == null || value.length() != 36) return false;
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    // Matches DataStorage.formatLocation's world UUID and signed block coordinates.
    // This deliberately does not look up a Bukkit world from the SQL worker.
    static boolean canonicalPlacedLocation(String value) {
        if (value == null || value.length() < 42 || value.length() > 72) return false;
        String[] fields = value.split(";", -1);
        if (fields.length != 4) return false;
        try {
            if (!UUID.fromString(fields[0]).toString().equals(fields[0])) return false;
            for (int i = 1; i < fields.length; i++) {
                if (!Integer.toString(Integer.parseInt(fields[i])).equals(fields[i])) return false;
            }
            return true;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }
}

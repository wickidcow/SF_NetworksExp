package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/** Runs actual production receipt/lease filesystem helpers, without Bukkit or SQLite. */
public final class DrawerFilesystemProbe {
    private static int checks;
    private static final String RECEIPT = "CargoStorageUnits.texture-refresh.tsv";
    private static final byte[] EVIDENCE = "fixture-before-and-after\n".getBytes(StandardCharsets.UTF_8);

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    @FunctionalInterface
    private interface IoAction { void run() throws Exception; }

    private static void refuses(IoAction action, String message) throws Exception {
        try {
            action.run();
        } catch (IOException expected) {
            checks++;
            return;
        }
        throw new AssertionError(message);
    }

    private static int child(Path directory) throws Exception {
        String name = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", name).toString(),
            "-cp", System.getProperty("java.class.path"), DrawerFilesystemProbe.class.getName(),
            "contend", directory.toString()).inheritIO().start();
        if (!p.waitFor(20, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new AssertionError("Drawer lock contender timed out");
        }
        return p.exitValue();
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "contend".equals(args[0])) {
            try (var lease = DrawerDatabaseLease.acquire(Path.of(args[1]))) {
                if (!lease.owns(Path.of(args[1]))) throw new AssertionError("Child ownership lost");
            } catch (IOException refused) {
                System.exit(2);
            }
            return;
        }
        if (args.length != 1 || !("require-durable".equals(args[0]) || "allow-defer".equals(args[0]))) {
            throw new IllegalArgumentException("Expected explicit filesystem test scope");
        }
        Path root = Files.createTempDirectory("drawer-fs-probe").toRealPath();
        Path db = root.resolve("CargoStorageUnits.db");
        Path active = root.resolve(RECEIPT);
        Path temp = root.resolve(RECEIPT + ".tmp");
        Path archived = root.resolve(RECEIPT + ".resolved-" + HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(EVIDENCE)));
        byte[] before = {1, 4, 9};
        Files.write(db, before);
        check(child(root) == 0, "Independent process could not acquire an idle directory");
        boolean durable = true;
        try (var lease = DrawerDatabaseLease.acquire(root)) {
            check(lease.owns(root), "Expected current owner");
            refuses(() -> DrawerDatabaseLease.acquire(root), "Second JVM-local owner was admitted");
            check(child(root) == 2, "Competing JVM was not refused");
            check(lease.owns(root), "Failed contender retired owner");
            try {
                DrawerTextureReceiptFiles.forceDirectory(root);
            } catch (IOException unsupported) {
                durable = false;
                System.out.println("Directory durability unavailable: " + unsupported.getClass().getSimpleName());
            }
            if (!durable) {
                refuses(() -> DrawerTextureReceiptFiles.publish(active, EVIDENCE), "Unsupported publication accepted");
                check(!Files.exists(active) && !Files.exists(temp), "Unsupported publication stranded a receipt");
                Files.write(active, EVIDENCE);
                refuses(() -> DrawerTextureReceiptArchive.retire(active, EVIDENCE, () -> lease.owns(root)),
                    "Unsupported retirement accepted");
                check(Arrays.equals(EVIDENCE, Files.readAllBytes(active)), "Active recovery receipt changed");
                check(!Files.exists(archived), "Unsupported recovery created a new archive");
            } else {
                DrawerTextureReceiptFiles.publish(active, EVIDENCE);
                check(Arrays.equals(EVIDENCE, Files.readAllBytes(active)), "Published receipt bytes differ");
                check(!Files.exists(temp), "Publication stranded temporary receipt");
                refuses(() -> DrawerTextureReceiptFiles.publish(active, new byte[]{7}), "Existing receipt overwritten");
                check(Arrays.equals(EVIDENCE, Files.readAllBytes(active)) && !Files.exists(temp),
                    "Conflicting publication changed receipt");
                refuses(() -> DrawerTextureReceiptArchive.retire(active, EVIDENCE, () -> false), "Lost ownership accepted");
                check(!Files.exists(archived), "Revoked owner created archive");
                Files.write(archived, EVIDENCE);
                refuses(() -> DrawerTextureReceiptArchive.retire(active, EVIDENCE, () -> lease.owns(root)),
                    "Unrelated same-byte archive accepted");
                check(Arrays.equals(EVIDENCE, Files.readAllBytes(active)), "Foreign archive changed receipt");
                Files.delete(archived);
                Files.createLink(archived, active); // interrupted publication, same verified inode
                Path result = DrawerTextureReceiptArchive.retire(active, EVIDENCE, () -> lease.owns(root));
                check(result.equals(archived) && !Files.exists(active) && !Files.exists(temp), "Retirement not complete");
                check(Arrays.equals(EVIDENCE, Files.readAllBytes(result)), "Archived before-image changed");
            }
            check(Arrays.equals(before, Files.readAllBytes(db)), "Database bytes changed");
            check(child(root) == 2, "Filesystem operation released database ownership");
        }
        check(child(root) == 0, "Clean shutdown did not release process ownership");
        check(Files.isRegularFile(root.resolve(DrawerDatabaseLease.FILE_NAME)), "Permanent owner lock removed");
        check(Arrays.equals(before, Files.readAllBytes(db)), "Original database changed");
        check(durable || "allow-defer".equals(args[0]), "Expected directory durability support");
        System.out.println("DRAWER_FILESYSTEM_PASS checks=" + checks + " directoryDurability="
            + (durable ? "AVAILABLE" : "DEFERRED") + " os=" + System.getProperty("os.name"));
    }
}

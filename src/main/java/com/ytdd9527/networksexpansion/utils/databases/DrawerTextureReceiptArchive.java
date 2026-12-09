package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.BooleanSupplier;

/**
 * Retire a verified receipt without discarding its before-images. The caller
 * must own the directory exclusively and have classified the durable database
 * under the same ownership. Never used to infer or grant that ownership.
 */
final class DrawerTextureReceiptArchive {
    private static final int MAX_BYTES = 32 * 1024 * 1024;

    private DrawerTextureReceiptArchive() { }

    static Path retire(Path receipt, byte[] verified, BooleanSupplier owned) throws IOException {
        Path active = receipt.toAbsolutePath().normalize();
        if (!"CargoStorageUnits.texture-refresh.tsv".equals(active.getFileName().toString())
            || active.getParent() == null || verified.length == 0 || verified.length > MAX_BYTES) {
            throw new IOException("Invalid drawer receipt archive request");
        }
        Path directory = active.getParent();
        if (!directory.equals(directory.toRealPath())) throw new IOException("Linked drawer receipt directory");
        Path temporary = active.resolveSibling(active.getFileName() + ".tmp");
        Path archive = active.resolveSibling(active.getFileName() + ".resolved-" + digest(verified));
        requireActive(active, temporary, verified, owned);
        // A prior interrupted retirement may have created the archive. Accept
        // only the same inode with the exact verified bytes; never overwrite.
        if (Files.notExists(archive, LinkOption.NOFOLLOW_LINKS)) {
            Files.createLink(archive, active);
        }
        requireArchive(active, archive, verified);
        // The original receipt may be removed only after its archival name
        // and actual bytes have been forced. Unsupported platforms defer.
        try (var file = FileChannel.open(archive, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            file.force(true);
        }
        forceDirectory(directory);
        requireActive(active, temporary, verified, owned);
        requireArchive(active, archive, verified);
        Files.delete(active);
        // If this fails, the durable archive remains; the caller must refuse
        // cache admission for this run. A crash can restore the active name,
        // which will be classified again by the recovery owner on restart.
        forceDirectory(directory);
        if (!Files.notExists(active, LinkOption.NOFOLLOW_LINKS)
            || !Files.notExists(temporary, LinkOption.NOFOLLOW_LINKS)
            || !owned.getAsBoolean()) throw new IOException("Drawer receipt retirement ownership lost");
        requireBytes(archive, verified);
        return archive;
    }

    private static void requireActive(Path active, Path temporary, byte[] expected, BooleanSupplier owned)
        throws IOException {
        if (!owned.getAsBoolean() || !Files.notExists(temporary, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unresolved drawer receipt or lost ownership");
        }
        requireBytes(active, expected);
    }

    private static void requireArchive(Path active, Path archive, byte[] expected) throws IOException {
        requireBytes(archive, expected);
        if (!Files.isSameFile(active, archive)) throw new IOException("Drawer receipt archive is a different file");
    }

    private static void requireBytes(Path path, byte[] expected) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) != expected.length) {
            throw new IOException("Drawer receipt evidence changed");
        }
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            if (!MessageDigest.isEqual(expected, input.readNBytes(expected.length + 1))) {
                throw new IOException("Drawer receipt evidence changed");
            }
        }
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static void forceDirectory(Path directory) throws IOException {
        try (var channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Finish an independently verified interrupted tail of a committed receipt retirement.
 * Caller must have independently classified ALL_AFTER, checkpointed WAL and
 * reclassified the same payload under continuous exclusive ownership.
 * Never creates an archive or infers authority from an archive's existence.
 */
final class DrawerTextureInterruptedArchive {
    private DrawerTextureInterruptedArchive() { }

    static Path retire(Path target, byte[] verifiedPayload, BooleanSupplier owned) throws IOException {
        return retire(target, verifiedPayload, owned, false);
    }

    static Path retire(Path target, byte[] verifiedPayload, BooleanSupplier owned, boolean activePresent)
            throws IOException {
        Objects.requireNonNull(owned);
        byte[] expected = verifiedPayload.clone();
        Path active = target.toAbsolutePath().normalize();
        Path directory = active.getParent();
        if (directory == null || !directory.equals(directory.toRealPath())
            || !DrawerTextureStartupGuard.FILE_NAME.equals(active.getFileName().toString())
            || expected.length == 0 || expected.length > 32 * 1024 * 1024) {
            throw new IOException("Invalid interrupted drawer archival request");
        }
        Path marker = active.resolveSibling(active.getFileName() + ".tmp");
        Path archive = active.resolveSibling(active.getFileName() + ".archive-" + digest(expected));
        requireOwner(owned);
        if (!activePresent) requireAbsent(active);
        Object activeKey = activePresent ? requireExact(active, expected) : null;
        Object markerKey = requireExact(marker, expected);
        Object archiveKey = requireExact(archive, expected);
        if (activePresent && (Objects.equals(activeKey, markerKey) || Objects.equals(activeKey, archiveKey))) {
            throw new IOException("Active drawer receipt is not independent of archival evidence");
        }
        if (activePresent) requireLinks(active, 1);
        int links = Objects.equals(markerKey, archiveKey) ? 2 : 1;
        requireLinks(marker, links);
        requireLinks(archive, links);
        try (var channel = FileChannel.open(archive, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        if (activePresent) {
            if (!Objects.equals(activeKey, requireExact(active, expected))) {
                throw new IOException("Interrupted active drawer receipt identity changed");
            }
            requireLinks(active, 1);
        } else requireAbsent(active);
        if (!Objects.equals(markerKey, requireExact(marker, expected))
            || !Objects.equals(archiveKey, requireExact(archive, expected))) {
            throw new IOException("Interrupted drawer archival evidence changed");
        }
        requireLinks(marker, links);
        requireLinks(archive, links);
        requireOwner(owned);
        if (activePresent) {
            Files.delete(active);
            DrawerTextureReceiptFiles.forceDirectory(directory);
            requireOwner(owned);
            requireAbsent(active);
            if (!Objects.equals(markerKey, requireExact(marker, expected))
                || !Objects.equals(archiveKey, requireExact(archive, expected))) {
                throw new IOException("Interrupted drawer archival evidence changed after active retirement");
            }
            requireLinks(marker, links);
            requireLinks(archive, links);
            requireOwner(owned);
        }
        Files.delete(marker);
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        requireAbsent(active);
        requireAbsent(marker);
        if (!Objects.equals(archiveKey, requireExact(archive, expected))) {
            throw new IOException("Interrupted drawer archive identity changed");
        }
        requireLinks(archive, 1);
        return archive;
    }

    private static void requireAbsent(Path path) throws IOException {
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unexpected active or inaccessible drawer receipt: " + path.getFileName());
        }
    }

    private static Object requireExact(Path file, byte[] expected) throws IOException {
        var before = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.fileKey() == null || before.size() != expected.length) {
            throw new IOException("Invalid interrupted drawer archival evidence");
        }
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!Arrays.equals(expected, stream.readNBytes(expected.length + 1))) {
                throw new IOException("Interrupted drawer archival bytes differ");
            }
        }
        var after = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!after.isRegularFile() || after.size() != expected.length || !before.fileKey().equals(after.fileKey())
            || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
            throw new IOException("Interrupted drawer archival identity changed");
        }
        return after.fileKey();
    }

    private static void requireLinks(Path file, int expected) throws IOException {
        if (file.getFileSystem().supportedFileAttributeViews().contains("unix")
            && !Integer.valueOf(expected).equals(Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Unexpected interrupted drawer archive link count");
        }
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException {
        if (!owned.getAsBoolean()) throw new IOException("Interrupted drawer archival lost ownership or authorization");
    }

    private static String digest(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}

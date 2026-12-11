package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.ByteBuffer;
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

/** Retain an independently verified receipt before retiring its startup blocker.
 * Requires continuous cooperative database ownership and the same live grant.
 * An archive is historical evidence, not replay authority or pass completion.
 */
final class DrawerTextureCommittedArchive {
    private DrawerTextureCommittedArchive() { }

    static Path retire(Path target, byte[] verifiedPayload, BooleanSupplier owned) throws IOException {
        Objects.requireNonNull(owned);
        byte[] expected = verifiedPayload.clone();
        Path active = target.toAbsolutePath().normalize();
        Path directory = active.getParent();
        if (directory == null || !directory.equals(directory.toRealPath())
            || !DrawerTextureStartupGuard.FILE_NAME.equals(active.getFileName().toString())
            || expected.length == 0 || expected.length > 32 * 1024 * 1024) {
            throw new IOException("Invalid verified drawer receipt archival request");
        }
        Path temp = active.resolveSibling(active.getFileName() + ".tmp");
        Path archive = active.resolveSibling(active.getFileName() + ".archive-" + digest(expected));
        requireOwner(owned);
        if (!Files.notExists(temp, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unresolved temporary drawer texture receipt");
        }
        Object original = requireExact(active, expected);
        requireSingleLink(active);
        boolean archiveAbsent = Files.notExists(archive, LinkOption.NOFOLLOW_LINKS);
        if (!archiveAbsent) {
            requireExact(archive, expected);
            requireSingleLink(archive);
            if (Files.isSameFile(active, archive)) throw new IOException("Linked drawer receipt archive");
        }
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        // The existing startup guard recognizes this marker. Keep it until the
        // archive is durable and the active receipt removal has been synced.
        try (var file = FileChannel.open(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap(expected);
            while (bytes.hasRemaining()) file.write(bytes);
            file.force(true);
        }
        requireOwner(owned);
        if (archiveAbsent) Files.createLink(archive, temp); // never replace an archive
        Object archived = requireExact(archive, expected);
        if (Files.isSameFile(active, archive)) throw new IOException("Linked drawer receipt archive");
        try (var file = FileChannel.open(archive, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            file.force(true);
        }
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        if (!Objects.equals(original, requireExact(active, expected))
            || !Objects.equals(archived, requireExact(archive, expected))) {
            throw new IOException("Drawer receipt identity changed during archival");
        }
        requireSingleLink(active);
        Object marker = requireExact(temp, expected);
        requireOwner(owned);
        Files.delete(active);
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        if (!Objects.equals(archived, requireExact(archive, expected))
            || !Objects.equals(marker, requireExact(temp, expected))) {
            throw new IOException("Drawer receipt archive or marker changed during retirement");
        }
        Files.delete(temp);
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        if (!Files.notExists(active, LinkOption.NOFOLLOW_LINKS)
            || !Files.notExists(temp, LinkOption.NOFOLLOW_LINKS)
            || !Objects.equals(archived, requireExact(archive, expected))) {
            throw new IOException("Drawer receipt retirement could not be verified");
        }
        requireSingleLink(archive);
        return archive;
    }

    private static Object requireExact(Path file, byte[] expected) throws IOException {
        var before = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.fileKey() == null || before.size() != expected.length) {
            throw new IOException("Drawer receipt is not an exact ordinary file: " + file.getFileName());
        }
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!Arrays.equals(expected, stream.readNBytes(expected.length + 1))) {
                throw new IOException("Drawer receipt bytes differ: " + file.getFileName());
            }
        }
        var after = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!after.isRegularFile() || after.size() != expected.length || !before.fileKey().equals(after.fileKey())) {
            throw new IOException("Drawer receipt identity changed: " + file.getFileName());
        }
        return after.fileKey();
    }

    private static void requireSingleLink(Path file) throws IOException {
        if (file.getFileSystem().supportedFileAttributeViews().contains("unix")
            && !Integer.valueOf(1).equals(Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Linked drawer receipt: " + file.getFileName());
        }
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException {
        if (!owned.getAsBoolean()) throw new IOException("Drawer receipt archival lost ownership or authorization");
    }

    private static String digest(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}

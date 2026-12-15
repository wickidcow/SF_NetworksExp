package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Finish only the filesystem publication tail of an independently verified ALL_BEFORE receipt.
 * Never replay SQL or remove the active receipt; normal explicit recovery retains its archive.
 */
final class DrawerTexturePublicationRecovery {
    private DrawerTexturePublicationRecovery() { }

    static Path finish(Path target, byte[] verifiedPayload, BooleanSupplier owned) throws IOException {
        Objects.requireNonNull(owned);
        byte[] expected = verifiedPayload.clone();
        Path active = target.toAbsolutePath().normalize();
        Path directory = active.getParent();
        if (directory == null || !directory.equals(directory.toRealPath())
            || !DrawerTextureStartupGuard.FILE_NAME.equals(active.getFileName().toString())
            || expected.length == 0 || expected.length > 32 * 1024 * 1024) {
            throw new IOException("Invalid interrupted drawer publication request");
        }
        Path marker = active.resolveSibling(active.getFileName() + ".tmp");
        requireOwner(owned);
        Object key = requireExact(marker, expected);
        boolean published = !Files.notExists(active, LinkOption.NOFOLLOW_LINKS);
        requireState(active, marker, expected, key, published);
        DrawerTextureReceiptFiles.forceDirectory(directory);
        try (var channel = FileChannel.open(marker, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        requireOwner(owned);
        requireState(active, marker, expected, key, published);
        requireOwner(owned);
        if (!published) Files.createLink(active, marker);
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        requireState(active, marker, expected, key, true);
        requireOwner(owned);
        // The durable active name remains a startup blocker even if the next
        // directory force or authorization check fails. Never delete it here.
        Files.delete(marker);
        DrawerTextureReceiptFiles.forceDirectory(directory);
        requireOwner(owned);
        requireState(active, marker, expected, key, false, true);
        return active;
    }

    private static void requireState(Path active, Path marker, byte[] expected, Object key,
                                     boolean published) throws IOException {
        requireState(active, marker, expected, key, published, false);
    }

    private static void requireState(Path active, Path marker, byte[] expected, Object key,
                                     boolean published, boolean finished) throws IOException {
        if (finished) {
            if (!Files.notExists(marker, LinkOption.NOFOLLOW_LINKS)
                || !key.equals(requireExact(active, expected))) {
                throw new IOException("Drawer publication tail changed after marker retirement");
            }
            requireLinks(active, 1);
            return;
        }
        if (!key.equals(requireExact(marker, expected))) throw new IOException("Drawer marker identity changed");
        if (published) {
            if (!key.equals(requireExact(active, expected))) {
                throw new IOException("Drawer publication names do not share the original inode");
            }
            requireLinks(active, 2);
            requireLinks(marker, 2);
        } else {
            if (!Files.notExists(active, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Drawer publication active path unexpectedly exists");
            }
            requireLinks(marker, 1);
        }
    }

    private static Object requireExact(Path file, byte[] expected) throws IOException {
        var before = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.fileKey() == null || before.size() != expected.length) {
            throw new IOException("Invalid drawer publication evidence");
        }
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!Arrays.equals(expected, stream.readNBytes(expected.length + 1))) {
                throw new IOException("Drawer publication bytes differ");
            }
        }
        var after = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!after.isRegularFile() || after.size() != expected.length || !before.fileKey().equals(after.fileKey())
            || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
            throw new IOException("Drawer publication evidence changed");
        }
        return after.fileKey();
    }

    private static void requireLinks(Path file, int expected) throws IOException {
        if (file.getFileSystem().supportedFileAttributeViews().contains("unix")
            && !Integer.valueOf(expected).equals(Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Unexpected drawer publication link count");
        }
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException {
        if (!owned.getAsBoolean()) throw new IOException("Drawer publication ownership or authorization lost");
    }
}

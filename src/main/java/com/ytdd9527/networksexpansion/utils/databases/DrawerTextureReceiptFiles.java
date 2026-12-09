package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Durable receipt publication. Call only under independently verified storage ownership. */
final class DrawerTextureReceiptFiles {
    private DrawerTextureReceiptFiles() { }

    static void publish(Path target, byte[] payload) throws IOException {
        Path active = target.toAbsolutePath().normalize();
        Path directory = active.getParent();
        if (directory == null || !directory.equals(directory.toRealPath())
            || !"CargoStorageUnits.texture-refresh.tsv".equals(active.getFileName().toString())
            || payload.length == 0 || payload.length > 32 * 1024 * 1024) {
            throw new IOException("Invalid drawer receipt publication request");
        }
        Path temp = active.resolveSibling(active.getFileName() + ".tmp");
        if (!Files.notExists(active, LinkOption.NOFOLLOW_LINKS)
            || !Files.notExists(temp, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unresolved drawer texture receipt");
        }
        // Discover unsupported directory durability before creating any receipt
        // name. Do not strand a newly blocked database startup on such a host.
        forceDirectory(directory);
        try (var file = FileChannel.open(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer bytes = ByteBuffer.wrap(payload);
            while (bytes.hasRemaining()) file.write(bytes);
            file.force(true);
        }
        Files.createLink(active, temp);
        forceDirectory(directory);
        Files.delete(temp);
        forceDirectory(directory);
    }

    static void forceDirectory(Path directory) throws IOException {
        try (var channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (UnsupportedOperationException unsupported) {
            throw new IOException("Drawer receipt directory durability is unavailable", unsupported);
        }
    }
}

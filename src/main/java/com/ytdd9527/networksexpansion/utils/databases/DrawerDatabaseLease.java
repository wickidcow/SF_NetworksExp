package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Properties;
import java.util.UUID;

/** Cooperative database owner for Networks startup and future offline maintenance.
 * The lock file is permanent: deleting it would allow a second inode to be locked.
 * This does not authorize migration, protect against non-cooperating writers, or
 * establish filesystem durability. Never hold a lease on an unsupported shared filesystem.
 */
final class DrawerDatabaseLease implements AutoCloseable {
    static final String FILE_NAME = "CargoStorageUnits.owner.lock";
    private static final String PREFIX = "networks.internal.drawer-owner.";
    // Retain the channel even if a failed database close loses its DataSource
    // reference. A clean close removes this entry; an uncertain close fails closed.
    private static final Map<String, DrawerDatabaseLease> ACTIVE = new ConcurrentHashMap<>();
    private final Path directory;
    private final String property;
    private final String token;
    private final Properties registry;
    private final FileChannel channel;
    private final FileLock lock;

    @FunctionalInterface
    interface FileIdentity {
        Object read(Path file) throws IOException;
    }

    private final FileIdentity identity;
    private final Object lockFileKey;
    private boolean closed;
    private boolean ownershipLost;

    private DrawerDatabaseLease(Path directory, String property, String token,
                                Properties registry, FileChannel channel, FileLock lock, Object lockFileKey, FileIdentity identity) {
        this.identity = identity;
        this.directory = directory;
        this.property = property;
        this.token = token;
        this.registry = registry;
        this.channel = channel;
        this.lock = lock;
        this.lockFileKey = lockFileKey;
    }

    static DrawerDatabaseLease acquire(Path dataDirectory) throws IOException {
        return acquire(dataDirectory, DrawerDatabaseLease::ordinaryFileKey);
    }

    static DrawerDatabaseLease acquire(Path dataDirectory, FileIdentity identity) throws IOException {
        Objects.requireNonNull(identity);
        // Resolve aliases before opening a second channel to the same lock file.
        // JVM-wide String markers also cover separate plugin classloaders. On some
        // systems closing another channel for the same file releases existing OS locks.
        Path directory = dataDirectory.toRealPath();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Drawer owner directory is not an ordinary directory");
        }
        String property = PREFIX + digest(directory.toString());
        String token = UUID.randomUUID().toString();
        Properties registry = System.getProperties();
        synchronized (registry) {
            if (registry.containsKey(property)) throw new IOException("Networks drawer database already has a JVM owner");
            registry.setProperty(property, token);
        }
        FileChannel channel = null;
        try {
            Path file = directory.resolve(FILE_NAME);
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.createFile(file);
                } catch (FileAlreadyExistsException concurrentCreation) {
                    // A separate process may have created the permanent path.
                }
            }
            Object key = identity.read(file);
            channel = FileChannel.open(file, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            FileLock lock = channel.tryLock();
            if (lock == null) throw new IOException("Networks drawer database is owned by another process");
            if (!Objects.equals(key, identity.read(file))) {
                throw new IOException("Drawer owner lock changed during open");
            }
            DrawerDatabaseLease lease = new DrawerDatabaseLease(directory, property, token, registry, channel, lock, key, identity);
            synchronized (registry) {
                ACTIVE.put(property, lease);
            }
            return lease;
        } catch (IOException | RuntimeException | Error failure) {
            if (channel != null) {
                try {
                    channel.close();
                } catch (IOException | RuntimeException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            // Keep the JVM refusal marker if the failed open could not be closed.
            if (channel == null || !channel.isOpen()) removeClaim(registry, property, token);
            throw failure;
        }
    }

    synchronized boolean owns(Path dataDirectory) {
        if (closed || ownershipLost) return false;
        try {
            // A query about another directory is not a loss of this lease.
            if (!directory.equals(dataDirectory.toRealPath())) return false;
        } catch (IOException | RuntimeException failure) {
            if (directory.equals(dataDirectory.toAbsolutePath().normalize())) ownershipLost = true;
            return false;
        }
        try {
            if (channel.isOpen() && lock.isValid() && System.getProperties() == registry
                && token.equals(registry.getProperty(property))
                && Objects.equals(lockFileKey, identity.read(directory.resolve(FILE_NAME)))) return true;
        } catch (IOException | RuntimeException failure) {
            // Missing, inaccessible or replaced lock path: fail closed below.
        }
        // Once observed, loss cannot be reversed by restoring the old pathname.
        ownershipLost = true;
        return false;
    }

    private static Object ordinaryFileKey(Path file) throws IOException {
        // POSIX process locks can be released by closing ANY descriptor for
        // the same inode. A second owner path hard-linked to this lock must
        // therefore be refused before opening a channel, not just at tryLock.
        if (file.getFileSystem().supportedFileAttributeViews().contains("unix")) {
            var attrs = Files.readAttributes(file, "unix:isRegularFile,fileKey,nlink", LinkOption.NOFOLLOW_LINKS);
            if (!Boolean.TRUE.equals(attrs.get("isRegularFile"))
                || !Integer.valueOf(1).equals(attrs.get("nlink")) || attrs.get("fileKey") == null) {
                throw new IOException("Drawer owner lock is not a singly linked ordinary file");
            }
            return attrs.get("fileKey");
        }
        var attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile()) throw new IOException("Drawer owner lock is not an ordinary file");
        // Providers without a stable file key retain only cooperative lock checks.
        // They must not be treated as proof of durable texture migration.
        return attrs.fileKey();
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        // A successful close releases the OS lock. Never delete the lock path.
        channel.close();
        if (channel.isOpen() || lock.isValid()) throw new IOException("Drawer ownership release not verified");
        synchronized (registry) {
            ACTIVE.remove(property, this);
            removeClaim(registry, property, token);
        }
        closed = true;
    }

    private static void removeClaim(Properties registry, String property, String token) {
        synchronized (registry) {
            if (token.equals(registry.getProperty(property))) registry.remove(property);
        }
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureCommittedArchiveTest {
    @TempDir Path directory;
    private static final byte[] PAYLOAD = "exact historical receipt bytes".getBytes(StandardCharsets.UTF_8);

    private Path fixture() throws IOException {
        return Files.write(Files.createTempDirectory(directory, "archive-").toRealPath()
            .resolve(DrawerTextureStartupGuard.FILE_NAME), PAYLOAD);
    }

    private Path archive(Path active) throws Exception {
        return active.resolveSibling(active.getFileName() + ".archive-"
            + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(PAYLOAD)));
    }

    private Path marker(Path active) {
        return active.resolveSibling(active.getFileName() + ".tmp");
    }

    private boolean durableDirectory(Path active) throws IOException {
        try {
            DrawerTextureReceiptFiles.forceDirectory(active.getParent());
            return true;
        } catch (IOException unsupported) {
            // Existing policy: providers without directory durability must defer
            // before changing names, not claim a successful retirement.
            assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true));
            assertArrayEquals(PAYLOAD, Files.readAllBytes(active));
            assertFalse(Files.exists(marker(active)));
            return false;
        }
    }

    @Test void retainsIndependentExactArchiveAndNeverOverwritesIt() throws Exception {
        Path active = fixture();
        if (!durableDirectory(active)) return;
        Path saved = DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true);
        assertEquals(archive(active), saved);
        assertArrayEquals(PAYLOAD, Files.readAllBytes(saved));
        assertFalse(Files.exists(active));
        assertFalse(Files.exists(marker(active)));
        DrawerTextureStartupGuard.requireClear(active.getParent());
        Object key = Files.readAttributes(saved, BasicFileAttributes.class).fileKey();
        Files.write(active, PAYLOAD);
        assertEquals(saved, DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true));
        assertEquals(key, Files.readAttributes(saved, BasicFileAttributes.class).fileKey());
    }

    @Test void conflictingArchiveAndStaleMarkerRemainUntouched() throws Exception {
        Path active = fixture();
        Files.write(archive(active), new byte[]{1});
        assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true));
        assertArrayEquals(PAYLOAD, Files.readAllBytes(active));
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(archive(active)));
        Files.delete(archive(active));
        Files.write(marker(active), new byte[]{2});
        assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true));
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(marker(active)));
        assertThrows(java.sql.SQLException.class, () -> DrawerTextureStartupGuard.requireClear(active.getParent()));
    }

    @Test void rejectsWrongBeforeBytesAndMissingAuthority() throws Exception {
        Path active = fixture();
        assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> false));
        Files.write(active, new byte[]{3});
        assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true));
        assertArrayEquals(new byte[]{3}, Files.readAllBytes(active));
        assertFalse(Files.exists(marker(active)));
    }

    @Test void interruptedRetirementAlwaysRetainsReceiptAtEveryOwnershipBoundary() throws Exception {
        for (int stop = 1; stop <= 7; stop++) {
            Path active = fixture();
            if (!durableDirectory(active)) return;
            AtomicInteger calls = new AtomicInteger();
            int boundary = stop;
            assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD,
                () -> calls.incrementAndGet() < boundary));
            Path saved = archive(active);
            assertTrue(Files.exists(active) || Files.exists(saved));
            if (Files.exists(active)) assertArrayEquals(PAYLOAD, Files.readAllBytes(active));
            if (Files.exists(saved)) assertArrayEquals(PAYLOAD, Files.readAllBytes(saved));
            if (stop < 7) {
                assertThrows(java.sql.SQLException.class, () -> DrawerTextureStartupGuard.requireClear(active.getParent()));
            }
        }
    }

    @Test void linkedReceiptsAndArchiveAliasesAreNotRetired() throws Exception {
        Path active = fixture();
        if (!active.getFileSystem().supportedFileAttributeViews().contains("unix")) return;
        Path alias = active.resolveSibling("foreign-alias");
        Files.createLink(alias, active);
        assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true));
        assertArrayEquals(PAYLOAD, Files.readAllBytes(alias));
        Files.delete(alias);
        Files.createSymbolicLink(archive(active), active);
        assertThrows(IOException.class, () -> DrawerTextureCommittedArchive.retire(active, PAYLOAD, () -> true));
        assertArrayEquals(PAYLOAD, Files.readAllBytes(active));
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTemplateJournalTest {
    @TempDir
    Path directory;

    @Test
    void exactPayloadSurvivesReopenAndOnlyMatchingCommitCanRemoveIt() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        String first = payload("original typed metadata");
        String second = payload("other identity");
        DrawerTemplateJournal.record(journal, 1, first);
        DrawerTemplateJournal.record(journal, 2, second);
        assertEquals(Map.of(1, first, 2, second), DrawerTemplateJournal.read(journal));
        DrawerTemplateJournal.removeCommitted(journal, Map.of(1, second));
        assertEquals(Map.of(1, first, 2, second), DrawerTemplateJournal.read(journal));
        DrawerTemplateJournal.removeCommitted(journal, Map.of(1, first));
        assertEquals(Map.of(2, second), DrawerTemplateJournal.read(journal));
        DrawerTemplateJournal.removeCommitted(journal, Map.of(2, second));
        assertFalse(Files.exists(journal));
    }

    @Test
    void conflictingRegistrationLeavesOriginalBytesUntouched() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        DrawerTemplateJournal.record(journal, 7, payload("original"));
        byte[] before = Files.readAllBytes(journal);
        assertThrows(IOException.class, () -> DrawerTemplateJournal.record(journal, 7, payload("replacement")));
        assertArrayEquals(before, Files.readAllBytes(journal));
    }

    @Test
    void checksumBindsTheIdAsWellAsThePayload() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        DrawerTemplateJournal.record(journal, 7, payload("original"));
        String original = Files.readString(journal);
        Files.writeString(journal, original.replace("\n7\t", "\n8\t"));
        byte[] damaged = Files.readAllBytes(journal);
        assertThrows(IOException.class, () -> DrawerTemplateJournal.read(journal));
        assertThrows(IOException.class, () -> DrawerTemplateJournal.record(journal, 9, payload("new")));
        assertArrayEquals(damaged, Files.readAllBytes(journal));
    }

    @Test
    void truncatedPayloadIsRefusedWithoutReplacingTheEvidence() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        DrawerTemplateJournal.record(journal, 3, payload("full payload"));
        String original = Files.readString(journal);
        Files.writeString(journal, original.substring(0, original.length() - 5));
        byte[] truncated = Files.readAllBytes(journal);
        assertThrows(IOException.class, () -> DrawerTemplateJournal.read(journal));
        assertArrayEquals(truncated, Files.readAllBytes(journal));
    }

    @Test
    void missingJournalIsEmptyButAnExistingDirectoryIsAnError() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        assertEquals(Map.of(), DrawerTemplateJournal.read(journal));
        Files.createDirectory(journal);
        assertThrows(IOException.class, () -> DrawerTemplateJournal.read(journal));
        assertThrows(IOException.class, () -> DrawerTemplateJournal.record(journal, 1, payload("new")));
        assertTrue(Files.isDirectory(journal));
    }

    @Test
    void unacceptedTemporaryFileBlocksAllOperationsAndPreservesBothFiles() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        String accepted = payload("accepted");
        DrawerTemplateJournal.record(journal, 1, accepted);
        Path temporary = journal.resolveSibling(journal.getFileName() + ".tmp");
        Files.writeString(temporary, "interrupted write");
        byte[] before = Files.readAllBytes(journal);
        assertThrows(IOException.class, () -> DrawerTemplateJournal.read(journal));
        assertThrows(IOException.class, () -> DrawerTemplateJournal.record(journal, 2, payload("next")));
        assertThrows(IOException.class, () -> DrawerTemplateJournal.removeCommitted(journal, Map.of(1, accepted)));
        assertThrows(IOException.class, () -> DrawerTemplateJournal.retireStartup(journal, Map.of(1, accepted)));
        assertArrayEquals(before, Files.readAllBytes(journal));
        assertEquals("interrupted write", Files.readString(temporary));
        Files.delete(temporary);
        DrawerTemplateJournal.record(journal, 2, payload("next"));
        assertEquals(Map.of(1, accepted, 2, payload("next")), DrawerTemplateJournal.read(journal));
    }

    @Test
    void temporaryWithoutMainIsNotAnEmptyJournal() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        Path temporary = journal.resolveSibling(journal.getFileName() + ".tmp");
        Files.createDirectory(temporary);
        assertThrows(IOException.class, () -> DrawerTemplateJournal.requireSafePaths(journal));
        assertThrows(IOException.class, () -> DrawerTemplateJournal.record(journal, 1, payload("next")));
        assertFalse(Files.exists(journal));
        assertTrue(Files.isDirectory(temporary));
    }

    @Test
    void startupRetirementRequiresTheEntireVerifiedReceiptSet() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        String first = payload("original");
        String second = payload("other");
        DrawerTemplateJournal.record(journal, 1, first);
        DrawerTemplateJournal.record(journal, 2, second);
        byte[] before = Files.readAllBytes(journal);
        assertThrows(IOException.class, () -> DrawerTemplateJournal.retireStartup(journal, Map.of(1, first)));
        assertThrows(IOException.class, () -> DrawerTemplateJournal.retireStartup(journal, Map.of(1, second, 2, second)));
        assertArrayEquals(before, Files.readAllBytes(journal));
        DrawerTemplateJournal.retireStartup(journal, Map.of(1, first, 2, second));
        assertFalse(Files.exists(journal));
        assertTrue(DrawerTemplateJournal.read(journal).isEmpty());
    }

    @Test
    void concurrentWritersAndCleanupPreserveEveryOutstandingIdentity() throws Exception {
        Path journal = DrawerTemplateJournal.pathFor(directory);
        var executor = Executors.newFixedThreadPool(4);
        try {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int value = 1; value <= 40; value++) {
                final int id = value;
                futures.add(executor.submit(() -> {
                    try {
                        DrawerTemplateJournal.record(journal, id, payload("item-" + id));
                        if ((id & 1) == 0) {
                            DrawerTemplateJournal.removeCommitted(journal, Map.of(id, payload("item-" + id)));
                        }
                    } catch (IOException exception) {
                        throw new IllegalStateException(exception);
                    }
                }));
            }
            for (var future : futures) future.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
        Map<Integer, String> pending = DrawerTemplateJournal.read(journal);
        assertEquals(20, pending.size());
        for (int id = 1; id <= 40; id++) {
            assertEquals((id & 1) == 1 ? payload("item-" + id) : null, pending.get(id));
        }
    }

    private static String payload(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}

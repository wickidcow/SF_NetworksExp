package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Fail closed before admitting drawer gameplay when amount recovery is uncertain. */
final class DrawerAmountStartupGate {
    private DrawerAmountStartupGate() {
    }

    static void requireSafePaths(Path journal) throws IOException {
        Path temporary = journal.resolveSibling(journal.getFileName() + ".tmp");
        // A leftover publication tail can contain newer intent than the main file.
        // Do not infer whether it is complete, delete it, or replay it automatically.
        if (!Files.notExists(temporary, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Ambiguous Networks amount recovery journal temporary file: " + temporary);
        }
        if (!Files.notExists(journal, LinkOption.NOFOLLOW_LINKS)
            && !Files.isRegularFile(journal, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unsafe Networks amount recovery journal path: " + journal);
        }
    }

    static void requireReplayComplete(boolean drained, boolean workerRunning, boolean accepting,
                                      boolean inFlight, long failures, long rejected, long cancelled, String status) {
        if (!drained || !workerRunning || !accepting || inFlight || failures != 0 || rejected != 0 || cancelled != 0
            || !("recovery-empty".equals(status) || "recovery-complete".equals(status))) {
            throw new IllegalStateException("Networks drawer startup recovery not confirmed (" + status
                + "); preserve the database and recovery receipts before retrying.");
        }
    }
}

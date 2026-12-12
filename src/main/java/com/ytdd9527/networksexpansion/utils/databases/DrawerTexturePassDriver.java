package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Bounded worker-side orchestration. Completion requires a new empty, fully classified scan. */
final class DrawerTexturePassDriver {
    private DrawerTexturePassDriver() { }

    record Batch<T>(T proof, List<Integer> ids, int scanned, int remaining, int unresolved) {
        Batch {
            Objects.requireNonNull(proof);
            ids = List.copyOf(ids);
        }
    }

    interface Work<T> {
        Batch<T> review() throws Exception;
        void commitAndArchive(Batch<T> batch) throws Exception;
        void complete(Batch<T> empty) throws Exception;
    }

    static <T> int run(Work<T> work, BooleanSupplier owned) throws Exception {
        Objects.requireNonNull(work);
        Objects.requireNonNull(owned);
        Set<Integer> committed = new HashSet<>();
        int expectedRows = -1;
        int expectedCandidates = -1;
        while (true) {
            requireOwner(owned);
            var batch = Objects.requireNonNull(work.review());
            requireOwner(owned);
            int selected = batch.ids().size();
            int scanned = batch.scanned();
            int remaining = batch.remaining();
            int unresolved = batch.unresolved();
            if (scanned < 0 || scanned > 16_384 || selected > 128 || remaining < 0 || unresolved < 0
                    || (long) selected + remaining + unresolved > scanned
                    || (expectedRows >= 0 && scanned != expectedRows)
                    || (expectedCandidates >= 0 && (long) selected + remaining != expectedCandidates)) {
                throw new IOException("Drawer pass coverage changed between reviews");
            }
            if (unresolved != 0) throw new IOException("Drawer pass has protected, failed or unclassified templates: " + unresolved);
            expectedRows = scanned;
            if (selected == 0) {
                if (remaining != 0) throw new IOException("Drawer pass cannot make bounded progress");
                requireOwner(owned);
                work.complete(batch);
                return committed.size();
            }
            Set<Integer> unique = new HashSet<>(batch.ids());
            if (unique.size() != selected || unique.stream().anyMatch(id -> id < 0 || committed.contains(id))
                    || (long) committed.size() + selected + remaining > scanned) {
                throw new IOException("Drawer pass repeated or invalid candidate identity");
            }
            requireOwner(owned);
            work.commitAndArchive(batch);
            requireOwner(owned);
            committed.addAll(unique);
            expectedCandidates = remaining;
        }
    }

    private static void requireOwner(BooleanSupplier owned) throws IOException {
        if (!owned.getAsBoolean()) throw new IOException("Drawer pass ownership or authorization lost");
    }
}

package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTexturePassDriverTest {
    private static DrawerTexturePassDriver.Batch<String> batch(int scanned, int remaining, int unresolved, Integer... ids) {
        return new DrawerTexturePassDriver.Batch<>("proof", List.of(ids), scanned, remaining, unresolved);
    }

    private static final class Work implements DrawerTexturePassDriver.Work<String> {
        private final ArrayDeque<DrawerTexturePassDriver.Batch<String>> queue;
        int reads;
        int commits;
        int completions;
        boolean failArchive;

        Work(List<DrawerTexturePassDriver.Batch<String>> batches) {
            queue = new ArrayDeque<>(batches);
        }

        @Override public DrawerTexturePassDriver.Batch<String> review() {
            reads++;
            return queue.removeFirst();
        }

        @Override public void commitAndArchive(DrawerTexturePassDriver.Batch<String> batch) throws IOException {
            commits++;
            if (failArchive) throw new IOException("Injected archive failure");
        }

        @Override public void complete(DrawerTexturePassDriver.Batch<String> batch) {
            assertTrue(batch.ids().isEmpty());
            completions++;
        }
    }

    @Test void multipleBatchesRequireIndependentEmptyReview() throws Exception {
        var first = new DrawerTexturePassDriver.Batch<>("proof", IntStream.range(0, 128).boxed().toList(), 130, 2, 0);
        var work = new Work(List.of(first, batch(130, 0, 0, 128, 129), batch(130, 0, 0)));
        assertEquals(130, DrawerTexturePassDriver.run(work, () -> true));
        assertEquals(2, work.commits);
        assertEquals(3, work.reads);
        assertEquals(1, work.completions);
    }

    @Test void repeatedIdentityOrChangedCountsCannotComplete() {
        for (var second : List.of(batch(2, 0, 0, 1), batch(3, 0, 0, 2), batch(2, 0, 0))) {
            var work = new Work(List.of(batch(2, 1, 0, 1), second));
            assertThrows(IOException.class, () -> DrawerTexturePassDriver.run(work, () -> true));
            assertEquals(1, work.commits);
            assertEquals(0, work.completions);
        }
    }

    @Test void unresolvedOrNonProgressingSelectionCannotWrite() {
        for (var invalid : List.of(batch(2, 0, 1, 1), batch(2, 1, 0), batch(2, 0, 0, 1, 1),
                batch(1, 0, 0, -1), batch(16_385, 0, 0), batch(1, Integer.MAX_VALUE, 1, 1))) {
            var work = new Work(List.of(invalid));
            assertThrows(IOException.class, () -> DrawerTexturePassDriver.run(work, () -> true));
            assertEquals(0, work.commits);
            assertEquals(0, work.completions);
        }
    }

    @Test void ownershipLossAndArchiveFailureNeverComplete() {
        for (int cutoff = 0; cutoff < 7; cutoff++) {
            int limit = cutoff;
            var calls = new AtomicInteger();
            BooleanSupplier owned = () -> calls.getAndIncrement() < limit;
            var work = new Work(List.of(batch(1, 0, 0, 1), batch(1, 0, 0)));
            assertThrows(IOException.class, () -> DrawerTexturePassDriver.run(work, owned));
            assertEquals(0, work.completions);
        }
        var work = new Work(List.of(batch(1, 0, 0, 1), batch(1, 0, 0)));
        work.failArchive = true;
        assertThrows(IOException.class, () -> DrawerTexturePassDriver.run(work, () -> true));
        assertEquals(1, work.commits);
        assertEquals(0, work.completions);
    }
}

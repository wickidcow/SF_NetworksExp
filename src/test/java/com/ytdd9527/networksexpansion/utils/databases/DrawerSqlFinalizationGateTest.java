package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class DrawerSqlFinalizationGateTest {
    private static final class Fixture {
        final List<String> trace = new ArrayList<>();
        final AtomicBoolean owned = new AtomicBoolean(true);
        final AtomicBoolean authorized = new AtomicBoolean(true);
        final AtomicBoolean retired = new AtomicBoolean(false);
        final AtomicLong clock = new AtomicLong();
        int failureAt = -1;
        int ownerLostAt = -1;
        boolean acceptCompletion = true;
        boolean acknowledge = true;

        void step(int index, String value) throws IOException {
            trace.add(value);
            if (failureAt == index) throw new IOException("controlled failure at " + value);
            if (ownerLostAt == index) owned.set(false);
        }

        void run() throws Exception {
            DrawerSqlFinalizationGate.finish(new DrawerSqlFinalizationGate.Evidence() {
                @Override public void verifyUnacknowledgedLedger() throws Exception {
                    step(0, "pre-readback");
                }
                @Override public void commitOwnerVerification() throws Exception {
                    step(1, "owner-commit+checkpoint");
                }
                @Override public void verifyCommittedLedger() throws Exception {
                    step(2, "committed-readback");
                }
            }, owned::get, authorized::get, () -> {
                trace.add("core-complete");
                if (!acceptCompletion) return false;
                authorized.set(false);
                return true;
            }, retired::get, clock::get, () -> {
                trace.add("observe-only");
                if (acknowledge) retired.set(true);
                clock.incrementAndGet();
            }, 4);
        }
    }

    @Test void ownerVerificationIsDurableBeforeCoreMayRetire() throws Exception {
        var f = new Fixture();
        f.run();
        assertEquals(List.of("pre-readback", "owner-commit+checkpoint", "committed-readback",
            "core-complete", "observe-only"), f.trace);
        assertFalse(f.authorized.get());
        assertTrue(f.retired.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void noCoreCompletionAfterAnyReadbackOrUncertainCommitFailure(int phase) {
        var f = new Fixture();
        f.failureAt = phase;
        assertThrows(IOException.class, f::run);
        assertEquals(phase + 1, f.trace.size());
        assertFalse(f.trace.contains("core-complete"));
        assertFalse(f.retired.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void noCoreCompletionWhenOwnerRetiresDuringAnyProof(int phase) {
        var f = new Fixture();
        f.ownerLostAt = phase;
        assertThrows(IOException.class, f::run);
        assertEquals(phase + 1, f.trace.size());
        assertFalse(f.trace.contains("core-complete"));
    }

    @Test void foreignOrAlreadyRetiredGrantDoesNotReadOrWriteEvidence() {
        var f = new Fixture();
        f.retired.set(true);
        assertThrows(IOException.class, f::run);
        assertTrue(f.trace.isEmpty());
        f.retired.set(false);
        f.authorized.set(false);
        assertThrows(IOException.class, f::run);
        assertTrue(f.trace.isEmpty());
    }

    @Test void coreRefusalDoesNotReplayOwnerCommit() {
        var f = new Fixture();
        f.acceptCompletion = false;
        assertThrows(IOException.class, f::run);
        assertEquals(List.of("pre-readback", "owner-commit+checkpoint", "committed-readback",
            "core-complete"), f.trace);
    }

    @Test void lostCoreAcknowledgementDoesNotPerformAnyMoreSql() {
        var f = new Fixture();
        f.acknowledge = false;
        assertThrows(IOException.class, f::run);
        assertEquals(List.of("pre-readback", "owner-commit+checkpoint", "committed-readback",
            "core-complete"), f.trace.subList(0, 4));
        assertEquals(4, f.trace.stream().filter("observe-only"::equals).count());
        assertFalse(f.retired.get());
    }

    @Test void interruptBeforeEvidencePreservesCheckpoint() {
        var f = new Fixture();
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, f::run);
            assertTrue(f.trace.isEmpty());
        } finally {
            Thread.interrupted();
        }
    }
}

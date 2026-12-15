package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureRetirementGateTest {
    @Test
    void boundedWaitRequiresAcknowledgementBeforeTimeoutAndOwnerLoss() throws Exception {
        var random = new Random(84);
        for (int i = 0; i < 1000; i++) {
            long timeout = 1 + random.nextInt(100);
            long ackAt = random.nextInt(120);
            long lostAt = random.nextInt(120);
            var clock = new AtomicLong();
            if (ackAt < timeout && ackAt < lostAt) {
                DrawerTextureRetirementGate.await(() -> clock.get() >= ackAt, () -> clock.get() < lostAt,
                    clock::get, clock::incrementAndGet, timeout);
            } else {
                assertThrows(IOException.class, () -> DrawerTextureRetirementGate.await(
                    () -> clock.get() >= ackAt, () -> clock.get() < lostAt,
                    clock::get, clock::incrementAndGet, timeout));
            }
            assertEquals(Math.min(ackAt, Math.min(timeout, lostAt)), clock.get());
        }
    }

    @Test
    void ownerLossDuringAcknowledgementCannotAdmit() {
        var owner = new AtomicBoolean(true);
        assertThrows(IOException.class, () -> DrawerTextureRetirementGate.await(
            () -> { owner.set(false); return true; }, owner::get, () -> 0L, () -> {}, 1));
    }

    @Test
    void interruptedOrInvalidWaitRefusesAdmission() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> DrawerTextureRetirementGate.await(
                () -> true, () -> true, () -> 0L, () -> {}, 1));
        } finally {
            assertTrue(Thread.interrupted());
        }
        assertThrows(IllegalArgumentException.class, () -> DrawerTextureRetirementGate.await(
            () -> true, () -> true, () -> 0L, () -> {}, 0));
    }

    @Test
    void monotonicClockWrapDoesNotExtendWait() throws Exception {
        var clock = new AtomicLong(Long.MAX_VALUE - 2);
        DrawerTextureRetirementGate.await(() -> clock.get() == Long.MIN_VALUE, () -> true,
            clock::get, clock::incrementAndGet, 10);
        assertEquals(Long.MIN_VALUE, clock.get());
    }
}

package io.github.sefiraat.networks.network.stackcaches;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;

class QuantumBulkAdmissionTest {
    @Test
    void longExactPartialAndVoidPreserveCapacity() {
        long huge = 1_374_252_095_126_592L;
        assertEquals(new QuantumBulkAdmission.Plan(90L, huge),
            QuantumBulkAdmission.plan(90L, 100L, huge, false, true));
        assertEquals(new QuantumBulkAdmission.Plan(100L, huge - 10L),
            QuantumBulkAdmission.plan(90L, 100L, huge, false, false));
        assertEquals(new QuantumBulkAdmission.Plan(90L + huge, 0L),
            QuantumBulkAdmission.plan(90L, Long.MAX_VALUE, huge, false, true));
        assertEquals(new QuantumBulkAdmission.Plan(Long.MAX_VALUE, 0L),
            QuantumBulkAdmission.plan(Long.MAX_VALUE - 2L, Long.MAX_VALUE, Long.MAX_VALUE, true, true));
    }

    @Test
    void malformedBalancesAreNotRewritten() {
        assertEquals(new QuantumBulkAdmission.Plan(-1L, 5L),
            QuantumBulkAdmission.plan(-1L, Long.MAX_VALUE, 5L, true, false));
        assertEquals(new QuantumBulkAdmission.Plan(5L, 1L),
            QuantumBulkAdmission.plan(5L, 4L, 1L, false, false));
        assertEquals(new QuantumBulkAdmission.Plan(5L, 0L),
            QuantumBulkAdmission.plan(5L, 10L, Long.MIN_VALUE, false, true));
    }

    @Test
    void deterministicLongOffersAgreeWithUnboundedArithmetic() {
        Random random = new Random(20261205L);
        for (int i = 0; i < 10000; i++) {
            long limit = random.nextLong() & Long.MAX_VALUE;
            long current = Math.min(random.nextLong() & Long.MAX_VALUE, limit);
            long offered = random.nextLong() & Long.MAX_VALUE;
            boolean voidExcess = random.nextBoolean();
            boolean exact = random.nextBoolean();
            BigInteger c = BigInteger.valueOf(current);
            BigInteger free = BigInteger.valueOf(limit).subtract(c);
            BigInteger input = BigInteger.valueOf(offered);
            BigInteger accepted = exact && !voidExcess && input.compareTo(free) > 0
                ? BigInteger.ZERO : input.min(free);
            var plan = QuantumBulkAdmission.plan(current, limit, offered, voidExcess, exact);
            assertEquals(c.add(accepted).longValueExact(), plan.stored());
            assertEquals(voidExcess ? 0L : input.subtract(accepted).longValueExact(), plan.remainder());
        }
    }
}

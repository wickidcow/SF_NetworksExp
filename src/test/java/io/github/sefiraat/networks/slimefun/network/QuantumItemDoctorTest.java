package io.github.sefiraat.networks.slimefun.network;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class QuantumItemDoctorTest {
    @Test void onlyPositiveExactlyRepresentableModelIdsAreAccepted() {
        assertTrue(QuantumItemDoctor.validTarget(2200308F));
        assertTrue(QuantumItemDoctor.validTarget(1F));
        for (float value : new float[]{0F, -0F, -1F, 1.5F, Float.NaN, Float.POSITIVE_INFINITY, 16777218F}) {
            assertFalse(QuantumItemDoctor.validTarget(value));
        }
    }
}

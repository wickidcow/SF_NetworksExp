package io.github.sefiraat.networks.network.stackcaches;

/** Pure, overflow-safe planning for a single long-sized Quantum offer. */
final class QuantumBulkAdmission {
    private QuantumBulkAdmission() {
    }

    static Plan plan(long current, long limit, long offered, boolean voidExcess, boolean exact) {
        if (offered <= 0L) return new Plan(current, 0L);
        if (current < 0L || limit < current) return new Plan(current, offered);
        final long free = limit - current;
        if (exact && !voidExcess && offered > free) return new Plan(current, offered);
        final long accepted = Math.min(offered, free);
        return new Plan(current + accepted, voidExcess ? 0L : offered - accepted);
    }

    record Plan(long stored, long remainder) {
    }
}

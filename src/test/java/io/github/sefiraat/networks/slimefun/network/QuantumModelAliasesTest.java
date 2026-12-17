package io.github.sefiraat.networks.slimefun.network;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Properties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantumModelAliasesTest {
    @Test void noRangesCrossItemReuseOrArbitraryTargets() {
        assertFalse(QuantumModelAliases.allows("COPPER_WIRE", 2305060, 2200308));
        assertFalse(QuantumModelAliases.allows("IE_ENDER_ESSENCE", 2305061, 2302034));
        assertFalse(QuantumModelAliases.allows("IE_ENDER_ESSENCE", 2305060, 2302035));
        assertFalse(QuantumModelAliases.allows("IE_ENDER_ESSENCE", 2302034, 2305060));
        assertFalse(QuantumModelAliases.allows("IE_ENDER_ESSENCE", 2305060.5F, 2302034));
        assertFalse(QuantumModelAliases.allows("IE_ENDER_ESSENCE", 2305060, 2305060));
    }

    @Test void acceptsOnlyThePinnedCoreResourcePair() throws Exception {
        byte[] models = read("/item-models.yml");
        byte[] aliases = read("/item-model-refresh-aliases.properties");
        if (!hash(models).equals("b7f8a5c3fc7ff2d1f377c84c4d7792301fbc0dde313dc28da0a93abcdf01972c")
            || !hash(aliases).equals("4ded13d775a897eb892b1191e872d393afff0bf432d2bed4b63d4540651fac8b")) {
            assertFalse(QuantumModelAliases.allows("IE_ENDER_ESSENCE", 2305060, 2302034));
            return;
        }
        Properties pairs = new Properties();
        pairs.load(new java.io.ByteArrayInputStream(aliases));
        assertEquals(106, pairs.size());
        for (String id : pairs.stringPropertyNames()) {
            String[] pair = pairs.getProperty(id).split(",");
            assertTrue(QuantumModelAliases.allows(id, Float.parseFloat(pair[0]), Float.parseFloat(pair[1])), id);
        }
    }

    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static byte[] read(String resource) throws IOException {
        try (var input = SlimefunItem.class.getResourceAsStream(resource)) {
            return input == null ? new byte[0] : input.readAllBytes();
        }
    }
}

package io.github.sefiraat.networks.slimefun.network;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;

/** Only the reviewed Slimefun Legacy v84 same-ID migrations. Other cores retain zero/absent support. */
final class QuantumModelAliases {
    private static final String MAP = "b7f8a5c3fc7ff2d1f377c84c4d7792301fbc0dde313dc28da0a93abcdf01972c";
    private static final String ALIASES = "4ded13d775a897eb892b1191e872d393afff0bf432d2bed4b63d4540651fac8b";
    private static final Map<String, Pair> APPROVED = load();
    private record Pair(int old, int target) { }

    private QuantumModelAliases() { }

    static boolean allows(String id, float previous, float target) {
        if (!QuantumItemDoctor.validTarget(previous) || !QuantumItemDoctor.validTarget(target)) return false;
        Pair pair = APPROVED.get(id);
        return pair != null && previous == pair.old && target == pair.target && previous != target;
    }

    private static Map<String, Pair> load() {
        try {
            verified("/item-models.yml", MAP);
            var properties = new Properties();
            properties.load(new ByteArrayInputStream(verified("/item-model-refresh-aliases.properties", ALIASES)));
            Map<String, Pair> entries = new HashMap<>();
            for (String id : properties.stringPropertyNames()) {
                String[] pair = properties.getProperty(id).split(",", -1);
                if (pair.length != 2) return Map.of();
                entries.put(id, new Pair(Integer.parseInt(pair[0]), Integer.parseInt(pair[1])));
            }
            return Map.copyOf(entries);
        } catch (IOException | NoSuchAlgorithmException | RuntimeException unavailable) {
            return Map.of();
        }
    }

    private static byte[] verified(String path, String digest) throws IOException, NoSuchAlgorithmException {
        try (var stream = SlimefunItem.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing model resource");
            byte[] bytes = stream.readNBytes(2 * 1024 * 1024 + 1);
            if (!digest.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))) {
                throw new IOException("Unrecognized model resource");
            }
            return bytes;
        }
    }
}

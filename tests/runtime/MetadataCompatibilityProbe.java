package networksprobe;

import com.balugaq.netex.utils.MapUtil;
import com.ytdd9527.networksexpansion.implementation.machines.manual.ItemDifferenter;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** Native production map reader/writer/render parity; never packaged in Networks. */
public final class MetadataCompatibilityProbe {
    private static final String IMAGE = "/textures/layer/terminal.png";
    // Independent RGB decode of the unchanged, checked-in 128x128 terminal PNG.
    private static final String PIXELS_SHA256 = "fa077274c1363a539604a3df6b4818185f40ff8f141aeda32ad9c1d164d5774d";
    private static final String[] NAMES = {"red", "green", "absent"};

    private MetadataCompatibilityProbe() {}

    public static void verify(JavaPlugin plugin, String phase) throws Exception {
        require("seed".equals(phase) || "verify".equals(phase), "Unknown native map phase");
        Path directory = plugin.getDataFolder().toPath().getParent().resolve("native-map-compatibility");
        Files.createDirectories(directory);
        Path renderFile = directory.resolve("render.bin");
        ItemStack rendered = "seed".equals(phase) ? item(null, null) : read(renderFile);
        byte[] previous = "verify".equals(phase) ? Files.readAllBytes(renderFile) : null;
        MapView view = MapUtil.apply(rendered, IMAGE);
        require(view != null && view.isLocked() && view.getScale() == MapView.Scale.FARTHEST,
            "Production map writer lost view, lock or scale");
        MapMeta renderedMeta = (MapMeta) rendered.getItemMeta();
        require(renderedMeta.isScaling() && renderedMeta.getMapView().getId() == view.getId(),
            "Production map writer changed view association or scaling");
        if ("1.21.11".equals(Bukkit.getMinecraftVersion())) {
            require(renderedMeta.hasColor() && Color.GREEN.equals(renderedMeta.getColor()),
                "Production map writer lost the supported baseline green tint");
        }
        requireSentinel(rendered);
        if (previous != null) {
            require(Arrays.equals(previous, rendered.serializeAsBytes()),
                "Production reattachment changed saved map metadata after restart");
        }
        persistOrVerify(renderFile, rendered.serializeAsBytes(), phase);
        byte[] pixels = renderPixels(view);
        require(PIXELS_SHA256.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pixels))),
            "Production map renderer changed the exact original terminal pixels");
        persistOrVerify(directory.resolve("render-pixels.bin"), pixels, phase);

        Color[] colors = {Color.RED, Color.GREEN, null};
        ItemStack[] maps = new ItemStack[NAMES.length];
        byte[][] bytes = new byte[NAMES.length][];
        for (int index = 0; index < NAMES.length; index++) {
            Path file = directory.resolve(NAMES[index] + ".bin");
            maps[index] = "seed".equals(phase) ? item(view, colors[index]) : read(file);
            bytes[index] = maps[index].serializeAsBytes();
            requireSentinel(maps[index]);
            if ("1.21.11".equals(Bukkit.getMinecraftVersion())) {
                MapMeta meta = (MapMeta) maps[index].getItemMeta();
                require(meta.hasColor() == (colors[index] != null)
                        && Objects.equals(meta.getColor(), colors[index]),
                    "Native baseline changed a historical tint: " + NAMES[index]);
            }
            ItemStack clone = maps[index].clone();
            ItemStack decoded = ItemStack.deserializeBytes(bytes[index]);
            for (ItemStack copy : List.of(clone, decoded)) {
                requireSentinel(copy);
                require(Arrays.equals(bytes[index], copy.serializeAsBytes()), "Native map clone/binary bytes changed");
                require("eq".equals(ItemDifferenter.calc(maps[index], copy))
                        && "eq".equals(ItemDifferenter.calc(copy, maps[index])), "Map self comparison changed");
            }
            persistOrVerify(file, bytes[index], phase);
        }
        for (int i = 0; i < maps.length; i++) {
            for (int j = 0; j < maps.length; j++) {
                MapMeta first = (MapMeta) maps[i].getItemMeta(), second = (MapMeta) maps[j].getItemMeta();
                String expected = legacyDifference(first, second);
                require(Objects.equals(expected, ItemDifferenter.canQuickEscapeMetaVariant(first, second)),
                    "Native production map comparison differs from the original runtime contract");
                require(Objects.equals(expected, legacyDifference(second, first)), "Legacy map oracle is asymmetric");
                if ("1.21.11".equals(Bukkit.getMinecraftVersion()) && i != j) {
                    require(expected != null && !maps[i].isSimilar(maps[j]), "Different baseline map tints coalesced");
                }
                require(Arrays.equals(bytes[i], maps[i].serializeAsBytes())
                        && Arrays.equals(bytes[j], maps[j].serializeAsBytes()), "Read-only map comparison mutated bytes");
            }
        }
        // A different physical map view still takes priority over its color.
        ItemStack otherView = item(Bukkit.createMap(Bukkit.getWorlds().getFirst()), Color.RED);
        require("neq.map.view.get".equals(ItemDifferenter.canQuickEscapeMetaVariant(
            (MapMeta) maps[0].getItemMeta(), (MapMeta) otherView.getItemMeta())),
            "Distinct map views became equivalent");
        plugin.getLogger().info("NATIVE MAP COMPATIBILITY PASS phase=" + phase
            + " cases=3 amount=7 legacyReaderParity=true baselineTintPreserved=true"
            + " mapViewDistinct=true rendererPixelsExact=true typedPdcExact=true seedBytesUnchanged=true");
    }

    private static ItemStack item(MapView view, Color tint) {
        ItemStack item = new ItemStack(Material.FILLED_MAP, 7);
        MapMeta meta = (MapMeta) item.getItemMeta();
        if (view != null) meta.setMapView(view);
        // Seed authentic old-runtime tint via the original public writer.
        if ("1.21.11".equals(Bukkit.getMinecraftVersion())) meta.setColor(tint);
        meta.getPersistentDataContainer().set(key("map_owner"), PersistentDataType.STRING, "native-map-compatibility");
        meta.getPersistentDataContainer().set(key("map_ledger"), PersistentDataType.LONG, 7311123456L);
        meta.getPersistentDataContainer().set(key("map_payload"), PersistentDataType.BYTE_ARRAY, new byte[]{-1, 0, 42});
        require(item.setItemMeta(meta), "Native map metadata refused");
        return item;
    }

    private static ItemStack read(Path file) throws Exception {
        require(Files.isRegularFile(file) && Files.size(file) > 0 && Files.size(file) <= 1_048_576,
            "Missing native map seed fixture");
        return ItemStack.deserializeBytes(Files.readAllBytes(file));
    }

    private static void persistOrVerify(Path file, byte[] bytes, String phase) throws Exception {
        if ("seed".equals(phase)) Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
        else require(Files.isRegularFile(file) && Arrays.equals(bytes, Files.readAllBytes(file)),
            "Native map seed changed across separate JVMs: " + file.getFileName());
    }

    private static void requireSentinel(ItemStack item) {
        require(item.getType() == Material.FILLED_MAP && item.getAmount() == 7, "Native map type/quantity changed");
        var pdc = item.getItemMeta().getPersistentDataContainer();
        require(pdc.getKeys().equals(Set.of(key("map_owner"), key("map_ledger"), key("map_payload")))
                && "native-map-compatibility".equals(pdc.get(key("map_owner"), PersistentDataType.STRING))
                && Long.valueOf(7311123456L).equals(pdc.get(key("map_ledger"), PersistentDataType.LONG))
                && Arrays.equals(new byte[]{-1, 0, 42}, pdc.get(key("map_payload"), PersistentDataType.BYTE_ARRAY)),
            "Native map typed PDC changed");
    }

    // Original comparator, kept only as an independent native before/after oracle.
    private static String legacyDifference(MapMeta first, MapMeta second) {
        if (first.hasMapView() != second.hasMapView()) return "neq.map.view.has";
        boolean firstColor = first.hasColor(), secondColor = second.hasColor();
        if (firstColor != secondColor) return "neq.map.color.has";
        if (first.hasMapView() && !Objects.equals(first.getMapView(), second.getMapView())) return "neq.map.view.get";
        if (firstColor && !Objects.equals(first.getColor(), second.getColor())) return "neq.map.color.get";
        return null;
    }

    private static byte[] renderPixels(MapView view) {
        AtomicInteger draws = new AtomicInteger();
        AtomicReference<BufferedImage> image = new AtomicReference<>();
        MapCanvas canvas = (MapCanvas) Proxy.newProxyInstance(MapCanvas.class.getClassLoader(),
            new Class<?>[]{MapCanvas.class}, (proxy, method, args) -> {
                if (!method.getName().equals("drawImage")) throw new AssertionError("Unexpected canvas call: " + method);
                require((int) args[0] == 0 && (int) args[1] == 0 && args[2] instanceof BufferedImage,
                    "Renderer changed image origin or representation");
                draws.incrementAndGet();
                image.set((BufferedImage) args[2]);
                return null;
            });
        List<MapRenderer> renderers = view.getRenderers().stream()
            .filter(renderer -> renderer.getClass().getEnclosingClass() == MapUtil.class).toList();
        require(renderers.size() == 1, "Production renderer missing or duplicated");
        // Executes the real renderer callback; this is not a connected-client screenshot.
        renderers.getFirst().render(view, canvas, null);
        BufferedImage rendered = image.get();
        require(draws.get() == 1 && rendered != null && rendered.getWidth() == 128 && rendered.getHeight() == 128,
            "Renderer must draw one complete 128x128 image");
        ByteBuffer pixels = ByteBuffer.allocate(128 * 128 * Integer.BYTES);
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) pixels.putInt(rendered.getRGB(x, y));
        return pixels.array();
    }

    private static NamespacedKey key(String name) { return new NamespacedKey("networkstest", name); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

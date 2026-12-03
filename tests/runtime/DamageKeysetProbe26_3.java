package networksprobe;

import com.ytdd9527.networksexpansion.implementation.machines.manual.ItemDifferenter;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.keys.DamageTypeKeys;
import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import io.papermc.paper.registry.set.RegistryKeySet;
import io.papermc.paper.registry.set.RegistrySet;
import io.papermc.paper.registry.tag.Tag;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.damage.DamageType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.tag.DamageTypeTags;

/** Compiled only against the pinned 26.3 native API; never packaged in Networks. */
public final class DamageKeysetProbe26_3 {
    private record Case(String id, RegistryKeySet<DamageType> types, boolean named) {}

    private DamageKeysetProbe26_3() {}

    public static void verify(JavaPlugin plugin, String phase) throws Exception {
        require("seed".equals(phase) || "verify".equals(phase), "Unknown keyset phase");
        final Registry<DamageType> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.DAMAGE_TYPE);
        final Tag<DamageType> fire = registry.getTag(DamageTypeTagKeys.IS_FIRE);
        final List<TypedKey<DamageType>> fireKeys = new ArrayList<>(fire.values());
        fireKeys.sort(Comparator.comparing(key -> key.key().asString()));
        require(!fireKeys.isEmpty() && fireKeys.size() <= 64
                && new HashSet<>(fireKeys).size() == fireKeys.size(), "Invalid native fire membership");
        for (TypedKey<DamageType> key : fireKeys) registry.getOrThrow(key);
        registry.getOrThrow(DamageTypeKeys.EXPLOSION);
        require(!fireKeys.contains(DamageTypeKeys.EXPLOSION), "Explosion is unexpectedly in IS_FIRE");
        final List<TypedKey<DamageType>> mixed = new ArrayList<>(fireKeys);
        mixed.add(DamageTypeKeys.EXPLOSION);
        mixed.sort(Comparator.comparing(key -> key.key().asString()));
        final List<Case> cases = List.of(
            new Case("named-fire", fire, true),
            new Case("equivalent-direct", RegistrySet.keySet(RegistryKey.DAMAGE_TYPE, fireKeys), false),
            new Case("nonfire-direct", RegistrySet.keySet(RegistryKey.DAMAGE_TYPE, DamageTypeKeys.EXPLOSION), false),
            new Case("mixed-direct", RegistrySet.keySet(RegistryKey.DAMAGE_TYPE, mixed), false),
            new Case("absent", null, false));

        final Path plugins = plugin.getDataFolder().toPath().getParent();
        final Path directory = plugins.resolve("native-damage-keysets");
        Files.createDirectories(directory);
        final List<ItemStack> originals = new ArrayList<>();
        final List<byte[]> snapshots = new ArrayList<>();
        final StringBuilder manifest = new StringBuilder();
        for (Case spec : cases) {
            final ItemStack original = new ItemStack(Material.DIAMOND, 7);
            final ItemMeta meta = original.getItemMeta();
            require(meta != null && !meta.hasDamageResistant(), "Diamond default must have no resistance override");
            meta.setDamageResistantTypes(spec.types());
            meta.getPersistentDataContainer().set(key("physical_owner"), PersistentDataType.STRING, "native-damage-keysets");
            meta.getPersistentDataContainer().set(key("fire_ledger"), PersistentDataType.LONG, 7311123456L);
            meta.getPersistentDataContainer().set(key("fire_payload"), PersistentDataType.BYTE_ARRAY, new byte[]{-1, 0, 42});
            require(original.setItemMeta(meta), "Native keyset metadata was rejected");
            final byte[] bytes = original.serializeAsBytes();
            requireSnapshot(spec, original, original, bytes, "setItemMeta");
            requireSnapshot(spec, original, original.clone(), bytes, "clone");
            requireSnapshot(spec, original, ItemStack.deserializeBytes(bytes), bytes, "binary roundtrip");
            final Path fixture = directory.resolve(spec.id() + ".bin");
            if ("seed".equals(phase)) {
                Files.write(fixture, bytes, StandardOpenOption.CREATE_NEW);
            } else {
                require(Files.isRegularFile(fixture) && Files.size(fixture) > 0 && Files.size(fixture) <= 1_048_576,
                    "Keyset seed missing or invalid after clean JVM restart");
                final byte[] saved = Files.readAllBytes(fixture);
                require(Arrays.equals(bytes, saved), "Fresh keyset bytes differ across identical server JVMs");
                requireSnapshot(spec, original, ItemStack.deserializeBytes(saved), saved, "separate JVM restart");
                require(Arrays.equals(saved, Files.readAllBytes(fixture)), "Keyset restart rewrote the seed");
            }
            originals.add(original);
            snapshots.add(bytes);
            manifest.append(spec.id()).append('\t').append(spec.named()).append('\t')
                .append(String.join(",", keys(spec.types()))).append('\n');
        }

        // Preserve the historical named-tag classifier. Direct sets with the
        // same members remain a distinct native representation, not named IS_FIRE.
        for (int i = 0; i < cases.size(); i++) {
            for (int j = i + 1; j < cases.size(); j++) {
                final ItemStack first = originals.get(i), second = originals.get(j);
                require(!first.isSimilar(second) && !second.isSimilar(first), "Distinct native keysets became similar");
                final String forward = ItemDifferenter.calc(first, second);
                final String reverse = ItemDifferenter.calc(second, first);
                require(Objects.equals(forward, reverse), "Keyset diagnostic became asymmetric");
                require("neq.fireresistant".equals(forward) == (cases.get(i).named() != cases.get(j).named()),
                    "Keyset diagnostic changed the exact historical fire predicate");
                require(Arrays.equals(snapshots.get(i), first.serializeAsBytes())
                        && Arrays.equals(snapshots.get(j), second.serializeAsBytes()), "Keyset diagnostics mutated bytes");
            }
        }
        final Path keysFile = directory.resolve("keys.tsv");
        final byte[] keyBytes = manifest.toString().getBytes(StandardCharsets.UTF_8);
        if ("seed".equals(phase)) Files.write(keysFile, keyBytes, StandardOpenOption.CREATE_NEW);
        else require(Arrays.equals(keyBytes, Files.readAllBytes(keysFile)), "Native key membership changed after restart");

        final byte[] importedBytes = Files.readAllBytes(plugins.resolve("native-fire-forward-imported-item.bin"));
        final ItemStack imported = ItemStack.deserializeBytes(importedBytes);
        require(imported.getType() == Material.DIAMOND_SWORD && imported.getAmount() == 1,
            "Forward-imported keyset changed material or quantity");
        requireTypes(cases.getFirst(), imported.getItemMeta(), "forward-imported modern named tag");
        require(Arrays.equals(importedBytes, imported.serializeAsBytes()), "Modern keyset inspection mutated forward bytes");
        plugin.getLogger().info("NATIVE FORWARD FIRE KEYSET PASS phase=" + phase + " named=true exactFireMembers=true");
        for (Case spec : cases) {
            plugin.getLogger().info("NATIVE DAMAGE KEYSET PASS phase=" + phase + " case=" + spec.id()
                + " named=" + spec.named() + " material=DIAMOND amount=7 keyCount=" + keys(spec.types()).size()
                + " legacyPredicate=" + spec.named()
                + " copyCloneBinaryParity=true typedPdcPreserved=true seedBytesUnchanged=true symmetricControls=true");
        }
    }

    private static void requireSnapshot(Case spec, ItemStack original, ItemStack candidate,
            byte[] expected, String stage) throws Exception {
        require(candidate.getType() == Material.DIAMOND && candidate.getAmount() == 7,
            "Keyset material/quantity changed: " + stage);
        final ItemMeta meta = candidate.getItemMeta();
        requireTypes(spec, meta, stage);
        require(meta.getPersistentDataContainer().getKeys().equals(Set.of(key("physical_owner"), key("fire_ledger"), key("fire_payload"))),
            "Keyset typed PDC key set changed: " + stage);
        require("native-damage-keysets".equals(meta.getPersistentDataContainer().get(key("physical_owner"), PersistentDataType.STRING))
                && Long.valueOf(7311123456L).equals(meta.getPersistentDataContainer().get(key("fire_ledger"), PersistentDataType.LONG))
                && Arrays.equals(new byte[]{-1, 0, 42}, meta.getPersistentDataContainer().get(key("fire_payload"), PersistentDataType.BYTE_ARRAY)),
            "Keyset typed PDC changed: " + stage);
        require(original.isSimilar(candidate) && candidate.isSimilar(original), "Keyset clone identity changed: " + stage);
        require("eq".equals(ItemDifferenter.calc(original, candidate))
                && "eq".equals(ItemDifferenter.calc(candidate, original)), "Keyset same-item diagnostic changed: " + stage);
        require(Arrays.equals(expected, original.serializeAsBytes()) && Arrays.equals(expected, candidate.serializeAsBytes()),
            "Keyset exact native bytes changed: " + stage);
    }

    @SuppressWarnings("deprecation")
    private static void requireTypes(Case spec, ItemMeta meta, String stage) throws Exception {
        require(meta != null && meta.hasDamageResistant() == (spec.types() != null), "Keyset presence changed: " + stage);
        final RegistryKeySet<DamageType> actual = meta.getDamageResistantTypes();
        require((actual instanceof Tag<?>) == spec.named() && keys(actual).equals(keys(spec.types())),
            "Named/direct keyset representation or exact members changed: " + stage);
        require(spec.named() ? Objects.equals(meta.getDamageResistant(), DamageTypeTags.IS_FIRE) : meta.getDamageResistant() == null,
            "Deprecated native reader changed named/direct behavior: " + stage);
        final Method predicate = ItemDifferenter.class.getDeclaredMethod("isFireResistant", ItemMeta.class);
        predicate.setAccessible(true);
        require(((Boolean) predicate.invoke(null, meta)) == spec.named(), "Production predicate changed: " + stage);
    }

    private static List<String> keys(RegistryKeySet<DamageType> types) {
        return types == null ? List.of() : types.values().stream().map(key -> key.key().asString()).sorted().toList();
    }

    private static NamespacedKey key(String value) { return new NamespacedKey("networkstest", value); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

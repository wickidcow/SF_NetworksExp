package networksprobe;

import com.jeff_media.morepersistentdatatypes.DataType;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.implementation.machines.manual.ItemDifferenter;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.slimefun.NetworkSlimefunItems;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.sefiraat.networks.slimefun.network.QuantumCacheLifecycle;
import io.github.sefiraat.networks.utils.Keys;
import io.github.sefiraat.networks.utils.datatypes.PortableQuantumTextureRefresh;
import io.github.sefiraat.networks.utils.datatypes.PlacedQuantumTextureRefresh;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.function.UnaryOperator;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.tag.DamageTypeTags;

/**
 * A two-process Slimefun storage persistence test. This plugin is included ONLY
 * in a disposable GitHub Actions test server, never in the Networks release.
 *
 * "seed": create a real Quantum block record and inventory, save and STOP.
 * "verify": load that exact world's data in a DIFFERENT Java process, verify
 * both saved data and the inventory, then break the recovered Quantum Storage.
 */
public final class QuantumRestartProbe extends JavaPlugin {

    private static final int X = 112;
    private static final int Y = 100;
    private static final int Z = 112;
    private static final int COUNT = 22;
    private static final int OUTPUT = 64;
    // A real tier-14 capacity, not the artificial Long.MAX_VALUE cache used
    // for arithmetic boundaries in the original disposable bulk fixture.
    private static final long LONG_COUNT = 70_368_744_177_665L;
    private static final int LONG_OUTPUT = 17;
    private static final String OWNER = "persisted-quantum-owner";
    private static final String OWNER_KEY = "physical_owner";

    @Override
    public void onEnable() {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                final String phase = Files.readString(phaseFile(), StandardCharsets.UTF_8).trim();
                verifyNativeFireResistance(phase);
                verifyNativeNondefaultFireResistance(phase);
                verifyForwardNondefaultFireResistance(phase);
                verifyNativeDamageKeysets(phase);
                verifyNativeNegativeDamageResistance(phase);
                verifyNativeMapTint(phase);
                verifyCrossVersionMapTint(phase);
                MetadataCompatibilityProbe.verify(this, phase);
                verifyNativeVanillaCustomModels(phase);
                verifyNativePortableQuantumTextureRefresh(phase);
                verifyNativeHistoricalNameIdentity(phase);
                if ("seed".equals(phase)) {
                    seed();
                } else if ("verify".equals(phase)) {
                    verifyAfterRestart();
                } else {
                    finish("FAIL: unknown restart phase " + phase);
                }
            } catch (Throwable failure) {
                fail("startup phase", failure);
            }
        }, 20L);
    }

    /**
     * Real Paper/Purpur ItemStack metadata test, not a MockBukkit approximation.
     * Keep the legacy IS_FIRE predicate exactly as used by ItemDifferenter;
     * the modern API must not replace it until equivalent saved-item behavior
     * is demonstrated on both supported server families.
     *
     * The seed JVM writes Bukkit's binary ItemStack representation. The verify
     * JVM reads those exact bytes after a clean server restart. A positive PDC
     * sentinel must survive each step, while the server's observed post-copy
     * fire-resistance state is recorded and checked for restart parity.
     */
    @SuppressWarnings("deprecation")
    private void verifyNativeFireResistance(String phase) throws Exception {
        final Path fixture = getDataFolder().toPath().getParent()
            .resolve("native-fire-resistance-item.bin");
        final ItemStack original = new ItemStack(Material.NETHERITE_SWORD);
        final ItemMeta meta = original.getItemMeta();
        require(meta != null, "Native sword must expose ItemMeta");
        meta.setDamageResistant(DamageTypeTags.IS_FIRE);
        meta.getPersistentDataContainer().set(ownerKey(), PersistentDataType.STRING, "native-fire-metadata");
        require(hasFireResistance(meta), "Explicit native fire tag was not retained by ItemMeta");
        require(productionIsFireResistant(meta),
            "Production ItemDifferenter must classify the original explicit native fire tag");
        require(original.setItemMeta(meta), "Native ItemStack refused fire-resistant metadata");
        // Paper/Purpur may discard this tag when copying ItemMeta into ItemStack.
        // Record that server behavior rather than asserting a positive tag survives.
        // Never interpret this fixture as proof of positive-tag persistence.
        requireNativeSentinel(original, "metadata copy");
        final boolean retained = hasFireResistance(original.getItemMeta());
        require(productionIsFireResistant(original.getItemMeta()) == retained,
            "Production fire classifier disagrees with native post-copy metadata");
        final String copiedState = describeFireResistance(original.getItemMeta());
        final byte[] bytes = original.serializeAsBytes();
        requireNativeSentinel(original.clone(), "clone");
        requireNativeSentinel(ItemStack.deserializeBytes(bytes), "binary roundtrip");
        require(hasFireResistance(original.clone().getItemMeta()) == retained,
            "Native clone changed the server's post-copy resistance state");
        require(hasFireResistance(ItemStack.deserializeBytes(bytes).getItemMeta()) == retained,
            "Native binary roundtrip changed the server's post-copy resistance state");
        final Path stateFile = getDataFolder().toPath().getParent()
            .resolve("native-fire-resistance-retained.txt");
        if ("seed".equals(phase)) {
            Files.write(fixture, bytes);
            Files.writeString(stateFile, Boolean.toString(retained), StandardCharsets.UTF_8);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(fixture) && Files.isRegularFile(stateFile),
                "Native resistance fixture or expected server state missing after JVM restart");
            final boolean expected = Boolean.parseBoolean(
                Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            require(expected == retained,
                "Server post-copy fire resistance changed across JVM restart");
            requireNativeSentinel(ItemStack.deserializeBytes(Files.readAllBytes(fixture)), "separate JVM restart");
            require(hasFireResistance(ItemStack.deserializeBytes(Files.readAllBytes(fixture)).getItemMeta()) == expected,
                "Native fire resistance state changed across persisted bytes and JVM restart");
        } else {
            throw new AssertionError("Unknown native fire tag phase: " + phase);
        }
        getLogger().info("NATIVE FIRE TAG OBSERVED phase=" + phase
            + " retainedAfterCopy=" + retained + " state=" + copiedState
            + " cloneBinaryRestartParity=true");
    }

    /**
     * A positive override, separate from the existing netherite/default observation.
     * ItemMeta describes component overrides: setting an item's existing default
     * can disappear from that view without proving that nondefault data is lost.
     * A diamond sword must retain explicit IS_FIRE and its exact native bytes.
     */
    @SuppressWarnings("deprecation")
    private void verifyNativeNondefaultFireResistance(String phase) throws Exception {
        final Path fixture = getDataFolder().toPath().getParent()
            .resolve("native-nondefault-fire-resistance-item.bin");
        final ItemStack original = new ItemStack(Material.DIAMOND_SWORD);
        final ItemMeta meta = original.getItemMeta();
        require(meta != null && !meta.hasDamageResistant(),
            "Nondefault fire fixture must begin without a resistance override");
        meta.setDamageResistant(DamageTypeTags.IS_FIRE);
        meta.getPersistentDataContainer().set(ownerKey(), PersistentDataType.STRING, "native-nondefault-fire");
        meta.getPersistentDataContainer().set(new NamespacedKey("networkstest", "fire_ledger"),
            PersistentDataType.LONG, 7311123456L);
        meta.getPersistentDataContainer().set(new NamespacedKey("networkstest", "fire_payload"),
            PersistentDataType.BYTE_ARRAY, new byte[]{-1, 0, 42});
        require(original.setItemMeta(meta), "Native diamond sword refused explicit fire metadata");
        final byte[] bytes = original.serializeAsBytes();
        requireNondefaultFireSnapshot(original, original, bytes, "setItemMeta");
        requireNondefaultFireSnapshot(original, original.clone(), bytes, "clone");
        requireNondefaultFireSnapshot(original, ItemStack.deserializeBytes(bytes), bytes, "binary roundtrip");

        requireNondefaultFireControls(original, bytes);

        if ("seed".equals(phase)) {
            Files.write(fixture, bytes, StandardOpenOption.CREATE_NEW);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(fixture), "Positive fire fixture missing after clean JVM restart");
            final byte[] saved = Files.readAllBytes(fixture);
            require(saved.length > 0 && saved.length <= 1_048_576,
                "Positive fire fixture is empty or unexpectedly large");
            require(Arrays.equals(bytes, saved), "Fresh positive fixture differs across identical server JVMs");
            requireNondefaultFireSnapshot(original, ItemStack.deserializeBytes(saved), saved, "separate JVM restart");
            require(Arrays.equals(saved, Files.readAllBytes(fixture)), "Restart verification rewrote the seed fixture");
        } else {
            throw new AssertionError("Unknown nondefault fire phase: " + phase);
        }
        getLogger().info("NATIVE NONDEFAULT FIRE TAG PASS phase=" + phase
            + " material=DIAMOND_SWORD amount=1 positiveAfterCopy=true"
            + " cloneBinaryParity=true typedOwnerLedgerPayloadPreserved=true"
            + " nativeBytesUnchanged=true productionPredicateAndControls=true");
    }

    /** Forward-import the same run's actual 1.21.11 bytes without rewriting that input. */
    private void verifyForwardNondefaultFireResistance(String phase) throws Exception {
        if (!"26.3".equals(Bukkit.getMinecraftVersion())) return;
        final Path directory = getDataFolder().toPath().getParent();
        final Path source = directory.resolve("native-nondefault-fire-from-1.21.11.bin");
        final Path importedSeed = directory.resolve("native-fire-forward-imported-item.bin");
        require(Files.isRegularFile(source), "Same-run Purpur positive fire input is missing");
        final byte[] sourceBytes = Files.readAllBytes(source);
        require(sourceBytes.length > 0 && sourceBytes.length <= 1_048_576,
            "Historical positive fire input is empty or unexpectedly large");
        final ItemStack imported = ItemStack.deserializeBytes(sourceBytes);
        // Different DataVersions may legitimately serialize differently. Preserve
        // the original input and compare exact bytes within the destination JVMs.
        final byte[] importedBytes = imported.serializeAsBytes();
        requireNondefaultFireSnapshot(imported, imported, importedBytes, "forward import");
        requireNondefaultFireSnapshot(imported, imported.clone(), importedBytes, "forward import clone");
        requireNondefaultFireSnapshot(imported, ItemStack.deserializeBytes(importedBytes),
            importedBytes, "forward import binary roundtrip");
        requireNondefaultFireControls(imported, importedBytes);

        if ("seed".equals(phase)) {
            Files.write(importedSeed, importedBytes, StandardOpenOption.CREATE_NEW);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(importedSeed), "Forward-import seed missing after clean JVM restart");
            final byte[] saved = Files.readAllBytes(importedSeed);
            require(saved.length > 0 && saved.length <= 1_048_576
                    && Arrays.equals(importedBytes, saved),
                "Repeated forward import changed the destination native bytes");
            final ItemStack restored = ItemStack.deserializeBytes(saved);
            requireNondefaultFireSnapshot(imported, restored, saved, "forward-import separate JVM restart");
            requireNondefaultFireControls(restored, saved);
            require(Arrays.equals(saved, Files.readAllBytes(importedSeed)),
                "Forward-import restart verification rewrote its seed bytes");
        } else {
            throw new AssertionError("Unknown forward fire phase: " + phase);
        }
        require(Arrays.equals(sourceBytes, Files.readAllBytes(source)),
            "Forward-import diagnostics rewrote the historical input");
        getLogger().info("NATIVE FORWARD FIRE TAG PASS phase=" + phase
            + " source=Purpur-1.21.11 destination=Paper-26.3 material=DIAMOND_SWORD amount=1"
            + " positiveRetained=true typedOwnerLedgerPayloadPreserved=true cloneBinaryParity=true"
            + " sourceBytesUnchanged=true productionPredicateAndControls=true");
    }

    private void verifyNativeDamageKeysets(String phase) throws Exception {
        if (!"26.3".equals(Bukkit.getMinecraftVersion())) return;
        try {
            Class.forName("networksprobe.DamageKeysetProbe26_3")
                .getMethod("verify", JavaPlugin.class, String.class).invoke(null, this, phase);
        } catch (InvocationTargetException failure) {
            throw new AssertionError("Native 26.3 keyset fixture failed", failure.getCause());
        }
    }

    @SuppressWarnings("deprecation")
    private void requireNondefaultFireControls(ItemStack original, byte[] bytes) throws Exception {
        // Both controls retain the same material, amount and PDC. They must reach
        // the real fire-resistance diagnostic, not an earlier metadata mismatch.
        for (boolean nonFire : new boolean[]{false, true}) {
            final ItemStack control = original.clone();
            final ItemMeta controlMeta = control.getItemMeta();
            require(controlMeta != null, "Nondefault resistance control lost ItemMeta");
            controlMeta.setDamageResistant(nonFire ? DamageTypeTags.IS_EXPLOSION : null);
            require(control.setItemMeta(controlMeta), "Native resistance control metadata was rejected");
            final ItemMeta copied = control.getItemMeta();
            require(copied != null && copied.hasDamageResistant() == nonFire,
                "Native resistance control did not preserve its explicit presence/absence");
            if (nonFire) {
                require(Objects.equals(copied.getDamageResistant(), DamageTypeTags.IS_EXPLOSION),
                    "Native non-fire control lost its explicit explosion tag");
            }
            require(!productionIsFireResistant(copied), "Non-fire/absent control was classified as fire");
            final byte[] controlBytes = control.serializeAsBytes();
            require(!original.isSimilar(control) && !control.isSimilar(original),
                "Native item identity ignored a nondefault resistance change");
            require("neq.fireresistant".equals(ItemDifferenter.calc(original, control))
                    && "neq.fireresistant".equals(ItemDifferenter.calc(control, original)),
                "Production fire diagnostic missed a positive-versus-control difference");
            require(Arrays.equals(bytes, original.serializeAsBytes())
                    && Arrays.equals(controlBytes, control.serializeAsBytes()),
                "Fire-resistance diagnosis mutated original or control bytes");
        }
    }

    private void requireNondefaultFireSnapshot(ItemStack original, ItemStack candidate,
            byte[] expectedBytes, String stage) throws Exception {
        require(candidate.getType() == Material.DIAMOND_SWORD && candidate.getAmount() == 1,
            "Positive fire material/quantity changed during " + stage);
        final ItemMeta meta = candidate.getItemMeta();
        require(hasFireResistance(meta) && productionIsFireResistant(meta),
            "Explicit nondefault IS_FIRE disappeared during " + stage);
        require(meta.getPersistentDataContainer().getKeys().equals(Set.of(ownerKey(),
                new NamespacedKey("networkstest", "fire_ledger"), new NamespacedKey("networkstest", "fire_payload"))),
            "Positive fire typed PDC key set changed during " + stage);
        require("native-nondefault-fire".equals(meta.getPersistentDataContainer()
                .get(ownerKey(), PersistentDataType.STRING)),
            "Positive fire typed STRING owner changed during " + stage);
        require(Long.valueOf(7311123456L).equals(meta.getPersistentDataContainer()
                .get(new NamespacedKey("networkstest", "fire_ledger"), PersistentDataType.LONG)),
            "Positive fire typed LONG ledger changed during " + stage);
        require(Arrays.equals(new byte[]{-1, 0, 42}, meta.getPersistentDataContainer()
                .get(new NamespacedKey("networkstest", "fire_payload"), PersistentDataType.BYTE_ARRAY)),
            "Positive fire typed BYTE_ARRAY payload changed during " + stage);
        require(original.isSimilar(candidate) && candidate.isSimilar(original),
            "Positive fire native clone identity changed during " + stage);
        require("eq".equals(ItemDifferenter.calc(original, candidate))
                && "eq".equals(ItemDifferenter.calc(candidate, original)),
            "Production positive fire diagnostic changed during " + stage);
        require(Arrays.equals(expectedBytes, candidate.serializeAsBytes())
                && Arrays.equals(expectedBytes, original.serializeAsBytes()),
            "Positive fire native bytes changed during " + stage);
    }

    /**
     * A native negative control for issue #122. The old ItemDifferenter
     * predicate must distinguish explicit IS_FIRE from IS_EXPLOSION and from
     * absent damage resistance, including when native ItemStack metadata
     * copying discards a tag. Compare the ORIGINAL production predicate, not
     * a substitute accessor that could accidentally broaden item matching.
     *
     * These fixtures and their typed PDC sentinels persist into the second
     * clean server JVM. No live inventories or player worlds are involved.
     */
    @SuppressWarnings("deprecation")
    private void verifyNativeNegativeDamageResistance(String phase) throws Exception {
        final Path directory = getDataFolder().toPath().getParent();
        final Path nonFireFixture = directory.resolve("native-nonfire-resistance-item.bin");
        final Path absentFixture = directory.resolve("native-absent-resistance-item.bin");
        final Path stateFile = directory.resolve("native-negative-resistance-observed.txt");

        final ItemStack nonFire = new ItemStack(Material.NETHERITE_SWORD);
        final ItemMeta nonFireMeta = nonFire.getItemMeta();
        require(nonFireMeta != null, "Native non-fire control must expose ItemMeta");
        nonFireMeta.setDamageResistant(DamageTypeTags.IS_EXPLOSION);
        nonFireMeta.getPersistentDataContainer().set(
            ownerKey(), PersistentDataType.STRING, "native-negative-resistance");
        require(nonFireMeta.hasDamageResistant(),
            "Explicit native explosion tag must exist on source ItemMeta");
        require(!productionIsFireResistant(nonFireMeta),
            "ItemDifferenter incorrectly classified source explosion resistance as fire");
        require(nonFire.setItemMeta(nonFireMeta), "Native non-fire ItemMeta copy was rejected");

        final ItemStack absent = new ItemStack(Material.NETHERITE_SWORD);
        final ItemMeta absentMeta = absent.getItemMeta();
        require(absentMeta != null, "Native absent control must expose ItemMeta");
        absentMeta.getPersistentDataContainer().set(
            ownerKey(), PersistentDataType.STRING, "native-negative-resistance");
        require(!absentMeta.hasDamageResistant(), "Unmodified source metadata has unexpected resistance");
        require(absent.setItemMeta(absentMeta), "Native absent ItemMeta copy was rejected");

        final byte[] nonFireBytes = nonFire.serializeAsBytes();
        final byte[] absentBytes = absent.serializeAsBytes();
        requireNegativeDamageControl(nonFire, "non-fire copy");
        requireNegativeDamageControl(absent, "absent copy");
        requireNegativeDamageControl(nonFire.clone(), "non-fire clone");
        requireNegativeDamageControl(absent.clone(), "absent clone");
        requireNegativeDamageControl(ItemStack.deserializeBytes(nonFireBytes), "non-fire binary");
        requireNegativeDamageControl(ItemStack.deserializeBytes(absentBytes), "absent binary");

        // Exact existing comparison semantics: neither non-fire nor absent
        // resistance may be reported as a fire-only mismatch.
        require(!"neq.fireresistant".equals(ItemDifferenter.calc(nonFire, absent)),
            "ItemDifferenter incorrectly distinguished non-fire vs absent as fire");
        require(!"neq.fireresistant".equals(ItemDifferenter.calc(absent, nonFire)),
            "ItemDifferenter negative-control predicate was asymmetric");

        final String observed = describeFireResistance(nonFire.getItemMeta()) + "\n"
            + describeFireResistance(absent.getItemMeta());
        if ("seed".equals(phase)) {
            Files.write(nonFireFixture, nonFireBytes);
            Files.write(absentFixture, absentBytes);
            Files.writeString(stateFile, observed, StandardCharsets.UTF_8);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(nonFireFixture) && Files.isRegularFile(absentFixture)
                    && Files.isRegularFile(stateFile),
                "Native negative-resistance fixtures missing after independent JVM restart");
            require(observed.equals(Files.readString(stateFile, StandardCharsets.UTF_8)),
                "Native negative-resistance metadata changed across separate JVM startup");
            final ItemStack restoredNonFire = ItemStack.deserializeBytes(Files.readAllBytes(nonFireFixture));
            final ItemStack restoredAbsent = ItemStack.deserializeBytes(Files.readAllBytes(absentFixture));
            requireNegativeDamageControl(restoredNonFire, "non-fire restart");
            requireNegativeDamageControl(restoredAbsent, "absent restart");
            require(observed.equals(describeFireResistance(restoredNonFire.getItemMeta())
                    + "\n" + describeFireResistance(restoredAbsent.getItemMeta())),
                "Native negative-resistance bytes changed after independent JVM restart");
        } else {
            throw new AssertionError("Unknown native negative resistance phase: " + phase);
        }
        getLogger().info("NATIVE NEGATIVE FIRE TAG phase=" + phase
            + " nonFireState=" + describeFireResistance(nonFire.getItemMeta())
            + " absentState=" + describeFireResistance(absent.getItemMeta())
            + " nativePredicateAndRestartParity=true");
    }

    private void requireNegativeDamageControl(ItemStack item, String stage) throws Exception {
        final ItemMeta meta = item.getItemMeta();
        require(item.getAmount() == 1 && meta != null, "Negative resistance stack lost amount/meta: " + stage);
        require("native-negative-resistance".equals(meta.getPersistentDataContainer()
                .get(ownerKey(), PersistentDataType.STRING)),
            "Native negative resistance lost typed PDC: " + stage);
        require(!productionIsFireResistant(meta),
            "Actual ItemDifferenter misclassified non-fire/absent resistance: " + stage);
    }

    private static boolean productionIsFireResistant(ItemMeta meta) throws Exception {
        final Method method = ItemDifferenter.class.getDeclaredMethod("isFireResistant", ItemMeta.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(null, meta);
    }

    /**
     * Check the four vanilla CustomModelDataComponent channels using real Paper
     * item metadata. This protects ItemDifferenter.calc's non-Slimefun branch
     * beyond mocked JUnit calls. Each supported runtime uses its own seed and
     * verify JVM pair; this does not claim cross-version item migration.
     */
    private void verifyNativeVanillaCustomModels(String phase) throws Exception {
        final Path fixture = getDataFolder().toPath().getParent()
            .resolve("native-vanilla-custom-model-item.bin");
        final ItemStack original = new ItemStack(Material.DIAMOND);
        final ItemMeta metadata = original.getItemMeta();
        require(metadata != null, "Vanilla diamond must expose ItemMeta");
        final CustomModelDataComponent model = metadata.getCustomModelDataComponent();
        model.setFloats(List.of(1.25f));
        model.setFlags(List.of(true));
        model.setStrings(List.of("networks:vanilla_model"));
        model.setColors(List.of(Color.RED));
        metadata.setCustomModelDataComponent(model);
        metadata.getPersistentDataContainer().set(ownerKey(), PersistentDataType.STRING, "native-vanilla-model");
        require(original.setItemMeta(metadata), "Could not attach vanilla custom model to ItemStack");

        requireNativeVanillaModel(original, "setItemMeta");
        final ItemStack cloned = original.clone();
        final byte[] bytes = original.serializeAsBytes();
        final ItemStack decoded = ItemStack.deserializeBytes(bytes);
        requireNativeVanillaModel(cloned, "clone");
        requireNativeVanillaModel(decoded, "binary roundtrip");
        require(sameNativeCustomModels(original, cloned), "Vanilla model changed during clone");
        require(sameNativeCustomModels(original, decoded), "Vanilla model changed during binary roundtrip");
        require("eq".equals(ItemDifferenter.calc(original, cloned)),
            "Identical cloned vanilla custom model must compare equal");
        require("eq".equals(ItemDifferenter.calc(original, decoded)),
            "Identical serialized vanilla custom model must compare equal");

        for (int channel = 0; channel < 4; channel++) {
            final ItemStack changed = original.clone();
            final ItemMeta changedMeta = changed.getItemMeta();
            require(changedMeta != null, "Model mutation lost ItemMeta");
            final CustomModelDataComponent changedModel = changedMeta.getCustomModelDataComponent();
            switch (channel) {
                case 0 -> changedModel.setFloats(List.of(2.25f));
                case 1 -> changedModel.setFlags(List.of(false));
                case 2 -> changedModel.setStrings(List.of("networks:other_model"));
                case 3 -> changedModel.setColors(List.of(Color.BLUE));
                default -> throw new AssertionError("Unknown vanilla model channel " + channel);
            }
            changedMeta.setCustomModelDataComponent(changedModel);
            require(changed.setItemMeta(changedMeta), "Native custom model mutation was rejected");
            require(!sameNativeCustomModels(original, changed),
                "Native custom model channel " + channel + " did not retain its mutation");
            require("neq.custommodeldata".equals(ItemDifferenter.calc(original, changed)),
                "Item Differenter missed native custom model channel " + channel);
            require("neq.custommodeldata".equals(ItemDifferenter.calc(changed, original)),
                "Item Differenter custom model comparison was asymmetric for channel " + channel);
        }

        if ("seed".equals(phase)) {
            Files.write(fixture, bytes);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(fixture), "Vanilla custom model fixture missing after JVM restart");
            final ItemStack restored = ItemStack.deserializeBytes(Files.readAllBytes(fixture));
            requireNativeVanillaModel(restored, "separate JVM restart");
            require(sameNativeCustomModels(original, restored),
                "Vanilla custom model changed across persisted bytes and a separate JVM");
            require("eq".equals(ItemDifferenter.calc(original, restored)),
                "Restored vanilla custom model must compare equal after separate JVM restart");
        } else {
            throw new AssertionError("Unknown vanilla custom model phase: " + phase);
        }
        getLogger().info("NATIVE VANILLA CUSTOM MODEL phase=" + phase
            + " fourChannels=4 cloneBinaryRestartParity=true itemDifferenterSymmetry=true");
    }

    private void requireNativeVanillaModel(ItemStack item, String stage) {
        final ItemMeta meta = item.getItemMeta();
        require(meta != null, "Native custom model missing ItemMeta during " + stage);
        require("native-vanilla-model".equals(meta.getPersistentDataContainer()
            .get(ownerKey(), PersistentDataType.STRING)),
            "Native custom model PDC sentinel missing during " + stage);
        require(meta.hasCustomModelDataComponent(), "Native custom model disappeared during " + stage);
        final CustomModelDataComponent component = meta.getCustomModelDataComponent();
        require(component.getFloats().equals(List.of(1.25f))
            && component.getFlags().equals(List.of(true))
            && component.getStrings().equals(List.of("networks:vanilla_model"))
            && component.getColors().equals(List.of(Color.RED)),
            "Native vanilla custom model values changed during " + stage);
    }

    private static boolean sameNativeCustomModels(ItemStack first, ItemStack second) {
        final ItemMeta firstMeta = first.getItemMeta();
        final ItemMeta secondMeta = second.getItemMeta();
        if (firstMeta == null || secondMeta == null
                || !firstMeta.hasCustomModelDataComponent()
                || !secondMeta.hasCustomModelDataComponent()) {
            return false;
        }
        final CustomModelDataComponent a = firstMeta.getCustomModelDataComponent();
        final CustomModelDataComponent b = secondMeta.getCustomModelDataComponent();
        return a.getFloats().equals(b.getFloats())
            && a.getFlags().equals(b.getFlags())
            && a.getStrings().equals(b.getStrings())
            && a.getColors().equals(b.getColors());
    }

    /**
     * Native historical-map-color compatibility probe on the actual server API.
     * 1.21.11 exposes a functional map tint; 26.3 documents a no-op accessor.
     * Preserve both observations rather than pretending 26.3 supports tint.
     * The same bytes are loaded by a separate server JVM in the verify phase.
     */
    @SuppressWarnings("deprecation")
    private void verifyNativeMapTint(String phase) throws Exception {
        final Path directory = getDataFolder().toPath().getParent();
        final Path fixture = directory.resolve("native-map-tint-item.bin");
        final Path stateFile = directory.resolve("native-map-tint-observed.txt");
        final ItemStack original = new ItemStack(Material.FILLED_MAP);
        final ItemMeta base = original.getItemMeta();
        require(base instanceof MapMeta, "Native filled map must expose MapMeta");
        final MapMeta map = (MapMeta) base;
        // The deprecated map-tint setter requires a MapView on Paper 26.3.
        // Only the pinned 1.21.11 source fixture needs the legacy red tint.
        if ("1.21.11".equals(Bukkit.getMinecraftVersion())) {
            map.setColor(Color.RED);
        }
        map.getPersistentDataContainer().set(ownerKey(), PersistentDataType.STRING, "native-map-tint");
        map.getPersistentDataContainer().set(new NamespacedKey("networkstest", "map_ledger"),
            PersistentDataType.LONG, 7311123456L);
        map.getPersistentDataContainer().set(new NamespacedKey("networkstest", "map_payload"),
            PersistentDataType.BYTE_ARRAY, new byte[]{-1, 0, 42});
        final boolean sourceHasTint = Bukkit.getMinecraftVersion().equals("1.21.11")
            && map.hasColor() && Color.RED.equals(map.getColor());
        if (Bukkit.getMinecraftVersion().equals("1.21.11")) {
            require(sourceHasTint, "Paper/Purpur 1.21.11 source MapMeta lost explicit red tint");
        }
        require(original.setItemMeta(map), "Native ItemStack refused map metadata");
        requireNativeMapSentinel(original, "metadata copy");
        final String observed = nativeMapTint(original);
        final ItemStack cloned = original.clone();
        final byte[] bytes = original.serializeAsBytes();
        final ItemStack decoded = ItemStack.deserializeBytes(bytes);
        requireNativeMapSentinel(cloned, "clone");
        requireNativeMapSentinel(decoded, "binary roundtrip");
        require(observed.equals(nativeMapTint(cloned)), "Map tint changed during native clone");
        require(observed.equals(nativeMapTint(decoded)), "Map tint changed during binary roundtrip");
        if ("seed".equals(phase)) {
            Files.write(fixture, bytes);
            Files.writeString(stateFile, observed, StandardCharsets.UTF_8);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(fixture) && Files.isRegularFile(stateFile),
                "Native map tint fixture or expected state missing after JVM restart");
            final String expected = Files.readString(stateFile, StandardCharsets.UTF_8).trim();
            require(expected.equals(observed), "Native map tint copy state changed across JVM restart");
            final ItemStack restored = ItemStack.deserializeBytes(Files.readAllBytes(fixture));
            requireNativeMapSentinel(restored, "separate JVM restart");
            require(expected.equals(nativeMapTint(restored)),
                "Native map tint changed across persisted bytes and separate JVM restart");
        } else {
            throw new AssertionError("Unknown native map tint phase: " + phase);
        }
        getLogger().info("NATIVE MAP TINT OBSERVED phase=" + phase
            + " runtime=" + Bukkit.getMinecraftVersion()
            + " sourceHasRedTint=" + sourceHasTint
            + " retainedAfterCopy=" + observed
            + " cloneBinaryRestartParity=true");
    }

    /**
     * Native cross-version diagnostic: load the REAL Purpur 1.21.11 source
     * ItemStack bytes in a separate Paper 26.3 JVM. Never migrate the old
     * source file or assume the removed map-tint API can preserve red color.
     * Typed owner/ledger/payload and physical quantity MUST remain intact.
     */
    private void verifyCrossVersionMapTint(String phase) throws Exception {
        if (!"26.3".equals(Bukkit.getMinecraftVersion())) return;
        final Path directory = getDataFolder().toPath().getParent();
        final Path historicalFile = directory.resolve("native-map-tint-from-1.21.11.bin");
        require(Files.isRegularFile(historicalFile),
            "Pinned Purpur 1.21.11 historical map bytes missing from native Paper 26.3 test");
        final byte[] sourceBytes = Files.readAllBytes(historicalFile);
        require(sourceBytes.length > 0 && sourceBytes.length <= 1_048_576,
            "Historical map fixture is empty or unexpectedly large");

        final ItemStack historical = ItemStack.deserializeBytes(sourceBytes);
        require(historical.getType() == Material.FILLED_MAP && historical.getAmount() == 1,
            "Paper 26.3 cross-version deserialize changed the saved map item type or quantity");
        requireNativeMapSentinel(historical, "Purpur 1.21.11 -> Paper 26.3 deserialize");
        final ItemStack copy = historical.clone();
        requireNativeMapSentinel(copy, "cross-version native clone");
        require(copy.isSimilar(historical), "Cross-version map no longer matches its own clone");
        final byte[] upgradedSnapshot = historical.serializeAsBytes();
        final String color = nativeMapTint(historical);
        final String first = ItemDifferenter.calc(historical, copy);
        final String second = ItemDifferenter.calc(copy, historical);
        require(Objects.equals(first, second),
            "Cross-version native Item Differenter is asymmetric");
        require(Arrays.equals(sourceBytes, Files.readAllBytes(historicalFile))
                    && Arrays.equals(upgradedSnapshot, historical.serializeAsBytes()),
            "Read-only cross-version diagnostics changed saved bytes or decoded item");
        final Path observation = directory.resolve("native-cross-version-map-tint-observed.txt");
        if ("seed".equals(phase)) {
            Files.writeString(observation, color, StandardCharsets.UTF_8);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(observation), "Cross-version tint seed receipt missing");
            require(color.equals(Files.readString(observation, StandardCharsets.UTF_8).trim()),
                "Cross-version map tint interpretation changed across Paper 26.3 JVM restart");
        } else {
            throw new AssertionError("Unknown cross-version map diagnostic phase " + phase);
        }
        getLogger().info("NATIVE CROSS-VERSION MAP TINT phase=" + phase
            + " source=Purpur-1.21.11 destination=Paper-26.3"
            + " observedTint=" + color
            + " itemQuantity=1 typedOwnerLedgerPayloadPreserved=true"
            + " sourceBytesUnchanged=true cloneAndSeparateJvmParity=true"
            + " noHistoricalItemRewrite=true");
    }

    @SuppressWarnings("deprecation")
    private static String nativeMapTint(ItemStack item) {
        final ItemMeta meta = item.getItemMeta();
        // Paper 26.3 can throw when querying map color without an associated MapView.
        // The deprecated tint accessor is not a cross-version compatibility oracle.
        if ("26.3".equals(Bukkit.getMinecraftVersion())) return "unsupported-26.3";
        if (!(meta instanceof MapMeta map) || !map.hasColor() || map.getColor() == null) {
            return "absent";
        }
        return Integer.toString(map.getColor().asRGB());
    }

    private void requireNativeMapSentinel(ItemStack item, String stage) {
        final ItemMeta meta = item.getItemMeta();
        require(meta != null && "native-map-tint".equals(meta.getPersistentDataContainer()
                .get(ownerKey(), PersistentDataType.STRING)),
            "Native map PDC sentinel lost during " + stage);
        require(Long.valueOf(7311123456L).equals(meta.getPersistentDataContainer()
                .get(new NamespacedKey("networkstest", "map_ledger"), PersistentDataType.LONG)),
            "Native map typed LONG ledger changed during " + stage);
        require(Arrays.equals(new byte[]{-1, 0, 42}, meta.getPersistentDataContainer()
                .get(new NamespacedKey("networkstest", "map_payload"), PersistentDataType.BYTE_ARRAY)),
            "Native map typed BYTE_ARRAY payload changed during " + stage);
    }

    private void requireNativeSentinel(ItemStack item, String stage) {
        final ItemMeta meta = item.getItemMeta();
        require(meta != null && "native-fire-metadata".equals(meta.getPersistentDataContainer()
                .get(ownerKey(), PersistentDataType.STRING)),
            "Native positive PDC sentinel lost during " + stage);
    }

    @SuppressWarnings("deprecation")
    private static boolean hasFireResistance(ItemMeta meta) {
        return meta != null && meta.hasDamageResistant()
            && Objects.equals(meta.getDamageResistant(), DamageTypeTags.IS_FIRE);
    }

    @SuppressWarnings("deprecation")
    private static String describeFireResistance(ItemMeta meta) {
        if (meta == null) {
            return "meta=null";
        }
        if (!meta.hasDamageResistant()) {
            return "hasDamageResistant=false";
        }
        final var actual = meta.getDamageResistant();
        return "hasDamageResistant=true, actualKey="
            + (actual == null ? "null" : actual.getKey())
            + ", expectedKey=" + DamageTypeTags.IS_FIRE.getKey()
            + ", legacyEquals=" + Objects.equals(actual, DamageTypeTags.IS_FIRE);
    }

    /** Real portable storage payload and codec; do not infer this from MockBukkit's legacy model field. */
    private void verifyNativePortableQuantumTextureRefresh(String phase) throws Exception {
        var legacy = new NamespacedKey("networks-changed", "quantum_storage");
        var current = new NamespacedKey("networks", "quantum_storage");
        var oldItem = new NamespacedKey("networks-changed", "item");
        var itemKey = new NamespacedKey("networks", "item");
        var amount = new NamespacedKey("networks-changed", "amount");
        var limit = new NamespacedKey("networks-changed", "max_amount");
        var voidKey = new NamespacedKey("networks-changed", "void");
        var extra = new NamespacedKey("historical-addon", "extra");
        var extension = new NamespacedKey("historical-addon", "stable");
        var originalFile = getDataFolder().toPath().getParent().resolve("native-portable-model-before.bin");
        var repairedFile = getDataFolder().toPath().getParent().resolve("native-portable-model-after.bin");
        ItemStack original;
        if ("seed".equals(phase)) {
            ItemStack token = new ItemStack(Material.NETHERITE_SWORD);
            token.editMeta(meta -> {
                var model = meta.getCustomModelDataComponent();
                model.setFloats(List.of(2305143F, 19.25F));
                model.setFlags(List.of(true, false));
                model.setStrings(List.of("historical-tail"));
                model.setColors(List.of(Color.RED));
                meta.setCustomModelDataComponent(model);
                meta.getPersistentDataContainer().set(extra, PersistentDataType.STRING, "inner-owner");
            });
            require(token.getItemMeta().getCustomModelDataComponent().getFloats()
                .equals(List.of(2305143F, 19.25F)), "Native portable model seed lost floats");
            original = new ItemStack(Material.CHEST);
            original.editMeta(meta -> {
                var root = meta.getPersistentDataContainer();
                var payload = root.getAdapterContext().newPersistentDataContainer();
                payload.set(oldItem, DataType.ITEM_STACK, token);
                payload.set(amount, PersistentDataType.INTEGER, 17);
                payload.set(limit, PersistentDataType.LONG, 9_000_000_009L);
                payload.set(voidKey, PersistentDataType.BYTE, (byte) 1);
                payload.set(extension, PersistentDataType.INTEGER_ARRAY, new int[]{7, 9, 0});
                root.set(legacy, PersistentDataType.TAG_CONTAINER, payload);
                root.set(extra, PersistentDataType.STRING, "outer-owner");
            });
        } else if ("verify".equals(phase)) {
            original = ItemStack.deserializeBytes(Files.readAllBytes(originalFile));
        } else {
            throw new AssertionError("Unknown portable model test phase");
        }
        var ownerKeys = List.of(current, current, legacy);
        var itemKeys = List.of(itemKey, oldItem);
        Class<?> type = Class.forName("io.github.sefiraat.networks.utils.datatypes.PortableQuantumTextureRefresh");
        Method prepare = type.getDeclaredMethod("prepare", ItemStack.class, List.class, List.class, UnaryOperator.class);
        prepare.setAccessible(true);
        byte[] beforeBytes = original.serializeAsBytes();
        UnaryOperator<ItemStack> update = item -> {
            var meta = item.getItemMeta();
            var model = meta.getCustomModelDataComponent();
            require(model.getFloats().equals(List.of(2305143F, 19.25F))
                    || model.getFloats().equals(List.of(2302210F, 19.25F)),
                "Portable ITEM_STACK codec or clone dropped the historical model");
            model.setFloats(List.of(2302210F, 19.25F));
            meta.setCustomModelDataComponent(model);
            require(item.setItemMeta(meta), "Native portable template refused the model");
            return item;
        };
        // Keep the original extension layout as a regression case. Some native
        // codecs reorder its tags on reload, even though ItemStack.equals passes.
        if ("seed".equals(phase)) {
            ItemStack historical = original.clone();
            historical.editMeta(meta -> {
                var root = meta.getPersistentDataContainer();
                var data = root.get(legacy, PersistentDataType.TAG_CONTAINER);
                data.remove(extension);
                data.set(extra, PersistentDataType.INTEGER_ARRAY, new int[]{7, 9, 0});
                root.set(legacy, PersistentDataType.TAG_CONTAINER, data);
            });
            byte[] image = historical.serializeAsBytes();
            if (!Arrays.equals(image, ItemStack.deserializeBytes(image).serializeAsBytes())) {
                Object unsafe = prepare.invoke(null, historical, ownerKeys, itemKeys, update);
                Method decision = unsafe.getClass().getDeclaredMethod("status");
                Method output = unsafe.getClass().getDeclaredMethod("candidate");
                decision.setAccessible(true);
                output.setAccessible(true);
                require("DEFERRED".equals(decision.invoke(unsafe).toString()) && output.invoke(unsafe) == null
                        && Arrays.equals(image, historical.serializeAsBytes()),
                    "Unstable original was changed or admitted for repair");
                getLogger().info("NATIVE PORTABLE QUANTUM UNSTABLE IMAGE DEFERRED");
            }
        }
        require(Arrays.equals(beforeBytes, ItemStack.deserializeBytes(beforeBytes).serializeAsBytes()),
            "Historical portable positive control has no stable backup");
        Object result = prepare.invoke(null, original, ownerKeys, itemKeys, update);
        Method status = result.getClass().getDeclaredMethod("status");
        Method candidate = result.getClass().getDeclaredMethod("candidate");
        status.setAccessible(true);
        candidate.setAccessible(true);
        require("READY".equals(status.invoke(result).toString()),
            "Native historical portable migration did not prepare: " + status.invoke(result));
        ItemStack repaired = (ItemStack) candidate.invoke(result);
        require(repaired != null && repaired.getAmount() == original.getAmount()
                && Arrays.equals(beforeBytes, original.serializeAsBytes()),
            "Portable preparation changed the original or its outer quantity");
        var root = repaired.getItemMeta().getPersistentDataContainer();
        require(!root.has(current) && "outer-owner".equals(root.get(extra, PersistentDataType.STRING)),
            "Portable preparation changed owner alias or foreign outer metadata");
        var payload = root.get(legacy, PersistentDataType.TAG_CONTAINER);
        require(payload != null && !payload.has(itemKey)
                && Integer.valueOf(17).equals(payload.get(amount, PersistentDataType.INTEGER))
                && Long.valueOf(9_000_000_009L).equals(payload.get(limit, PersistentDataType.LONG))
                && Byte.valueOf((byte) 1).equals(payload.get(voidKey, PersistentDataType.BYTE))
                && Arrays.equals(new int[]{7, 9, 0}, payload.get(extension, PersistentDataType.INTEGER_ARRAY)),
            "Portable preparation changed typed ledger or unknown extension");
        ItemStack token = payload.get(oldItem, DataType.ITEM_STACK);
        require(token != null && token.getType() == Material.NETHERITE_SWORD && token.getAmount() == 1,
            "Portable template material or quantity changed");
        var model = token.getItemMeta().getCustomModelDataComponent();
        require(model.getFloats().equals(List.of(2302210F, 19.25F))
                && model.getFlags().equals(List.of(true, false))
                && model.getStrings().equals(List.of("historical-tail"))
                && model.getColors().equals(List.of(Color.RED))
                && "inner-owner".equals(token.getItemMeta().getPersistentDataContainer()
                    .get(extra, PersistentDataType.STRING)),
            "Portable template lost protected model lanes or PDC");
        // The public owner boundary additionally requires an actual registered
        // portable item, a unique ledger and no pending Item Mover contents.
        require(PortableQuantumTextureRefresh.prepareForDoctor(original, update) == null,
            "Unregistered chest was accepted as a Quantum Storage owner");
        ItemStack registered = ItemStack.deserializeBytes(
            NetworkSlimefunItems.NETWORK_QUANTUM_STORAGE_14.getItem().serializeAsBytes());
        registered.editMeta(meta -> {
            var data = meta.getPersistentDataContainer();
            data.remove(current);
            data.set(legacy, PersistentDataType.TAG_CONTAINER, payload);
        });
        byte[] snapshot = registered.serializeAsBytes();
        require(PortableQuantumTextureRefresh.prepareForDoctor(registered, UnaryOperator.identity()) == registered
                && Arrays.equals(snapshot, registered.serializeAsBytes()),
            "Registered portable owner did not preserve its canonical template");
        for (String reason : List.of("duplicate", "over-limit", "bad-void", "mover", "pending", "oversized", "stacked")) {
            ItemStack rejected = registered.clone();
            if ("stacked".equals(reason)) rejected.setAmount(2);
            rejected.editMeta(meta -> {
                var data = meta.getPersistentDataContainer();
                var ledger = data.get(legacy, PersistentDataType.TAG_CONTAINER);
                switch (reason) {
                    case "duplicate" -> ledger.set(Keys.AMOUNT, PersistentDataType.LONG, 17L);
                    case "over-limit" -> ledger.set(limit, PersistentDataType.LONG, 16L);
                    case "bad-void" -> ledger.set(voidKey, PersistentDataType.BYTE, (byte) 2);
                    case "mover" -> data.set(Keys.ITEM_MOVER_AMOUNT, PersistentDataType.INTEGER, 1);
                    case "pending" -> data.set(new NamespacedKey("networks", "item_mover_pending_transfer"),
                        PersistentDataType.STRING, "unresolved");
                    case "oversized" -> ledger.set(limit, PersistentDataType.LONG, NetworkQuantumStorage.MAX_AMOUNT + 1);
                }
                data.set(legacy, PersistentDataType.TAG_CONTAINER, ledger);
            });
            byte[] untouched = rejected.serializeAsBytes();
            require(PortableQuantumTextureRefresh.prepareForDoctor(rejected, value -> {
                throw new AssertionError("Invalid ledger reached the model policy: " + reason);
            }) == null && Arrays.equals(untouched, rejected.serializeAsBytes()),
                "Unsafe registered owner was accepted or modified: " + reason);
        }
        Object again = prepare.invoke(null, repaired, ownerKeys, itemKeys, update);
        require("NO_CHANGE".equals(status.invoke(again).toString()), "Portable migration is not idempotent");
        Object refused = prepare.invoke(null, original, ownerKeys, itemKeys,
            (UnaryOperator<ItemStack>) item -> {
                item.setAmount(2);
                return item;
            });
        require("DEFERRED".equals(status.invoke(refused).toString())
                && Arrays.equals(beforeBytes, original.serializeAsBytes()),
            "Portable migration accepted a quantity change");
        if ("seed".equals(phase)) {
            Files.write(originalFile, beforeBytes);
            Files.write(repairedFile, repaired.serializeAsBytes());
        } else {
            require(Arrays.equals(beforeBytes, Files.readAllBytes(originalFile)),
                "Portable backup bytes changed across restart");
            byte[] afterBytes = Files.readAllBytes(repairedFile);
            ItemStack persisted = ItemStack.deserializeBytes(afterBytes);
            require(Arrays.equals(afterBytes, persisted.serializeAsBytes())
                    && Arrays.equals(afterBytes, repaired.serializeAsBytes()),
                "Portable candidate bytes changed across restart");
            var persistedPayload = persisted.getItemMeta().getPersistentDataContainer()
                .get(legacy, PersistentDataType.TAG_CONTAINER);
            require(persisted.equals(repaired) && persistedPayload != null
                    && Arrays.equals(payload.serializeToBytes(), persistedPayload.serializeToBytes()),
                "Portable repaired data differed after a separate JVM restart");
            Object persistedNoOp = prepare.invoke(null, persisted, ownerKeys, itemKeys, update);
            require("NO_CHANGE".equals(status.invoke(persistedNoOp).toString()),
                "Persisted portable model was not recognized after restart");
        }
        getLogger().info("NATIVE PORTABLE QUANTUM MODEL REFRESH PASS phase=" + phase
            + " legacyAliases=true typedLedger=true allModelLanes=true originalUnchanged=true");
    }

    /**
     * Real native Paper identity control: same trusted Slimefun ID, same owner
     * and ledger PDC, but an older nested Adventure display-name shape.
     * It must not be reported as equal merely because the ID matches. No
     * inventory is rewritten; the bytes are persisted as a disposable probe
     * fixture and reconstructed after a separate JVM boot.
     */
    private void verifyNativeHistoricalNameIdentity(String phase) throws Exception {
        final SlimefunItem uranium = SlimefunItem.getById("SMALL_URANIUM");
        require(uranium != null, "Native historical identity requires registered SMALL_URANIUM");
        final NamespacedKey ledgerKey = new NamespacedKey("networkstest", "historical_ledger");
        final NamespacedKey byteKey = new NamespacedKey("networkstest", "historical_bytes");
        final ItemStack registered = uranium.getItem().clone();
        final byte[] registeredBefore = registered.serializeAsBytes();
        final ItemStack fresh = registered.clone();
        fresh.setAmount(7);
        final ItemMeta freshMeta = fresh.getItemMeta();
        require(freshMeta != null, "Native uranium source has no item metadata");
        freshMeta.displayName(Component.text("Small Chunk of Uranium", NamedTextColor.RED)
            .decoration(TextDecoration.BOLD, TextDecoration.State.TRUE));
        freshMeta.getPersistentDataContainer().set(
            ownerKey(), PersistentDataType.STRING, "unchanged-historical-owner");
        freshMeta.getPersistentDataContainer().set(
            ledgerKey, PersistentDataType.LONG, 9876543210123L);
        freshMeta.getPersistentDataContainer().set(
            byteKey, PersistentDataType.BYTE_ARRAY, new byte[]{-1, 0, 42});
        require(fresh.setItemMeta(freshMeta), "Could not add native historical identity fixture metadata");
        final ItemStack old = fresh.clone();
        final ItemMeta oldMeta = old.getItemMeta();
        require(oldMeta != null, "Historical clone lost item metadata");
        oldMeta.displayName(Component.text("").append(
            Component.text("Small Chunk of Uranium", NamedTextColor.RED)
                .decoration(TextDecoration.BOLD, TextDecoration.State.FALSE)));
        require(old.setItemMeta(oldMeta), "Native historical nested name rejected");

        require("SMALL_URANIUM".equals(Slimefun.getItemDataService()
                .getItemData(fresh.getItemMeta()).orElse(null)),
            "Fresh native identity lost registered Slimefun ID");
        require("SMALL_URANIUM".equals(Slimefun.getItemDataService()
                .getItemData(old.getItemMeta()).orElse(null)),
            "Old native identity lost registered Slimefun ID");
        require(!fresh.isSimilar(old),
            "Distinct nested historical Adventure display names must not stack");
        final byte[] newBytes = fresh.serializeAsBytes();
        final byte[] oldBytes = old.serializeAsBytes();
        require("neq.displayname".equals(ItemDifferenter.calc(fresh, old)),
            "Real native Item Differenter concealed a historical Adventure name difference");
        require("neq.displayname".equals(ItemDifferenter.calc(old, fresh)),
            "Real native historical name diagnosis is asymmetric");
        require(Arrays.equals(newBytes, fresh.serializeAsBytes())
                && Arrays.equals(oldBytes, old.serializeAsBytes())
                && Arrays.equals(registeredBefore, registered.serializeAsBytes()),
            "Native comparison changed registered, old or new item serialized bytes");
        require(fresh.getAmount() == 7 && old.getAmount() == 7,
            "Native historical diagnostic changed output quantity");
        require("unchanged-historical-owner".equals(old.getItemMeta()
                .getPersistentDataContainer().get(ownerKey(), PersistentDataType.STRING))
                && Long.valueOf(9876543210123L).equals(old.getItemMeta()
                    .getPersistentDataContainer().get(ledgerKey, PersistentDataType.LONG))
                && Arrays.equals(new byte[]{-1, 0, 42}, old.getItemMeta()
                    .getPersistentDataContainer().get(byteKey, PersistentDataType.BYTE_ARRAY)),
            "Native historical diagnostic changed typed owner, ledger or byte PDC");

        final ItemStack namedOne = fresh.clone();
        namedOne.editMeta(meta -> meta.itemName(Component.text("First item-name", NamedTextColor.GOLD)));
        final ItemStack namedTwo = fresh.clone();
        namedTwo.editMeta(meta -> meta.itemName(Component.text("Second item-name", NamedTextColor.GOLD)));
        require(!namedOne.isSimilar(namedTwo)
                && "neq.itemname".equals(ItemDifferenter.calc(namedOne, namedTwo))
                && "neq.itemname".equals(ItemDifferenter.calc(namedTwo, namedOne)),
            "Native Item Differenter ignored a distinct item-name Adventure component");
        final ItemStack otherOwner = fresh.clone();
        otherOwner.editMeta(meta -> meta.getPersistentDataContainer().set(
            ownerKey(), PersistentDataType.STRING, "another-owner"));
        require(!fresh.isSimilar(otherOwner)
                && "neq.pdc".equals(ItemDifferenter.calc(fresh, otherOwner)),
            "Native Item Differenter must reject distinct typed PDC owners");

        final Path persisted = getDataFolder().toPath().getParent()
            .resolve("native-historical-name-item.bin");
        if ("seed".equals(phase)) {
            Files.write(persisted, oldBytes);
        } else if ("verify".equals(phase)) {
            require(Files.isRegularFile(persisted),
                "Native historical item fixture missing after process restart");
            final ItemStack restored = ItemStack.deserializeBytes(Files.readAllBytes(persisted));
            require(restored.getAmount() == 7 && restored.isSimilar(old)
                    && !restored.isSimilar(fresh),
                "Native historical item lost identity or amount after separate-JVM byte deserialize");
            require("neq.displayname".equals(ItemDifferenter.calc(fresh, restored)),
                "Item Differenter lost historical distinction after process restart");
            require("unchanged-historical-owner".equals(restored.getItemMeta()
                    .getPersistentDataContainer().get(ownerKey(), PersistentDataType.STRING))
                    && Long.valueOf(9876543210123L).equals(restored.getItemMeta()
                        .getPersistentDataContainer().get(ledgerKey, PersistentDataType.LONG))
                    && Arrays.equals(new byte[]{-1, 0, 42}, restored.getItemMeta()
                        .getPersistentDataContainer().get(byteKey, PersistentDataType.BYTE_ARRAY)),
                "Restart deserialization lost typed owner, ledger or byte PDC");
        } else {
            throw new AssertionError("Unknown native historical name phase " + phase);
        }
        getLogger().info("NATIVE HISTORICAL ITEM IDENTITY phase=" + phase
            + " originalBytesUntouched=true oldNewDisplayDiffer=true itemNameDiffer=true"
            + " ownerAndLedgerPdcUntouched=true quantityConserved=true");
    }

    private Path phaseFile() {
        return getDataFolder().toPath().getParent().resolve("quantum-restart-phase.txt");
    }

    private Path reportFile() {
        return getDataFolder().toPath().getParent().resolve("quantum-restart-result.txt");
    }

    private Location location() {
        return new Location(Bukkit.getWorlds().getFirst(), X, Y, Z);
    }

    private NamespacedKey ownerKey() {
        return new NamespacedKey("networkstest", OWNER_KEY);
    }

    private ItemStack sample() {
        final ItemStack item = new ItemStack(Material.DIAMOND);
        item.editMeta(meta -> {
            meta.displayName(Component.text("Persisted owner diamond"));
            meta.getPersistentDataContainer().set(ownerKey(), PersistentDataType.STRING, OWNER);
        });
        return item;
    }

    private void seed() throws Exception {
        final Location location = location();
        final Block block = location.getBlock();
        location.getWorld().getChunkAt(location).load();
        final NetworkQuantumStorage storage = NetworkSlimefunItems.NETWORK_QUANTUM_STORAGE_0;
        require(storage != null, "Registered Quantum Storage is missing");
        require(storage.getItem().getType().isBlock(), "Registered storage item must be placeable");
        block.setType(storage.getItem().getType());

        final var controller = Slimefun.getDatabaseManager().getBlockDataController();
        final var data = controller.createBlock(location, storage.getId());
        final BlockMenu menu = StorageCacheUtils.getMenu(location);
        require(menu != null, "Slimefun did not create the registered Quantum block menu");

        final ItemStack template = sample();
        final QuantumCache cache = new QuantumCache(template, COUNT, 64L, false, false);
        NetworkQuantumStorage.getCaches().put(location, cache);
        NetworkQuantumStorage.updateDisplayItem(menu, cache);
        NetworkQuantumStorage.syncBlock(location, cache);
        verifyBulkAdmission(location, cache, template);
        menu.replaceExistingItem(NetworkQuantumStorage.OUTPUT_SLOT, new ItemStack(Material.EMERALD, OUTPUT));
        menu.markDirty();

        require(Long.toString(COUNT).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Slimefun block KV cache did not record the stored count");
        require(menu.getItemInSlot(NetworkQuantumStorage.ITEM_SLOT) != null,
            "Stored template display was missing before save");

        // A second independent registered storage in the same chunk retains
        // its long quantity through shutdown; the 22-unit break fixture above
        // remains unchanged and continues to test ordinary break conservation.
        final Location longLocation = longLocation();
        final NetworkQuantumStorage longStorage = NetworkSlimefunItems.NETWORK_QUANTUM_STORAGE_14;
        require(longStorage.getMaxAmount() >= LONG_COUNT + 1L
                && longStorage.getMaxAmount() <= NetworkQuantumStorage.MAX_AMOUNT,
            "Tier-14 capacity must accommodate the long restart fixture");
        longLocation.getBlock().setType(longStorage.getItem().getType());
        final var longData = controller.createBlock(longLocation, longStorage.getId());
        final BlockMenu longMenu = StorageCacheUtils.getMenu(longLocation);
        require(longMenu != null, "Tier-14 registered menu missing");
        final ItemStack longTemplate = sample();
        longTemplate.editMeta(meta -> {
            meta.lore(List.of(Component.translatable("block.minecraft.gold_block")
                .font(net.kyori.adventure.key.Key.key("networksprobe:custom"))));
            var model = meta.getCustomModelDataComponent();
            model.setFloats(List.of(2305143F, 19.25F));
            meta.setCustomModelDataComponent(model);
        });
        final byte[] longBytes = longTemplate.serializeAsBytes();
        final QuantumCache longCache = new QuantumCache(longTemplate, COUNT,
            longStorage.getMaxAmount(), false, longStorage.supportsCustomMaxAmount());
        NetworkQuantumStorage.getCaches().put(longLocation, longCache);
        NetworkQuantumStorage.updateDisplayItem(longMenu, longCache);
        NetworkQuantumStorage.syncBlock(longLocation, longCache);
        require(NetworkQuantumStorage.tryInputAmount(longLocation, longTemplate,
                LONG_COUNT - COUNT, longCache, true) == 0L,
            "Real tier-14 long admission rejected");
        require(longCache.getAmountLong() == LONG_COUNT
                && Long.toString(LONG_COUNT).equals(longData.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Tier-14 long count did not reach the real block data");
        require(Arrays.equals(longBytes, longCache.getItemStack().serializeAsBytes()),
            "Tier-14 long admission mutated template bytes");
        final byte[] updatedBytes = verifyPlacedRefresh(longCache, longMenu, longTemplate);
        longMenu.replaceExistingItem(NetworkQuantumStorage.OUTPUT_SLOT,
            new ItemStack(Material.EMERALD, LONG_OUTPUT));
        longMenu.markDirty();
        Files.write(longTemplateFile(), updatedBytes, StandardOpenOption.CREATE_NEW);
        getLogger().info("NATIVE QUANTUM LONG RESTART PASS phase=seed stored=" + LONG_COUNT
            + " tier=14 exactTemplate=true output=" + LONG_OUTPUT);
        final var longSave = controller.saveBlockInventoryAsync(longData);

        // The acknowledgement-aware save future finishes only after its inventory
        // write batch has crossed the database queue boundary. Block KV writes and
        // world chunks are flushed by Slimefun/server's normal shutdown below.
        controller.saveBlockInventoryAsync(data).thenCombine(longSave, (first, second) -> null).whenComplete((ignored, error) -> {
            try {
                Bukkit.getScheduler().runTask(this, () -> {
                    if (error != null) {
                        fail("persisting block inventory", error);
                        return;
                    }
                    try {
                        location.getWorld().save();
                        finish("PASS: seed stored=" + COUNT + " emeralds=" + OUTPUT
                            + " sfid=" + storage.getId());
                    } catch (Throwable failure) {
                        fail("saving world before clean shutdown", failure);
                    }
                });
            } catch (Throwable failure) {
                fail("completing inventory save", failure);
            }
        });
    }

    private byte[] verifyPlacedRefresh(QuantumCache cache, BlockMenu menu, ItemStack old) throws Exception {
        var data = StorageCacheUtils.getBlock(menu.getLocation());
        int slot = NetworkQuantumStorage.OUTPUT_SLOT;
        UnaryOperator<ItemStack> policy = item -> {
            item.editMeta(meta -> {
                var model = meta.getCustomModelDataComponent();
                model.setFloats(List.of(2302210F, 19.25F));
                meta.setCustomModelDataComponent(model);
            });
            return item;
        };
        ItemStack expected = policy.apply(old.clone());
        menu.replaceExistingItem(slot, new ItemStack(Material.EMERALD, 7));
        require(PlacedQuantumTextureRefresh.prepareForDoctor(data, policy, (key, item) -> {}, () -> true) == null,
            "Unrelated paid output must block a model update");
        menu.replaceExistingItem(slot, old.asQuantity(7));
        cache.getItemMeta();
        var stale = PlacedQuantumTextureRefresh.prepareForDoctor(data, policy, (key, item) -> {}, () -> true);
        menu.getItemInSlot(slot).setAmount(6);
        require(stale != null && !stale.getAsBoolean() && menu.getItemInSlot(slot).getAmount() == 6
            && cache.getItemStack().equals(old), "Stale refresh replaced a paid output");
        List<ItemStack> originals = new ArrayList<>();
        var commit = PlacedQuantumTextureRefresh.prepareForDoctor(data, policy,
            (key, item) -> originals.add(item), () -> true);
        require(originals.size() == 3 && originals.getFirst().equals(old) && originals.getLast().equals(old.asQuantity(6))
            && commit != null && commit.getAsBoolean() && !commit.getAsBoolean(), "Placed owner receipt failed");
        require(cache.getAmountLong() == LONG_COUNT && cache.getItemStack().equals(expected)
            && cache.getStoredItemMeta().equals(expected.getItemMeta()) && cache.getItemMeta().equals(expected.getItemMeta())
            && menu.getItemInSlot(slot).equals(expected.asQuantity(6)), "Placed refresh changed balance or metadata");
        return expected.serializeAsBytes();
    }

    /** Exercise the real registered storage before saving the original restart fixture. */
    private void verifyBulkAdmission(Location location, QuantumCache cache, ItemStack template) {
        final var data = StorageCacheUtils.getBlock(location);
        require(data != null && data.isDataLoaded(), "Bulk fixture data must be loaded");
        final byte[] original = template.serializeAsBytes();
        final long big = 1_374_252_095_126_592L;
        final QuantumCache stale = new QuantumCache(template, COUNT, Long.MAX_VALUE, false, false);
        require(NetworkQuantumStorage.tryInputAmount(location, template, big, stale, true) == big,
            "Stale cache accepted a bulk offer");
        require(stale.getAmountLong() == COUNT, "Stale cache mutated");
        require(NetworkQuantumStorage.tryInputAmount(location, template, big, cache, true) == big,
            "Undersized storage accepted an exact bulk offer");
        require(cache.getAmountLong() == COUNT, "Exact rejection changed cache amount");
        require(NetworkQuantumStorage.tryInputAmount(location, template, big, cache, false)
            == big - (64L - COUNT), "Partial bulk receipt mismatch");
        require(cache.getAmountLong() == 64L && "64".equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Partial bulk sync mismatch");
        cache.setLimit(Long.MAX_VALUE);
        require(NetworkQuantumStorage.tryInputAmount(location, new ItemStack(Material.DIRT), big, cache, true)
            == big, "Mismatched template accepted bulk output");
        require(cache.getAmountLong() == 64L, "Mismatched bulk changed cache");
        require(NetworkQuantumStorage.tryInputAmount(location, template, big, cache, true) == 0L,
            "Long exact bulk deposit rejected");
        require(cache.getAmountLong() == 64L + big
            && Long.toString(64L + big).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Long bulk deposit or sync truncated");
        cache.setAmount(Long.MAX_VALUE - 2L);
        NetworkQuantumStorage.syncBlock(location, cache);
        require(NetworkQuantumStorage.tryInputAmount(location, template, 3L, cache, true) == 3L,
            "Overflowing non-void bulk exact offer accepted");
        require(cache.getAmountLong() == Long.MAX_VALUE - 2L, "Overflow refusal changed amount");
        cache.setVoidExcess(true);
        require(NetworkQuantumStorage.tryInputAmount(location, template, Long.MAX_VALUE, cache, true) == 0L,
            "Configured void bulk offer rejected");
        require(cache.getAmountLong() == Long.MAX_VALUE
            && Long.toString(Long.MAX_VALUE).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Bulk void mode overflowed");
        require(Arrays.equals(original, template.serializeAsBytes()), "Bulk mutated input template bytes");
        require(Arrays.equals(original, cache.getItemStack().serializeAsBytes()), "Bulk mutated stored template bytes");

        // Restore only the disposable fixture to the existing restart contract;
        // this is not a production rollback or long-count restart assertion.
        cache.setVoidExcess(false);
        cache.setAmount(COUNT);
        cache.setLimit(64L);
        NetworkQuantumStorage.syncBlock(location, cache);
        require(Long.toString(COUNT).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Original restart fixture amount not restored");
        getLogger().info("NATIVE QUANTUM LONG BULK PASS: partial/exact/stale/mismatch/void/native bytes");
    }

    private void verifyAfterRestart() {
        final Location location = location();
        location.getWorld().getChunkAt(location).load();
        final var controller = Slimefun.getDatabaseManager().getBlockDataController();

        controller.getChunkDataAsync(location.getChunk()).whenComplete((chunkData, error) -> {
            if (error != null) {
                Bukkit.getScheduler().runTask(this, () -> fail("loading persisted chunk", error));
                return;
            }
            Bukkit.getScheduler().runTask(this, () -> new BukkitRunnable() {
                int checks;

                @Override
                public void run() {
                    try {
                        final var data = StorageCacheUtils.getBlock(location);
                        final BlockMenu menu = StorageCacheUtils.getMenu(location);
                        final var longData = StorageCacheUtils.getBlock(longLocation());
                        final BlockMenu longMenu = StorageCacheUtils.getMenu(longLocation());
                        if (data != null && data.isDataLoaded() && menu != null
                                && longData != null && longData.isDataLoaded() && longMenu != null) {
                            cancel();
                            verifyLongStorageAfterRestart(longMenu);
                            verifyPhysicalStoredBlock(location, menu);
                        } else if (++checks >= 160) {
                            cancel();
                            finish("FAIL: persisted block or inventory did not load within 40 seconds");
                        }
                    } catch (Throwable failure) {
                        cancel();
                        fail("reading saved Quantum storage", failure);
                    }
                }
            }.runTaskTimer(this, 1L, 5L));
        });
    }

    private Location longLocation() {
        return location().add(8, 0, 0);
    }

    private Path longTemplateFile() {
        return getDataFolder().toPath().getParent().resolve("native-quantum-long-template.bin");
    }

    private void verifyLongStorageAfterRestart(BlockMenu menu) throws Exception {
        final Location location = longLocation();
        final NetworkQuantumStorage storage = NetworkSlimefunItems.NETWORK_QUANTUM_STORAGE_14;
        final var data = StorageCacheUtils.getBlock(location);
        require(data != null && data.isDataLoaded() && storage.getId().equals(data.getSfId()),
            "Tier-14 record vanished or changed ID");
        require(location.getBlock().getType() == storage.getItem().getType(),
            "Tier-14 physical block did not survive restart");
        require(Long.toString(LONG_COUNT).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Persisted tier-14 long quantity was lost or truncated");
        require("false".equals(data.getData(NetworkQuantumStorage.BS_VOID)),
            "Tier-14 void setting changed across restart");
        final ItemStack output = menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
        require(output != null && output.getType() == Material.EMERALD
                && output.getAmount() == LONG_OUTPUT, "Tier-14 output slot changed across restart");

        final byte[] expected = Files.readAllBytes(longTemplateFile());
        require(expected.length > 0 && expected.length <= 1_048_576,
            "Missing or invalid long template seed bytes");
        // Force production rehydration from the actual saved block/menu, even
        // if an early tick already populated the new process's cache.
        QuantumCacheLifecycle.retireCurrent(NetworkQuantumStorage.getCaches(), location, ignored -> {});
        final Method initialize = NetworkQuantumStorage.class.getDeclaredMethod(
            "initializeCache", BlockMenu.class);
        initialize.setAccessible(true);
        final QuantumCache recovered;
        synchronized (QuantumCacheLifecycle.initializationLock(location)) {
            recovered = (QuantumCache) initialize.invoke(storage, menu);
        }
        require(recovered != null && recovered.getAmountLong() == LONG_COUNT
                && recovered.getLimitLong() == storage.getMaxAmount() && !recovered.isVoidExcess(),
            "Tier-14 cold cache lost long amount, limit or void mode");
        require(recovered.getItemStack() != null
                && Arrays.equals(expected, recovered.getItemStack().serializeAsBytes()),
            "Tier-14 cold cache changed the original native template bytes");
        final ItemStack prototype = ItemStack.deserializeBytes(expected);
        require(NetworkQuantumStorage.tryInputAmount(location, prototype, 1L, recovered, true) == 0L
                && recovered.getAmountLong() == LONG_COUNT + 1L
                && Long.toString(LONG_COUNT + 1L).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Recovered tier-14 storage could not accept a further exact unit");
        require(Arrays.equals(expected, recovered.getItemStack().serializeAsBytes())
                && Arrays.equals(expected, prototype.serializeAsBytes())
                && Arrays.equals(expected, Files.readAllBytes(longTemplateFile())),
            "Post-restart admission modified the native template or seed evidence");
        require(output.equals(menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT)),
            "Post-restart admission changed the unrelated output slot");
        getLogger().info("NATIVE QUANTUM LONG RESTART PASS phase=verify stored=" + LONG_COUNT
            + " tier=14 exactTemplate=true output=" + LONG_OUTPUT
            + " next=" + (LONG_COUNT + 1L) + " coldCache=true");
        // Keep the recovered tier-14 fixture in the disposable world as
        // evidence. The original 22-unit fixture still exercises real break.
    }

    @SuppressWarnings("deprecation")
    private void verifyPhysicalStoredBlock(Location location, BlockMenu menu) throws Exception {
        final var data = StorageCacheUtils.getBlock(location);
        final NetworkQuantumStorage storage = NetworkSlimefunItems.NETWORK_QUANTUM_STORAGE_0;
        require(data != null, "Slimefun block record vanished across process restart");
        require(storage.getId().equals(data.getSfId()), "The saved storage item ID changed");
        require(location.getBlock().getType() == storage.getItem().getType(),
            "The physical block did not survive the process restart");
        require(Long.toString(COUNT).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT)),
            "Saved Quantum count must be 22 after a separate JVM restart");

        final ItemStack displayed = menu.getItemInSlot(NetworkQuantumStorage.ITEM_SLOT);
        require(displayed != null && displayed.getType() == Material.DIAMOND,
            "The saved Quantum inventory lost its item template");
        require(OWNER.equals(displayed.getItemMeta().getPersistentDataContainer()
                .get(ownerKey(), PersistentDataType.STRING)),
            "Persisted PDC owner tag did not survive restart");
        final ItemStack output = menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
        require(output != null && output.getType() == Material.EMERALD && output.getAmount() == OUTPUT,
            "Persisted output inventory must still contain exactly 64 emeralds");

        // Force rehydration of the saved Slimefun KV/inventory in the actual
        // break handler. A new JVM has no persisted live QuantumCache objects.
        NetworkQuantumStorage.getCaches().remove(location);
        final Method onBreak = NetworkQuantumStorage.class.getDeclaredMethod(
            "onBreak", BlockBreakEvent.class);
        onBreak.setAccessible(true);
        final BlockBreakEvent event = new BlockBreakEvent(location.getBlock(), null);
        onBreak.invoke(storage, event);
        require(!event.isDropItems(), "One filled storage must suppress duplicate block drops");
        require(!NetworkQuantumStorage.getCaches().containsKey(location),
            "Break must detach the independently restored Quantum cache");
        require(menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT) == null,
            "Break must remove output items from the original inventory");

        /*
         * Paper can expose the direct storage drop before inventory-slot drops become visible in
         * the world's entity index. A fixed two-tick delay proved flaky on busy CI runners even
         * though the persisted output slot was verified immediately before this break.
         *
         * Poll only the disposable world's entity-registration boundary. The deadline remains
         * strict: if the 64 emeralds never become visible, the existing verification still fails.
         */
        waitForDropsAfterBreak(location, menu);
    }

    private void waitForDropsAfterBreak(Location location, BlockMenu menu) {
        new BukkitRunnable() {
            int checks;

            @Override
            public void run() {
                try {
                    checks++;
                    if (expectedDropsVisible(location) || checks >= 40) {
                        cancel();
                        verifyDropsAfterWorldTick(location, menu, checks);
                    }
                } catch (Throwable failure) {
                    cancel();
                    fail("waiting for post-break item entity registration", failure);
                }
            }
        }.runTaskTimer(this, 1L, 1L);
    }

    private boolean expectedDropsVisible(Location location) {
        int carrying = 0;
        int emeralds = 0;
        for (var entity : location.getWorld().getNearbyEntities(location, 3, 3, 3)) {
            if (!(entity instanceof Item drop)) {
                continue;
            }
            final ItemStack item = drop.getItemStack();
            if (Keys.getQuantumCache(item.getItemMeta()) != null) {
                carrying++;
            } else if (item.getType() == Material.EMERALD) {
                emeralds += item.getAmount();
            }
        }
        return carrying >= 1 && emeralds >= OUTPUT;
    }

    private void verifyDropsAfterWorldTick(Location location, BlockMenu menu, int ticksWaited) {
        final List<Item> drops = new ArrayList<>();
        Throwable problem = null;
        try {
            for (var entity : location.getWorld().getNearbyEntities(location, 3, 3, 3)) {
                if (entity instanceof Item drop) drops.add(drop);
            }
            int carrying = 0;
            int emeralds = 0;
            for (Item drop : drops) {
                final ItemStack item = drop.getItemStack();
                final QuantumCache saved = Keys.getQuantumCache(item.getItemMeta());
                if (saved != null) {
                    carrying++;
                    require(saved.getAmountLong() == COUNT,
                        "The broken storage did not preserve exactly 22 diamonds");
                    require(saved.getItemStack() != null
                            && OWNER.equals(saved.getItemStack().getItemMeta()
                                .getPersistentDataContainer().get(ownerKey(), PersistentDataType.STRING)),
                        "The dropped storage item lost the custom PDC owner tag");
                } else if (item.getType() == Material.EMERALD) {
                    emeralds += item.getAmount();
                }
            }
            final ItemStack slot = menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT);
            final List<String> details = drops.stream()
                .map(entity -> entity.getItemStack().getType() + " x"
                    + entity.getItemStack().getAmount() + " at " + entity.getLocation())
                .toList();
            getLogger().info("RESTART OUTPUT POST-TICK expected=64 observed=" + emeralds
                + " waitedTicks=" + ticksWaited + " entities=" + details + " outputSlot=" + slot);
            require(carrying == 1, "Expected exactly one stored-contents carrying item");
            require(emeralds == OUTPUT, "Expected 64 emeralds, found " + emeralds
                + " within " + ticksWaited + " server ticks; entities=" + details);
        } catch (Throwable failure) {
            problem = failure;
        } finally {
            // Complete all block/database cleanup before triggering server stop.
            try {
                for (Item drop : drops) drop.remove();
                NetworkQuantumStorage.getCaches().remove(location);
                QuantumCacheLifecycle.clearBreakMarker(location);
                Slimefun.getDatabaseManager().getBlockDataController().removeBlock(location);
                location.getBlock().setType(Material.AIR);
            } catch (Throwable failure) {
                if (problem == null) problem = failure;
                else problem.addSuppressed(failure);
            }
        }
        if (problem != null) {
            fail("checking post-tick Quantum output drops", problem);
            return;
        }
        finish("PASS: verify stored=" + COUNT + " emeralds=" + OUTPUT
            + " new-process=true cold-cache=true");
    }

    private void fail(String where, Throwable exception) {
        getLogger().severe("RESTART PROBE FAILED at " + where + ": " + exception);
        exception.printStackTrace();
        finish("FAIL: " + where + ": " + exception);
    }

    private void finish(String result) {
        getLogger().info(result);
        try {
            Files.writeString(reportFile(), result + "\n", StandardCharsets.UTF_8);
        } catch (Exception failure) {
            getLogger().severe("Could not save restart probe result: " + failure);
        } finally {
            Bukkit.shutdown();
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

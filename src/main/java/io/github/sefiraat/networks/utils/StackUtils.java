package io.github.sefiraat.networks.utils;
import com.balugaq.netex.api.enums.MinecraftVersion;
import com.balugaq.netex.utils.DataComponentsCache;
import com.ytdd9527.networksexpansion.utils.itemstacks.ItemStackUtil;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.network.stackcaches.ItemStackCache;
import io.github.sefiraat.networks.compatibility.ItemMetadataCompatibility;
import com.ytdd9527.networksexpansion.implementation.machines.manual.TropicalFishMetadataComparison;
import io.github.thebusybiscuit.slimefun4.libraries.dough.data.persistent.PersistentDataAPI;
import io.papermc.paper.datacomponent.DataComponentTypes;
import lombok.experimental.UtilityClass;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.AxolotlBucketMeta;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.inventory.meta.BlockDataMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkEffectMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.KnowledgeBookMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.inventory.meta.MusicInstrumentMeta;
import org.bukkit.inventory.meta.OminousBottleMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.Repairable;
import org.bukkit.inventory.meta.ShieldMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.SuspiciousStewMeta;
import org.bukkit.inventory.meta.TropicalFishBucketMeta;
import org.bukkit.inventory.meta.WritableBookMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import java.util.List;
import java.util.Map;
import java.util.Objects;


@UtilityClass
public class StackUtils {
    private static final boolean FORCE_CHECK_LORE = Networks.getConfigManager().isForceCheckLore();
    private static final MinecraftVersion MC_VERSION = Networks.getInstance().getMCVersion();
    public static final boolean IS_1_20_5 = MC_VERSION.isAtLeast(MinecraftVersion.V1_20_5);
    public static final boolean IS_1_21 = MC_VERSION.isAtLeast(MinecraftVersion.V1_21);
    public static final boolean IS_1_21_3 = MC_VERSION.isAtLeast(MinecraftVersion.V1_21_3);
    public static final boolean IS_1_21_4 = MC_VERSION.isAtLeast(MinecraftVersion.V1_21_4);

    @NotNull
    public static ItemStack getAsQuantity(@Nullable ItemStack itemStack, int amount) {
        if (itemStack == null) {
            return new ItemStack(Material.AIR);
        }
        ItemStack clone = itemStack.clone();
        clone.setAmount(amount);
        return clone;
    }

    public static boolean itemsMatch(
        @Nullable ItemStack itemStack1,
        @Nullable ItemStack itemStack2,
        boolean checkLore,
        boolean checkAmount,
        boolean checkCustomModelId) {
        return itemsMatch(new ItemStackCache(itemStack1), itemStack2, checkLore, checkAmount, checkCustomModelId);
    }

    public static boolean itemsMatch(
        @Nullable ItemStack itemStack1, @Nullable ItemStack itemStack2, boolean checkLore, boolean checkAmount) {
        return itemsMatch(new ItemStackCache(itemStack1), itemStack2, checkLore, checkAmount, true);
    }

    public static boolean itemsMatch(
        @Nullable ItemStack itemStack1, @Nullable ItemStack itemStack2, boolean checkLore) {
        return itemsMatch(new ItemStackCache(itemStack1), itemStack2, checkLore, false, true);
    }

    public static boolean itemsMatch(@Nullable ItemStack itemStack1, @Nullable ItemStack itemStack2) {
        return itemsMatch(new ItemStackCache(itemStack1), itemStack2, false, false, true);
    }

    public static boolean itemsMatch(
        @NotNull ItemStackCache cache, @Nullable ItemStack itemStack, boolean checkLore, boolean checkAmount) {
        return itemsMatch(cache, itemStack, checkLore, checkAmount, true);
    }

    public static boolean itemsMatch(@NotNull ItemStackCache cache, @Nullable ItemStack itemStack, boolean checkLore) {
        return itemsMatch(cache, itemStack, checkLore, false, true);
    }

    public static boolean itemsMatch(@NotNull ItemStackCache cache, @Nullable ItemStack itemStack) {
        return itemsMatch(cache, itemStack, false, false, true);
    }

    public static boolean itemsMatch(
        @Nullable ItemStack itemStack,
        @NotNull ItemStackCache cache,
        boolean checkLore,
        boolean checkAmount,
        boolean checkCustomModelId) {
        return itemsMatch(cache, itemStack, checkLore, checkAmount, checkCustomModelId);
    }

    public static boolean itemsMatch(
        @Nullable ItemStack itemStack, @NotNull ItemStackCache cache, boolean checkLore, boolean checkAmount) {
        return itemsMatch(cache, itemStack, checkLore, checkAmount, true);
    }

    public static boolean itemsMatch(@Nullable ItemStack itemStack, @NotNull ItemStackCache cache, boolean checkLore) {
        return itemsMatch(cache, itemStack, checkLore, false, true);
    }

    public static boolean itemsMatch(@Nullable ItemStack itemStack, @NotNull ItemStackCache cache) {
        return itemsMatch(cache, itemStack, false, false, true);
    }

    /**
     * Checks if items match each other, checks go in order from lightest to heaviest
     *
     * @param cache     The cached {@link ItemStack} to compare against
     * @param itemStack The {@link ItemStack} being evaluated
     * @return True if items match
     */
    @SuppressWarnings("UnstableApiUsage")
    public static boolean itemsMatch(
        @NotNull ItemStackCache cache,
        @Nullable ItemStack itemStack,
        boolean checkLore,
        boolean checkAmount,
        boolean checkCustomModelId) {
        // Null check
        if (cache.getItemStack() == null || itemStack == null) {
            return itemStack == null && cache.getItemStack() == null;
        }

        // If types do not match, then the items cannot possibly match
        if (itemStack.getType() != cache.getItemType()) {
            return false;
        }

        // If amounts do not match, then the items cannot possibly match
        if (checkAmount && itemStack.getAmount() > cache.getItemStack().getAmount()) {
            return false;
        }

        // Don't handle them, ensure no one could be transferred by networks
        if (isBlacklisted(itemStack) || isBlacklisted(cache.getItemStack())) {
            return false;
        }

        if (Networks.getConfigManager().useBukkitItemComparison()) {
            return itemStack.isSimilar(cache.getItemStack());
        }

        // The 1.21.11 floor guarantees data components. Never fall back to lossy legacy metadata
        // comparisons when the server version is newer than the version enum.
        return itemsMatchModern(
            ItemStackUtil.asCraftItemStack(cache.getItemStack()),
            ItemStackUtil.asCraftItemStack(itemStack),
            checkLore,
            checkCustomModelId);
    }

    @SuppressWarnings("UnstableApiUsage")
    private static boolean itemsMatchModern(
        @NotNull ItemStack cacheItem,
        @NotNull ItemStack itemStack,
        boolean checkLore,
        boolean checkCustomModelId) {
        // Persistent data and the remaining data components are enough for the fast path.
        if (!cacheItem.matchesWithoutData(
            itemStack,
            checkCustomModelId ? DataComponentsCache.EXCLUDE_LORE : DataComponentsCache.EXCLUDE_LORE_AND_CMD,
            true)) {
            return false;
        }

        if (!shouldCompareLore(itemStack, checkLore) && !shouldCompareLore(cacheItem, checkLore)) {
            return true;
        }

        // Paper's DataComponentView#getData is nullable when the component is not set.
        final var cacheLore = cacheItem.getData(DataComponentTypes.LORE);
        final var itemLore = itemStack.getData(DataComponentTypes.LORE);
        if (cacheLore == null || itemLore == null) {
            return cacheLore == itemLore;
        }

        // Compare text while intentionally ignoring style differences introduced by modern component conversion.
        return loreMatchesLoose(cacheLore.styledLines(), itemLore.styledLines());
    }

    /**
     * Compare plain text (no style) only.
     */
    private static boolean loreMatchesLoose(List<Component> a1, List<Component> a2) {
        if (a1.size() != a2.size()) {
            return false;
        }

        var serializer = PlainTextComponentSerializer.plainText();
        for (int i = 0; i < a1.size(); i++) {
            if (!serializer.serialize(a1.get(i)).equals(serializer.serialize(a2.get(i)))) {
                return false;
            }
        }
        return true;
    }

    private static boolean shouldCompareLore(@NotNull ItemStack itemStack, boolean checkLore) {
        return checkLore
            || FORCE_CHECK_LORE
            || itemStack.getMaxStackSize() == 1 // Fix RPG weapons
            || itemStack.getType()
            == Material.PLAYER_HEAD // Fix Soul jars in SoulJars & Number Components in MomoTech
            // & Backpacks-like items in Slimefun & DynaTech & MerakTech & TsingshanTechnology
            || itemStack.getType() == Material.SPAWNER // Fix Reinforced Spawner in Slimefun4
            || itemStack.getType() == Material.SUGAR // Fix Symbols in MomoTech
            || itemStack.getType() == Material.MINECART // Fix Dolly(possible) in FluffyMachines
            || itemStack.getType() == Material.CHEST_MINECART; // Fix Packed Dolly(possible) in FluffyMachines
    }

    public static boolean canQuickEscapeMetaVariant(@NotNull ItemMeta metaOne, @NotNull ItemMeta metaTwo) {

        // Damageable (first as everything can be damageable apparently)
        if (metaOne instanceof Damageable instanceOne && metaTwo instanceof Damageable instanceTwo) {
            if (instanceOne.hasDamage() != instanceTwo.hasDamage()) {
                return true;
            }

            if (instanceOne.hasDamage()) {
                if (instanceOne.getDamage() != instanceTwo.getDamage()) {
                    return true;
                }
            }
        }

        if (metaOne instanceof Repairable instanceOne && metaTwo instanceof Repairable instanceTwo) {
            if (instanceOne.hasRepairCost() != instanceTwo.hasRepairCost()) {
                return true;
            }

            if (instanceOne.hasRepairCost()) {
                if (instanceOne.getRepairCost() != instanceTwo.getRepairCost()) {
                    return true;
                }
            }
        }

        // Axolotl
        if (metaOne instanceof AxolotlBucketMeta instanceOne && metaTwo instanceof AxolotlBucketMeta instanceTwo) {
            if (instanceOne.hasVariant() != instanceTwo.hasVariant()) {
                return true;
            }

            if (instanceOne.hasVariant()) {
                if (instanceOne.getVariant() != instanceTwo.getVariant()) {
                    return true;
                }
            }
        }

        // Banner
        if (metaOne instanceof BannerMeta instanceOne && metaTwo instanceof BannerMeta instanceTwo) {
            if (instanceOne.numberOfPatterns() != instanceTwo.numberOfPatterns()) {
                return true;
            }

            if (!instanceOne.getPatterns().equals(instanceTwo.getPatterns())) {
                return true;
            }
        }

        // BlockData
        if (metaOne instanceof BlockDataMeta instanceOne && metaTwo instanceof BlockDataMeta instanceTwo) {
            if (instanceOne.hasBlockData() != instanceTwo.hasBlockData()) {
                return true;
            }
        }

        // BlockState
        if (metaOne instanceof BlockStateMeta instanceOne && metaTwo instanceof BlockStateMeta instanceTwo) {
            if (instanceOne.hasBlockState() != instanceTwo.hasBlockState()) {
                return true;
            }

            if (instanceOne.hasBlockState()) {
                if (!instanceOne.getBlockState().equals(instanceTwo.getBlockState())) {
                    return true;
                }
            }
        }

        // Books
        if (metaOne instanceof BookMeta instanceOne && metaTwo instanceof BookMeta instanceTwo) {
            if (instanceOne.getPageCount() != instanceTwo.getPageCount()) {
                return true;
            }
            if (!Objects.equals(instanceOne.getAuthor(), instanceTwo.getAuthor())) {
                return true;
            }
            if (!Objects.equals(instanceOne.getTitle(), instanceTwo.getTitle())) {
                return true;
            }
            if (!Objects.equals(instanceOne.getGeneration(), instanceTwo.getGeneration())) {
                return true;
            }
        }

        // Bundle
        if (metaOne instanceof BundleMeta instanceOne && metaTwo instanceof BundleMeta instanceTwo) {
            if (instanceOne.hasItems() != instanceTwo.hasItems()) {
                return true;
            }
            if (instanceOne.hasItems()) {
                if (!instanceOne.getItems().equals(instanceTwo.getItems())) {
                    return true;
                }
            }
        }

        // Compass
        if (metaOne instanceof CompassMeta instanceOne && metaTwo instanceof CompassMeta instanceTwo) {
            if (instanceOne.isLodestoneTracked() != instanceTwo.isLodestoneTracked()) {
                return true;
            }
            if (instanceOne.isLodestoneTracked()) {
                if (!Objects.equals(instanceOne.getLodestone(), instanceTwo.getLodestone())) {
                    return true;
                }
            }
        }

        // Crossbow
        if (metaOne instanceof CrossbowMeta instanceOne && metaTwo instanceof CrossbowMeta instanceTwo) {
            if (instanceOne.hasChargedProjectiles() != instanceTwo.hasChargedProjectiles()) {
                return true;
            }
            if (instanceOne.hasChargedProjectiles()) {
                if (!instanceOne.getChargedProjectiles().equals(instanceTwo.getChargedProjectiles())) {
                    return true;
                }
            }
        }

        // Enchantment Storage
        if (metaOne instanceof EnchantmentStorageMeta instanceOne
            && metaTwo instanceof EnchantmentStorageMeta instanceTwo) {
            if (instanceOne.hasStoredEnchants() != instanceTwo.hasStoredEnchants()) {
                return true;
            }
            if (instanceOne.hasStoredEnchants()) {
                if (!instanceOne.getStoredEnchants().equals(instanceTwo.getStoredEnchants())) {
                    return true;
                }
            }
        }

        // Firework Star
        if (metaOne instanceof FireworkEffectMeta instanceOne && metaTwo instanceof FireworkEffectMeta instanceTwo) {
            if (!Objects.equals(instanceOne.getEffect(), instanceTwo.getEffect())) {
                return true;
            }
        }

        // Firework
        if (metaOne instanceof FireworkMeta instanceOne && metaTwo instanceof FireworkMeta instanceTwo) {
            if (instanceOne.getPower() != instanceTwo.getPower()) {
                return true;
            }
            if (!instanceOne.getEffects().equals(instanceTwo.getEffects())) {
                return true;
            }
        }

        // Leather Armor
        if (metaOne instanceof LeatherArmorMeta instanceOne && metaTwo instanceof LeatherArmorMeta instanceTwo) {
            if (!instanceOne.getColor().equals(instanceTwo.getColor())) {
                return true;
            }
        }

        // Map location names were removed before the supported floor. Preserve real views and optional tints.
        if (metaOne instanceof MapMeta instanceOne && metaTwo instanceof MapMeta instanceTwo) {
            if (instanceOne.hasMapView() != instanceTwo.hasMapView()
                || (instanceOne.hasMapView() && !Objects.equals(instanceOne.getMapView(), instanceTwo.getMapView()))) {
                return true;
            }
            boolean firstHasColor = ItemMetadataCompatibility.hasMapColor(instanceOne);
            if (firstHasColor != ItemMetadataCompatibility.hasMapColor(instanceTwo)
                || (firstHasColor && !Objects.equals(ItemMetadataCompatibility.getMapColor(instanceOne),
                    ItemMetadataCompatibility.getMapColor(instanceTwo)))) {
                return true;
            }
        }

        // Potion
        if (metaOne instanceof PotionMeta instanceOne && metaTwo instanceof PotionMeta instanceTwo) {
            if (instanceOne.getBasePotionType() != instanceTwo.getBasePotionType()) {
                return true;
            }
            if (instanceOne.hasCustomEffects() != instanceTwo.hasCustomEffects()) {
                return true;
            }
            if (instanceOne.hasColor() != instanceTwo.hasColor()) {
                return true;
            }
            if (instanceOne.hasColor()) {
                if (!Objects.equals(instanceOne.getColor(), instanceTwo.getColor())) {
                    return true;
                }
            }
            if (instanceOne.hasCustomEffects()) {
                if (!instanceOne.getCustomEffects().equals(instanceTwo.getCustomEffects())) {
                    return true;
                }
            }
        }

        // Skull
        if (metaOne instanceof SkullMeta instanceOne && metaTwo instanceof SkullMeta instanceTwo) {
            if (instanceOne.hasOwner() != instanceTwo.hasOwner()) {
                return true;
            }
            if (!Networks.getConfigManager().isDisableProfileCheck()
                && !Objects.equals(getLocallySerializedSkullProfile(instanceOne),
                    getLocallySerializedSkullProfile(instanceTwo))) {
                return true;
            }
        }

        // Stew
        if (metaOne instanceof SuspiciousStewMeta instanceOne && metaTwo instanceof SuspiciousStewMeta instanceTwo) {
            if (instanceOne.hasCustomEffects() != instanceTwo.hasCustomEffects()) {
                return true;
            }

            if (instanceOne.hasCustomEffects()) {
                if (!Objects.equals(instanceOne.getCustomEffects(), instanceTwo.getCustomEffects())) {
                    return true;
                }
            }
        }

        // Use the same packed or independent component checks as the item differencer.
        if (metaOne instanceof TropicalFishBucketMeta instanceOne
            && metaTwo instanceof TropicalFishBucketMeta instanceTwo
            && TropicalFishMetadataComparison.difference(instanceOne, instanceTwo) != null) {
            return true;
        }

        // Knowledge Book
        if (metaOne instanceof KnowledgeBookMeta instanceOne && metaTwo instanceof KnowledgeBookMeta instanceTwo) {
            if (instanceOne.hasRecipes() != instanceTwo.hasRecipes()) {
                return true;
            }

            if (instanceOne.hasRecipes()) {
                if (!Objects.equals(instanceOne.getRecipes(), instanceTwo.getRecipes())) {
                    return true;
                }
            }
        }

        // Music Instrument
        if (metaOne instanceof MusicInstrumentMeta instanceOne && metaTwo instanceof MusicInstrumentMeta instanceTwo) {
            if (!Objects.equals(instanceOne.getInstrument(), instanceTwo.getInstrument())) {
                return true;
            }
        }

        // Armor
        if (metaOne instanceof ArmorMeta instanceOne && metaTwo instanceof ArmorMeta instanceTwo) {
            if (!Objects.equals(instanceOne.getTrim(), instanceTwo.getTrim())) {
                return true;
            }
        }

        // Writable Book
        if (metaOne instanceof WritableBookMeta instanceOne && metaTwo instanceof WritableBookMeta instanceTwo) {
            if (instanceOne.getPageCount() != instanceTwo.getPageCount()) {
                return true;
            }
            if (!Objects.equals(instanceOne.getPages(), instanceTwo.getPages())) {
                return true;
            }
        }
        // Ominous Bottle
        if (metaOne instanceof OminousBottleMeta instanceOne
            && metaTwo instanceof OminousBottleMeta instanceTwo) {
            if (instanceOne.hasAmplifier() != instanceTwo.hasAmplifier()) {
                return true;
            }

            if (instanceOne.hasAmplifier()) {
                if (instanceOne.getAmplifier() != instanceTwo.getAmplifier()) {
                    return true;
                }
            }
        }
        // Shield
        if (metaOne instanceof ShieldMeta instanceOne && metaTwo instanceof ShieldMeta instanceTwo) {
            return !Objects.equals(instanceOne.getBaseColor(), instanceTwo.getBaseColor());
        }

        // Cannot escape via any meta extension check
        return false;
    }

    /**
     * Reads only data already serialized into the item meta. Direct profile getters can cause Paper to complete
     * an incomplete profile through Mojang services, which is unsuitable for a hot item-comparison path and can
     * stall storage/cargo operations or trigger HTTP rate limits.
     */
    private static @Nullable Object getLocallySerializedSkullProfile(@NotNull SkullMeta meta) {
        final Map<String, Object> serialized = meta.serialize();
        for (String key : new String[]{"skull-owner", "profile", "owner"}) {
            final Object value = serialized.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    /**
     * Marks an item as on cooldown for the provided duration.
     *
     * @param itemStack         The item to mark
     * @param durationInSeconds The cooldown duration in seconds
     */
    @ParametersAreNonnullByDefault
    public static void putOnCooldown(ItemStack itemStack, int durationInSeconds) {
        ItemMeta itemMeta = itemStack.getItemMeta();
        if (itemMeta != null) {
            PersistentDataAPI.setLong(
                itemMeta, Keys.ON_COOLDOWN, System.currentTimeMillis() + (durationInSeconds * 1000L));
            itemStack.setItemMeta(itemMeta);
        }
    }

    /**
     * Checks whether an item's stored cooldown has not yet expired.
     *
     * @param itemStack The item to check
     */
    @ParametersAreNonnullByDefault
    public static boolean isOnCooldown(ItemStack itemStack) {
        ItemMeta itemMeta = itemStack.getItemMeta();
        if (itemMeta != null) {
            return System.currentTimeMillis() < Keys.getCooldown(itemMeta);
        }
        return false;
    }

    public static boolean isBlacklisted(@NotNull ItemStack itemStack) {
        return itemStack.getType() == Material.AIR
            || itemStack.getType().getMaxDurability() < 0
            || Tag.SHULKER_BOXES.isTagged(itemStack.getType())
            || isBundle(itemStack.getType());
    }

    private static boolean isBundle(@NotNull Material material) {
        return material == Material.BUNDLE
            || (material == Material.BLACK_BUNDLE
                || material == Material.BLUE_BUNDLE
                || material == Material.BROWN_BUNDLE
                || material == Material.CYAN_BUNDLE
                || material == Material.GRAY_BUNDLE
                || material == Material.GREEN_BUNDLE
                || material == Material.LIGHT_BLUE_BUNDLE
                || material == Material.LIGHT_GRAY_BUNDLE
                || material == Material.LIME_BUNDLE
                || material == Material.MAGENTA_BUNDLE
                || material == Material.ORANGE_BUNDLE
                || material == Material.PINK_BUNDLE
                || material == Material.PURPLE_BUNDLE
                || material == Material.RED_BUNDLE
                || material == Material.WHITE_BUNDLE
                || material == Material.YELLOW_BUNDLE);
    }
}

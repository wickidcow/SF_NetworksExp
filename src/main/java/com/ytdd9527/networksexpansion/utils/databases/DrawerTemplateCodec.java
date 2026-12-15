package com.ytdd9527.networksexpansion.utils.databases;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import java.io.IOException;
import java.util.Arrays;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.inventory.ItemStack;

/**
 * Preserve native item bytes when Slimefun's template subclass would otherwise
 * reapply its configured model during clone(). Historical Bukkit object streams
 * used the exact SlimefunItemStack alias without a registered deserializer.
 */
final class DrawerTemplateCodec {
    static final String LEGACY_ALIAS = "io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack";
    private DrawerTemplateCodec() { }

    /**
     * Called on the primary startup thread before ordinary or maintenance SQL.
     * Only this known alias is admitted. Never replace another plugin's alias
     * mapping and never construct a Slimefun template from persisted metadata.
     */
    static void registerLegacyAlias() {
        // Resolve the known subclass before inspecting the registry: plugin
        // class loading may itself register a ConfigurationSerializable class.
        Class<?> legacy = SlimefunItemStack.class;
        var existing = ConfigurationSerialization.getClassByAlias(LEGACY_ALIAS);
        if (existing != null && existing != ItemStack.class && existing != legacy) {
            throw new IllegalStateException("Conflicting known Networks drawer item serialization alias");
        }
        // Bukkit uses getDeclaredMethod("deserialize", Map.class), not an
        // inherited static method. The exact historical subclass mapping is
        // therefore NOT a usable mapping even when the alias already exists.
        // Its saved map is the normal Bukkit ItemStack representation.
        if (existing != ItemStack.class) {
            ConfigurationSerialization.registerClass(ItemStack.class, LEGACY_ALIAS);
        }
        if (ConfigurationSerialization.getClassByAlias(LEGACY_ALIAS) != ItemStack.class) {
            throw new IllegalStateException("Known Networks drawer item serialization alias unavailable");
        }
    }

    static boolean needsNativeSnapshot(ItemStack item) {
        return item instanceof SlimefunItemStack;
    }

    /** Native detached vanilla stack, not a Slimefun clone or reconstructed template. */
    static ItemStack detachExact(ItemStack item) throws IOException {
        try {
            byte[] bytes = item.serializeAsBytes();
            ItemStack detached = ItemStack.deserializeBytes(bytes);
            if (detached instanceof SlimefunItemStack
                    || !Arrays.equals(bytes, detached.serializeAsBytes())) {
                throw new IOException("Networks native template detachment changed item bytes");
            }
            return detached;
        } catch (RuntimeException | LinkageError failure) {
            throw new IOException("Could not detach exact Networks item template", failure);
        }
    }

    static void requireExact(ItemStack original, ItemStack saved) throws IOException {
        if (saved instanceof SlimefunItemStack
                || !Arrays.equals(original.serializeAsBytes(), saved.serializeAsBytes())) {
            throw new IOException("Networks drawer template codec changed native item bytes");
        }
    }
}

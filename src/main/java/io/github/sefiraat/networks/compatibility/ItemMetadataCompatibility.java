package io.github.sefiraat.networks.compatibility;

import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import io.papermc.paper.registry.set.RegistryKeySet;
import io.papermc.paper.registry.tag.Tag;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;
import org.bukkit.Color;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.tag.DamageTypeTags;

/**
 * Public-API bridge for metadata whose API shape differs at the 1.21.11 floor.
 * Never substitutes absent metadata after an invocation or linkage failure.
 */
public final class ItemMetadataCompatibility {
    private static final DamageAccess DAMAGE = damageAccess(ItemMeta.class);
    private static final Method MAP_HAS_COLOR = requiredMethod(MapMeta.class, "hasColor", boolean.class);
    private static final Method MAP_GET_COLOR = requiredMethod(MapMeta.class, "getColor", Color.class);
    private static final Method MAP_SET_COLOR = requiredMethod(MapMeta.class, "setColor", void.class, Color.class);
    private static final ClassValue<Boolean> REMOVED_MAP_COLOR = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> implementation) {
            // Only the API's three documented no-op defaults mean no tint.
            // A server/fork override must still be read; do not erase it by version.
            return inheritsDefault(implementation, MAP_HAS_COLOR)
                && inheritsDefault(implementation, MAP_GET_COLOR)
                && inheritsDefault(implementation, MAP_SET_COLOR);
        }
    };

    private ItemMetadataCompatibility() {}

    public static boolean isNamedFireResistant(ItemMeta meta) {
        return DAMAGE.isNamedFireResistant(meta);
    }

    public static boolean hasMapColor(MapMeta meta) {
        return !REMOVED_MAP_COLOR.get(meta.getClass()) && (boolean) invoke(MAP_HAS_COLOR, meta);
    }

    public static Color getMapColor(MapMeta meta) {
        return REMOVED_MAP_COLOR.get(meta.getClass()) ? null : (Color) invoke(MAP_GET_COLOR, meta);
    }

    public static void setMapColor(MapMeta meta, Color color) {
        if (!REMOVED_MAP_COLOR.get(meta.getClass())) {
            invoke(MAP_SET_COLOR, meta, color);
        }
    }

    static DamageAccess damageAccess(Class<? extends ItemMeta> api) {
        try {
            // This public method is absent on 1.21.11. Resolving it once avoids
            // a new linkage requirement in the Java 21 universal plugin.
            return new DamageAccess(requiredMethod(api, "getDamageResistantTypes", RegistryKeySet.class), true);
        } catch (MissingMethod missing) {
            return new DamageAccess(requiredMethod(api, "getDamageResistant", org.bukkit.Tag.class), false);
        }
    }

    record DamageAccess(Method reader, boolean modern) {
        boolean isNamedFireResistant(ItemMeta meta) {
            if (!meta.hasDamageResistant()) {
                return false;
            }
            Object resistance = invoke(reader, meta);
            if (modern) {
                // A direct set with identical members is not the historical
                // named IS_FIRE tag. Do not broaden item comparison semantics.
                return resistance instanceof Tag<?> tag && DamageTypeTagKeys.IS_FIRE.equals(tag.tagKey());
            }
            return Objects.equals(resistance, DamageTypeTags.IS_FIRE);
        }
    }

    private static boolean inheritsDefault(Class<?> implementation, Method apiMethod) {
        Method actual = requiredMethod(implementation, apiMethod.getName(),
            apiMethod.getReturnType(), apiMethod.getParameterTypes());
        return actual.getDeclaringClass() == MapMeta.class && actual.isDefault();
    }

    private static Method requiredMethod(Class<?> type, String name, Class<?> result, Class<?>... parameters) {
        try {
            Method method = type.getMethod(name, parameters);
            if (method.getReturnType() != result) {
                throw new IllegalStateException("Unsupported metadata API return type: " + type.getName() + "." + name);
            }
            return method;
        } catch (NoSuchMethodException failure) {
            throw new MissingMethod(type.getName() + "." + name, failure);
        }
    }

    private static Object invoke(Method method, Object receiver, Object... arguments) {
        try {
            return method.invoke(receiver, arguments);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Metadata accessor failed: " + method.getName(), cause);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Metadata accessor is unavailable: " + method.getName(), failure);
        }
    }

    private static final class MissingMethod extends IllegalStateException {
        private MissingMethod(String method, NoSuchMethodException cause) {
            super("Required metadata API is unavailable: " + method, cause);
        }
    }
}

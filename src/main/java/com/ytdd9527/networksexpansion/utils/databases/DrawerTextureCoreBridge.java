package com.ytdd9527.networksexpansion.utils.databases;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Optional exact v84 numeric drawer API; neither a receipt nor the startup hint grants authority. */
final class DrawerTextureCoreBridge {
    private static final String GRANT_CLASS =
        "io.github.thebusybiscuit.slimefun4.core.services.stability.NetworksDrawerGrant";
    private final Plugin owner;
    private final Object service;
    private final Class<?> grantType;
    private final Method pending;
    private final Method register;
    private final Method prepare;
    private final Method authorization;
    private final Method complete;
    private final Method close;

    DrawerTextureCoreBridge(Plugin owner, Object service, Class<?> grantType) throws ReflectiveOperationException {
        this.owner = Objects.requireNonNull(owner);
        this.service = Objects.requireNonNull(service);
        this.grantType = grantType;
        if (!BooleanSupplier.class.isAssignableFrom(grantType) || !AutoCloseable.class.isAssignableFrom(grantType)) {
            throw new NoSuchMethodException("Incompatible numeric drawer grant contract");
        }
        Class<?> api = service.getClass();
        pending = exact(api, "isNetworksMaintenancePending", boolean.class, Plugin.class);
        register = exact(api, "registerNetworksDrawerMaintenance", boolean.class, Plugin.class, Consumer.class);
        prepare = exact(api, "prepareNetworksDrawerTemplate", ItemStack.class, grantType, ItemStack.class);
        authorization = exact(grantType, "authorization", String.class);
        complete = exact(grantType, "complete", boolean.class);
        close = exact(grantType, "close", void.class);
    }

    static Optional<DrawerTextureCoreBridge> discover(Plugin owner) throws ReflectiveOperationException {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Drawer bridge discovery requires the primary thread");
        Plugin core = Bukkit.getPluginManager().getPlugin("Slimefun");
        if (core == null || !core.isEnabled()) throw new IllegalStateException("Slimefun is unavailable");
        Method doctor;
        try {
            doctor = core.getClass().getMethod("getItemDoctorService");
        } catch (NoSuchMethodException olderCore) {
            return Optional.empty();
        }
        if (!Modifier.isStatic(doctor.getModifiers())) throw new NoSuchMethodException("Incompatible Doctor getter");
        Object itemDoctor = Objects.requireNonNull(doctor.invoke(null), "Missing Doctor service");
        Method resourcePack;
        try {
            resourcePack = itemDoctor.getClass().getMethod("getResourcePackDoctor");
        } catch (NoSuchMethodException olderCore) {
            return Optional.empty();
        }
        Object service = Objects.requireNonNull(resourcePack.invoke(itemDoctor), "Missing resource pack Doctor");
        boolean advertised = Arrays.stream(service.getClass().getMethods()).anyMatch(method ->
            method.getName().equals("isNetworksMaintenancePending")
                || method.getName().equals("registerNetworksDrawerMaintenance")
                || method.getName().equals("prepareNetworksDrawerTemplate"));
        Class<?> grantType;
        try {
            grantType = Class.forName(GRANT_CLASS, false, core.getClass().getClassLoader());
        } catch (ClassNotFoundException absent) {
            if (advertised) throw absent;
            return Optional.empty();
        }
        if (!advertised) throw new NoSuchMethodException("Numeric drawer grant present without service contract");
        return Optional.of(new DrawerTextureCoreBridge(owner, service, grantType));
    }

    private static Method exact(Class<?> type, String name, Class<?> result, Class<?>... args)
        throws NoSuchMethodException {
        Method method = type.getMethod(name, args);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers())) {
            throw new NoSuchMethodException("Incompatible numeric drawer method: " + name);
        }
        return method;
    }

    private void requirePrimary() {
        if (!Bukkit.isPrimaryThread() || !owner.isEnabled()
            || Bukkit.getPluginManager().getPlugin("Networks") != owner) {
            throw new IllegalStateException("Numeric drawer bridge requires the current primary-thread owner");
        }
    }

    boolean pending() {
        requirePrimary();
        return (Boolean) invoke(pending, service, owner);
    }

    boolean register(Consumer<Grant> callback) {
        requirePrimary();
        Objects.requireNonNull(callback);
        // This receiver is defined by the Networks class loader, not the core's.
        Consumer<Object> receiver = raw -> {
            requirePrimary();
            if (raw == null || raw.getClass() != grantType) {
                throw new IllegalStateException("Unexpected numeric drawer grant");
            }
            var grant = new Grant(raw);
            try {
                if (!grant.authorized()) throw new IllegalStateException("Numeric drawer grant already revoked");
                callback.accept(grant);
            } catch (RuntimeException | Error failure) {
                try {
                    grant.close();
                } catch (RuntimeException | Error closeFailure) {
                    if (closeFailure != failure) failure.addSuppressed(closeFailure);
                }
                throw failure;
            }
        };
        return (Boolean) invoke(register, service, owner, receiver);
    }

    final class Grant implements AutoCloseable {
        private final Object raw;
        private final BooleanSupplier supplier;
        private final String id;

        private Grant(Object raw) {
            this.raw = raw;
            supplier = (BooleanSupplier) raw;
            id = (String) invoke(authorization, raw);
            if (id == null || !id.matches("[0-9a-f]{64}")) {
                throw new IllegalStateException("Invalid numeric drawer receipt identifier");
            }
        }

        BooleanSupplier supplier() { return supplier; }
        String authorization() { return id; }
        boolean authorized() { return supplier.getAsBoolean(); }

        /** Detached template only; never pass an inventory slot or alter the historical original. */
        ItemStack prepare(ItemStack before) {
            requirePrimary();
            if (!authorized()) throw new IllegalStateException("Numeric drawer grant expired");
            byte[] original = before.serializeAsBytes();
            ItemStack input = before.clone();
            if (input == before || !Arrays.equals(original, input.serializeAsBytes())) {
                throw new IllegalStateException("Drawer template clone differs");
            }
            ItemStack after = (ItemStack) invoke(prepare, service, raw, input);
            if (!authorized() || !Arrays.equals(original, before.serializeAsBytes())
                || !Arrays.equals(original, input.serializeAsBytes()) || after == input || after == before) {
                throw new IllegalStateException("Numeric drawer preparation lost authority or detached identity");
            }
            return after;
        }

        // The caller must verify and archive all receipts before signaling completion.
        boolean complete() { return (Boolean) invoke(complete, raw); }
        @Override public void close() { invoke(close, raw); }
    }

    private static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("Numeric drawer core call failed: " + method.getName(), cause);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Numeric drawer core call unavailable: " + method.getName(), failure);
        }
    }
}

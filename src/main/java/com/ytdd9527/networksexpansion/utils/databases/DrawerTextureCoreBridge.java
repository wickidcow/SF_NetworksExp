package com.ytdd9527.networksexpansion.utils.databases;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Optional exact v84 drawer APIs; neither a receipt nor the startup hint grants authority. */
final class DrawerTextureCoreBridge {
    private static final String GRANT_CLASS =
        "io.github.thebusybiscuit.slimefun4.core.services.stability.NetworksDrawerGrant";
    private final Plugin owner;
    private final Object service;
    private final Class<?> grantType;
    private final Method pending;
    private final Method startupStatus;
    private final Registration registration;
    private final Method prepare;
    private final Method classify;
    private final Method disposition;
    private final Method replacement;

    enum Disposition { REPLACEMENT, ALREADY_CANONICAL, NOT_TARGET, PRESERVED_NUMERIC_CONFLICT, DEFERRED, FAILED, UNAUTHORIZED, UNCLASSIFIED }

    record Preparation(Disposition disposition, ItemStack replacement) {
        Preparation {
            Objects.requireNonNull(disposition);
            if ((disposition == Disposition.REPLACEMENT) != (replacement != null)) {
                throw new IllegalStateException("Inconsistent drawer classification payload");
            }
        }
    }
    private final Method authorization;
    private final Method complete;
    private final Method close;
    private final Method reportProgress;
    private final Method retirementAcknowledged;

    DrawerTextureCoreBridge(Plugin owner, Object service, Class<?> grantType) throws ReflectiveOperationException {
        this.owner = Objects.requireNonNull(owner);
        this.service = Objects.requireNonNull(service);
        this.grantType = grantType;
        if (!BooleanSupplier.class.isAssignableFrom(grantType) || !AutoCloseable.class.isAssignableFrom(grantType)) {
            throw new NoSuchMethodException("Incompatible numeric drawer grant contract");
        }
        Class<?> api = service.getClass();
        pending = exact(api, "isNetworksMaintenancePending", boolean.class, Plugin.class);
        startupStatus = DrawerTextureStartupObservation.bind(api, Plugin.class, grantType.getClassLoader());
        prepare = exact(api, "prepareNetworksDrawerTemplate", ItemStack.class, grantType, ItemStack.class);
        Method classification = null;
        boolean advertisedClassification = Arrays.stream(api.getMethods())
            .anyMatch(method -> method.getName().equals("classifyNetworksDrawerTemplate"));
        if (advertisedClassification) {
            Class<?> result = Class.forName(
                "io.github.thebusybiscuit.slimefun4.core.services.stability.NetworksDrawerPreparation",
                false, grantType.getClassLoader());
            Class<?> kind = Class.forName(result.getName() + "$Disposition", false, grantType.getClassLoader());
            classification = exact(api, "classifyNetworksDrawerTemplate", result, grantType, ItemStack.class);
            if (!kind.isEnum() || !Arrays.stream(kind.getEnumConstants()).map(value -> ((Enum<?>) value).name())
                .collect(java.util.stream.Collectors.toSet()).equals(java.util.Set.of(
                    "REPLACEMENT", "ALREADY_CANONICAL", "NOT_TARGET", "PRESERVED_NUMERIC_CONFLICT",
                    "DEFERRED", "FAILED", "UNAUTHORIZED"))) {
                throw new NoSuchMethodException("Incompatible numeric drawer classification enum");
            }
            disposition = exact(result, "disposition", kind);
            replacement = exact(result, "replacement", ItemStack.class);
        } else {
            disposition = null;
            replacement = null;
        }
        classify = classification;
        registration = Registration.bind(api, grantType, classify != null);
        authorization = exact(grantType, "authorization", String.class);
        complete = exact(grantType, "complete", boolean.class);
        close = exact(grantType, "close", void.class);
        boolean advertisesProgress = Arrays.stream(grantType.getMethods())
            .anyMatch(method -> method.getName().equals("reportProgress"));
        reportProgress = advertisesProgress ? exact(grantType, "reportProgress", boolean.class, long.class) : null;
        boolean advertisesRetirement = Arrays.stream(grantType.getMethods())
            .anyMatch(method -> method.getName().equals("isRetirementAcknowledged"));
        retirementAcknowledged = advertisesRetirement
            ? exact(grantType, "isRetirementAcknowledged", boolean.class) : null;
    }

    static Optional<DrawerTextureCoreBridge> discover(Plugin owner) throws ReflectiveOperationException {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Drawer bridge discovery requires the primary thread");
        Plugin core = Bukkit.getPluginManager().getPlugin("Slimefun");
        if (core == null || !core.isEnabled()) throw new IllegalStateException("Slimefun is unavailable");
        ClassLoader coreLoader = core.getClass().getClassLoader();
        Class<?> grantType = optionalType(GRANT_CLASS, coreLoader);
        boolean maintenanceTypePresent = grantType != null || optionalType(
            "io.github.thebusybiscuit.slimefun4.core.services.stability.NetworksMaintenanceStatus", coreLoader) != null;
        Method doctor;
        try {
            doctor = core.getClass().getMethod("getItemDoctorService");
        } catch (NoSuchMethodException olderCore) {
            if (maintenanceTypePresent) throw olderCore;
            return Optional.empty();
        }
        if (!Modifier.isStatic(doctor.getModifiers())) throw new NoSuchMethodException("Incompatible Doctor getter");
        Object itemDoctor = Objects.requireNonNull(doctor.invoke(null), "Missing Doctor service");
        Method resourcePack;
        try {
            resourcePack = itemDoctor.getClass().getMethod("getResourcePackDoctor");
        } catch (NoSuchMethodException olderCore) {
            if (maintenanceTypePresent) throw olderCore;
            return Optional.empty();
        }
        Object service = Objects.requireNonNull(resourcePack.invoke(itemDoctor), "Missing resource pack Doctor");
        boolean advertised = Arrays.stream(service.getClass().getMethods()).anyMatch(method ->
            method.getName().equals("isNetworksMaintenancePending")
                || method.getName().equals("getNetworksMaintenanceStatus")
                || method.getName().equals("registerNetworksDrawerMaintenance")
                || method.getName().equals("registerNetworksItemUpdateMaintenance")
                || method.getName().equals("prepareNetworksDrawerTemplate")
                || method.getName().equals("classifyNetworksDrawerTemplate"));
        if (grantType == null) {
            if (advertised || maintenanceTypePresent) throw new ClassNotFoundException(GRANT_CLASS);
            return Optional.empty();
        }
        if (!advertised) throw new NoSuchMethodException("Numeric drawer grant present without service contract");
        return Optional.of(new DrawerTextureCoreBridge(owner, service, grantType));
    }

    private static Class<?> optionalType(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException absent) {
            return null;
        }
    }

    /**
     * Ordinary startup refusal boundary, called under the database lease before opening SQLite.
     * A core without the optional contract retains its historical local receipt checks.
     * An advertised contract must positively establish no pending checkpoint; even that
     * observation does not replace the local owner/receipt checks or authorize migration.
     */
    static void requireOrdinaryStartup(Plugin owner) throws SQLException {
        try {
            if (!Bukkit.isPrimaryThread() || owner == null || !owner.isEnabled()
                || Bukkit.getPluginManager().getPlugin("Networks") != owner) {
                throw new IllegalStateException("Networks startup owner unavailable");
            }
            var bridge = discover(owner);
            if (bridge.isEmpty()) return;
            var status = bridge.get().startupObservation();
            if (status != DrawerTextureStartupObservation.Status.NO_PENDING_CHECKPOINT) {
                throw new SQLException("Networks drawer core checkpoint: " + status
                    + "; ordinary database startup refused. Preserve core and addon recovery receipts.");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            throw new SQLException("Networks drawer core startup observation unavailable; preserve recovery receipts", failure);
        }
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

    DrawerTextureStartupObservation.Status startupObservation() {
        return DrawerTextureStartupObservation.read(service, owner, startupStatus, pending, () -> {
            requirePrimary();
            return true;
        });
    }

    // Legacy hint retained for existing internal callers; never use false as admission.
    boolean pending() {
        requirePrimary();
        return (Boolean) invoke(pending, service, owner);
    }

    boolean supportsRetirementAcknowledgement() {
        return retirementAcknowledged != null;
    }

    /** Register only when all classification, progress and retirement capabilities are present. */
    void requireStartupMaintenanceContract() {
        requirePrimary();
        if (classify == null || reportProgress == null || retirementAcknowledged == null
                || startupObservation() == DrawerTextureStartupObservation.Status.UNAVAILABLE) {
            throw new IllegalStateException("Exact Slimefun Doctor startup maintenance contract is unavailable");
        }
    }

    /** Bind once. A failed or rejected registration must never retry via the numeric-only API. */
    record Registration(Method register, Method itemUpdate) {
        static Registration bind(Class<?> api, Class<?> grantType, boolean classified) throws NoSuchMethodException {
            boolean updated = Arrays.stream(api.getMethods())
                .anyMatch(method -> method.getName().equals("registerNetworksItemUpdateMaintenance"));
            if (!updated) {
                return new Registration(exact(api, "registerNetworksDrawerMaintenance",
                    boolean.class, Plugin.class, Consumer.class), null);
            }
            if (!classified) throw new NoSuchMethodException("Drawer item updates require exact classification");
            return new Registration(exact(api, "registerNetworksItemUpdateMaintenance",
                boolean.class, Plugin.class, Consumer.class), exact(grantType, "isItemUpdate", boolean.class));
        }

        boolean register(Object service, Plugin owner, Consumer<Object> receiver) {
            return (Boolean) invoke(register, service, owner, receiver);
        }

        boolean isItemUpdate(Object raw) {
            return itemUpdate != null && (Boolean) invoke(itemUpdate, raw);
        }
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
        return registration.register(service, owner, receiver);
    }

    final class Grant implements AutoCloseable {
        private final Object raw;
        private final BooleanSupplier supplier;
        private final String id;
        private final boolean itemUpdate;
        private final DrawerTextureProgress progress = new DrawerTextureProgress();

        private Grant(Object raw) {
            this.raw = raw;
            supplier = (BooleanSupplier) raw;
            itemUpdate = registration.isItemUpdate(raw);
            id = (String) invoke(authorization, raw);
            if (id == null || !id.matches("[0-9a-f]{64}")) {
                throw new IllegalStateException("Invalid numeric drawer receipt identifier");
            }
        }

        BooleanSupplier supplier() { return supplier; }
        String authorization() { return id; }
        boolean isItemUpdate() { return itemUpdate; }
        boolean authorized() { return supplier.getAsBoolean(); }
        boolean supportsRetirementAcknowledgement() { return retirementAcknowledged != null; }

        // Process-local, read-only signal. Never substitute this for write authorization.
        boolean isRetirementAcknowledged() {
            if (!supportsRetirementAcknowledgement()) {
                throw new IllegalStateException("Numeric drawer retirement acknowledgement unavailable");
            }
            return (Boolean) invoke(retirementAcknowledged, raw);
        }

        /** Detached template only; never pass an inventory slot or alter the historical original. */
        ItemStack prepare(ItemStack before) {
            requirePrimary();
            if (itemUpdate) throw new IllegalStateException("Drawer item updates require classification");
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

        Preparation classify(ItemStack before) {
            requirePrimary();
            if (!authorized()) throw new IllegalStateException("Numeric drawer grant expired");
            if (classify == null) {
                ItemStack candidate = prepare(before);
                return new Preparation(candidate == null ? Disposition.UNCLASSIFIED : Disposition.REPLACEMENT, candidate);
            }
            byte[] original = before.serializeAsBytes();
            ItemStack input = before.clone();
            if (input == before || !Arrays.equals(original, input.serializeAsBytes())) {
                throw new IllegalStateException("Drawer template clone differs");
            }
            Object result = Objects.requireNonNull(invoke(classify, service, raw, input));
            Disposition kind = Disposition.valueOf(((Enum<?>) invoke(disposition, result)).name());
            ItemStack after = (ItemStack) invoke(replacement, result);
            if (!authorized() || kind == Disposition.UNAUTHORIZED
                || !Arrays.equals(original, before.serializeAsBytes())
                || !Arrays.equals(original, input.serializeAsBytes()) || after == input || after == before) {
                throw new IllegalStateException("Numeric drawer classification lost authority or detached identity");
            }
            return new Preparation(kind, after);
        }

        /** Record actual completed primary-thread review work, never an idle poll or dispatch. */
        void completedBatch() { progress.completedBatch(); }

        /** SQL/ownership worker only. The same grant counter spans all review phases. */
        void reportCompletedBatches(DrawerTextureReviewSnapshot snapshot) {
            if (Bukkit.isPrimaryThread() || !snapshot.matchesGrant(this)) {
                throw new IllegalStateException("Drawer progress requires the same grant on the ownership worker");
            }
            try {
                // Older core shapes retain the original timeout; no renewal is inferred.
                progress.report(snapshot::owned, count -> reportProgress == null
                    || (Boolean) invoke(reportProgress, raw, count));
            } catch (RuntimeException | Error failure) {
                try {
                    close();
                } catch (RuntimeException | Error closeFailure) {
                    if (closeFailure != failure) failure.addSuppressed(closeFailure);
                }
                throw failure;
            }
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

package com.ytdd9527.networksexpansion.utils.databases;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/** Read-only optional core observation, never a grant or proof of owner receipt recovery. */
final class DrawerTextureStartupObservation {
    private static final String API_METHOD = "getNetworksMaintenanceStatus";
    private static final String API_TYPE =
        "io.github.thebusybiscuit.slimefun4.core.services.stability.NetworksMaintenanceStatus";

    enum Status { NO_PENDING_CHECKPOINT, PENDING, UNAVAILABLE }

    private DrawerTextureStartupObservation() { }

    static Method bind(Class<?> api, Class<?> ownerType, ClassLoader coreLoader) throws ReflectiveOperationException {
        if (Arrays.stream(api.getMethods()).noneMatch(method -> method.getName().equals(API_METHOD))) return null;
        Class<?> type = Class.forName(API_TYPE, false, coreLoader);
        Method method = api.getMethod(API_METHOD, ownerType);
        if (!type.isEnum() || method.getReturnType() != type || Modifier.isStatic(method.getModifiers())
            || !Arrays.stream(type.getEnumConstants()).map(value -> ((Enum<?>) value).name())
                .collect(Collectors.toSet()).equals(Set.of("NO_PENDING_CHECKPOINT", "PENDING", "UNAVAILABLE"))) {
            throw new NoSuchMethodException("Incompatible Networks maintenance observation contract");
        }
        return method;
    }

    static Status read(Object service, Object owner, Method observation, Method legacyHint, BooleanSupplier currentOwner) {
        try {
            if (!currentOwner.getAsBoolean()) return Status.UNAVAILABLE;
            Status result;
            if (observation == null) {
                // The older false response conflates absence with an ineligible owner or stopping core.
                result = Boolean.TRUE.equals(legacyHint.invoke(service, owner)) ? Status.PENDING : Status.UNAVAILABLE;
            } else {
                Object raw = observation.invoke(service, owner);
                if (!(raw instanceof Enum<?> value) || value.getDeclaringClass() != observation.getReturnType()) {
                    return Status.UNAVAILABLE;
                }
                result = Status.valueOf(value.name());
            }
            return currentOwner.getAsBoolean() ? result : Status.UNAVAILABLE;
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Error error && !(error instanceof LinkageError)) throw error;
            return Status.UNAVAILABLE;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return Status.UNAVAILABLE;
        }
    }
}

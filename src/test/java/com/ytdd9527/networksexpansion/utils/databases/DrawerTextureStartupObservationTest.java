package com.ytdd9527.networksexpansion.utils.databases;

import io.github.thebusybiscuit.slimefun4.core.services.stability.NetworksMaintenanceStatus;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureStartupObservationTest {
    public static class Legacy {
        boolean hint;
        int calls;
        public boolean isNetworksMaintenancePending(Object owner) { calls++; return hint; }
    }

    public static final class Modern extends Legacy {
        NetworksMaintenanceStatus status;
        int behavior;
        int observed;
        public NetworksMaintenanceStatus getNetworksMaintenanceStatus(Object owner) {
            observed++;
            if (behavior == 1) throw new IllegalStateException("unavailable");
            if (behavior == 2) throw new NoClassDefFoundError("unavailable");
            return status;
        }
    }

    public static final class WrongResult extends Legacy {
        public String getNetworksMaintenanceStatus(Object owner) { return "NO_PENDING_CHECKPOINT"; }
    }

    public static final class WrongParameter extends Legacy {
        public NetworksMaintenanceStatus getNetworksMaintenanceStatus(String owner) { return null; }
    }

    public static final class StaticMethod extends Legacy {
        public static NetworksMaintenanceStatus getNetworksMaintenanceStatus(Object owner) { return null; }
    }

    private static Method bind(Class<?> api) throws Exception {
        return DrawerTextureStartupObservation.bind(api, Object.class, api.getClassLoader());
    }

    @Test void requiresExactAdvertisedMethodAndNeverFallsBackOnMalformedShape() throws Exception {
        assertNull(bind(Legacy.class));
        assertNotNull(bind(Modern.class));
        for (Class<?> invalid : new Class<?>[] {WrongResult.class, WrongParameter.class, StaticMethod.class}) {
            assertThrows(NoSuchMethodException.class, () -> bind(invalid));
        }
    }

    @Test void oldFalseIsUnavailableAndOldTrueIsOnlyPending() throws Exception {
        var legacy = Legacy.class.getMethod("isNetworksMaintenancePending", Object.class);
        var service = new Legacy();
        Object owner = new Object();
        assertEquals(DrawerTextureStartupObservation.Status.UNAVAILABLE,
            DrawerTextureStartupObservation.read(service, owner, null, legacy, () -> true));
        service.hint = true;
        assertEquals(DrawerTextureStartupObservation.Status.PENDING,
            DrawerTextureStartupObservation.read(service, owner, null, legacy, () -> true));
        assertEquals(2, service.calls);
    }

    @Test void modernObservationNeverFallsBackToLegacyAndRechecksOwnership() throws Exception {
        var legacy = Legacy.class.getMethod("isNetworksMaintenancePending", Object.class);
        var modern = bind(Modern.class);
        Object owner = new Object();
        for (var status : NetworksMaintenanceStatus.values()) {
            for (boolean hint : new boolean[] {false, true}) {
                for (int behavior = 0; behavior < 3; behavior++) {
                    var service = new Modern();
                    service.hint = hint;
                    service.status = status;
                    service.behavior = behavior;
                    var expected = behavior == 0
                        ? DrawerTextureStartupObservation.Status.valueOf(status.name())
                        : DrawerTextureStartupObservation.Status.UNAVAILABLE;
                    assertEquals(expected, DrawerTextureStartupObservation.read(service, owner, modern, legacy, () -> true));
                    assertEquals(0, service.calls);
                    assertEquals(1, service.observed);
                }
            }
        }
        var service = new Modern();
        service.hint = true;
        assertEquals(DrawerTextureStartupObservation.Status.UNAVAILABLE,
            DrawerTextureStartupObservation.read(service, owner, modern, legacy, () -> true));
        assertEquals(0, service.calls);
        service.status = NetworksMaintenanceStatus.NO_PENDING_CHECKPOINT;
        AtomicInteger ownerChecks = new AtomicInteger();
        assertEquals(DrawerTextureStartupObservation.Status.UNAVAILABLE,
            DrawerTextureStartupObservation.read(service, owner, modern, legacy, () -> ownerChecks.incrementAndGet() == 1));
        assertEquals(2, ownerChecks.get());
        assertEquals(0, service.calls);
        assertEquals(2, service.observed);
        assertEquals(DrawerTextureStartupObservation.Status.UNAVAILABLE,
            DrawerTextureStartupObservation.read(service, owner, modern, legacy, () -> false));
        assertEquals(2, service.observed);
    }
}

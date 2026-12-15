package com.ytdd9527.networksexpansion.utils.databases;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class DrawerTextureCoreBridgeTest {
    public static class Grant implements BooleanSupplier, AutoCloseable {
        @Override public boolean getAsBoolean() { return true; }
        public String authorization() { return "a".repeat(64); }
        public boolean complete() { return true; }
        @Override public void close() { }
    }
    public static final class ProgressGrant extends Grant {
        public boolean reportProgress(long count) { return count > 0; }
    }
    public static final class WrongProgressGrant extends Grant {
        public Boolean reportProgress(long count) { return count > 0; }
    }
    public static final class ProgressService {
        public boolean isNetworksMaintenancePending(Plugin owner) { return true; }
        public boolean registerNetworksDrawerMaintenance(Plugin owner, Consumer<ProgressGrant> callback) { return true; }
        public ItemStack prepareNetworksDrawerTemplate(ProgressGrant grant, ItemStack before) { return null; }
        public ItemStack prepareNetworksDrawerTemplate(WrongProgressGrant grant, ItemStack before) { return null; }
    }
    public static final class Complete {
        public boolean isNetworksMaintenancePending(Plugin owner) { return true; }
        public boolean registerNetworksDrawerMaintenance(Plugin owner, Consumer<Grant> callback) { return true; }
        public ItemStack prepareNetworksDrawerTemplate(Grant grant, ItemStack before) { return null; }
    }
    public static final class WrongReturn {
        public boolean isNetworksMaintenancePending(Plugin owner) { return true; }
        public boolean registerNetworksDrawerMaintenance(Plugin owner, Consumer<Grant> callback) { return true; }
        public Object prepareNetworksDrawerTemplate(Grant grant, ItemStack before) { return null; }
    }
    public static final class PartialClassification {
        public boolean isNetworksMaintenancePending(Plugin owner) { return true; }
        public boolean registerNetworksDrawerMaintenance(Plugin owner, Consumer<Grant> callback) { return true; }
        public ItemStack prepareNetworksDrawerTemplate(Grant grant, ItemStack before) { return null; }
        public Object classifyNetworksDrawerTemplate(Grant grant, ItemStack before) { return null; }
    }
    public static final class Partial {
        public boolean isNetworksMaintenancePending(Plugin owner) { return true; }
    }

    public static final class ScopedGrant extends Grant {
        private final boolean update;
        ScopedGrant(boolean update) { this.update = update; }
        public boolean isItemUpdate() { return update; }
    }
    public static final class BoxedScope extends Grant {
        public Boolean isItemUpdate() { return true; }
    }
    public static final class PairedRegistration {
        public boolean registerNetworksDrawerMaintenance(Plugin owner, Consumer<ScopedGrant> callback) {
            throw new AssertionError("Must never downgrade a rejected registration");
        }
        public boolean registerNetworksItemUpdateMaintenance(Plugin owner, Consumer<ScopedGrant> callback) {
            return false;
        }
    }
    public static final class BrokenRegistration {
        public boolean registerNetworksDrawerMaintenance(Plugin owner, Consumer<ScopedGrant> callback) { return true; }
        public Boolean registerNetworksItemUpdateMaintenance(Plugin owner, Consumer<ScopedGrant> callback) { return true; }
    }

    @Test void legacyRegistrationOnlyReceivesNumericAuthority() throws ReflectiveOperationException {
        var legacy = DrawerTextureCoreBridge.Registration.bind(Complete.class, Grant.class, false);
        assertTrue(legacy.register(new Complete(), mock(Plugin.class), raw -> { }));
        assertFalse(legacy.isItemUpdate(new Grant()));
    }

    @Test void preferredRegistrationHonorsRejectionAndScopesEachGrantSeparately() throws ReflectiveOperationException {
        var paired = DrawerTextureCoreBridge.Registration.bind(PairedRegistration.class, ScopedGrant.class, true);
        assertFalse(paired.register(new PairedRegistration(), mock(Plugin.class), raw -> { }));
        assertFalse(paired.isItemUpdate(new ScopedGrant(false)));
        assertTrue(paired.isItemUpdate(new ScopedGrant(true)));
    }

    @Test void partialItemUpdateContractsCannotDowngradeOrGrantAuthority() {
        assertThrows(NoSuchMethodException.class, () ->
            DrawerTextureCoreBridge.Registration.bind(PairedRegistration.class, ScopedGrant.class, false));
        assertThrows(NoSuchMethodException.class, () ->
            DrawerTextureCoreBridge.Registration.bind(PairedRegistration.class, Grant.class, true));
        assertThrows(NoSuchMethodException.class, () ->
            DrawerTextureCoreBridge.Registration.bind(PairedRegistration.class, BoxedScope.class, true));
        assertThrows(NoSuchMethodException.class, () ->
            DrawerTextureCoreBridge.Registration.bind(BrokenRegistration.class, ScopedGrant.class, true));
    }

    @Test void advertisedProgressMustHaveExactPrimitiveSignature() {
        Plugin owner = mock(Plugin.class);
        assertDoesNotThrow(() -> new DrawerTextureCoreBridge(owner, new ProgressService(), ProgressGrant.class));
        assertThrows(NoSuchMethodException.class,
            () -> new DrawerTextureCoreBridge(owner, new ProgressService(), WrongProgressGrant.class));
    }

    @Test void exactOptionalCoreContractBindsWithoutCallingGameplay() {
        Plugin owner = mock(Plugin.class);
        assertDoesNotThrow(() -> new DrawerTextureCoreBridge(owner, new Complete(), Grant.class));
        assertThrows(NoSuchMethodException.class, () -> new DrawerTextureCoreBridge(owner, new Partial(), Grant.class));
        assertThrows(ReflectiveOperationException.class, () -> new DrawerTextureCoreBridge(owner, new PartialClassification(), Grant.class));
        assertThrows(NoSuchMethodException.class, () -> new DrawerTextureCoreBridge(owner, new WrongReturn(), Grant.class));
        assertThrows(NoSuchMethodException.class, () -> new DrawerTextureCoreBridge(owner, new Complete(), Object.class));
    }
}

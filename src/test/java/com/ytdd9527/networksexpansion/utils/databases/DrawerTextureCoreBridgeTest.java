package com.ytdd9527.networksexpansion.utils.databases;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

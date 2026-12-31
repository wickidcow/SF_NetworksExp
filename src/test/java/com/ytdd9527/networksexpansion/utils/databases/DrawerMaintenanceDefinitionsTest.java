package com.ytdd9527.networksexpansion.utils.databases;

import com.ytdd9527.networksexpansion.implementation.ExpansionItemStacks;
import io.github.sefiraat.networks.slimefun.NetworksSlimefunItemStacks;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Source-locked maintenance-only selection: a newly registered Networks ID
 * cannot bypass the shadow catalog through a silent field/mapping change.
 * Reflecting field metadata does NOT instantiate real machine classes.
 */
class DrawerMaintenanceDefinitionsTest {
    @Test
    void originalStackCatalogMatchesExactProductionRegistrationList() throws Exception {
        var available = names(DrawerMaintenanceDefinitions.stackFields(NetworksSlimefunItemStacks.class, 72));
        assertEquals(72, available.size());
        String source = Files.readString(Path.of(
                "src/main/java/io/github/sefiraat/networks/slimefun/NetworkSlimefunItems.java"));
        String setup = source.substring(source.indexOf("public static void setup()"));
        Set<String> registered = match(setup, "([A-Z_0-9]+)\\.register\\(plugin\\)");
        assertTrue(registered.remove("NETWORK_ADMIN_DEBUGGER"));
        assertTrue(registered.add("NETWORK_DEBUG_STICK"));
        assertEquals(available, registered,
                "Review a newly added original Networks item before allowing private drawer migration");
    }

    @Test
    void expansionStackCatalogMatchesEveryActualSetupRegistrationAndPlaceholder() throws Exception {
        var available = names(DrawerMaintenanceDefinitions.stackFields(ExpansionItemStacks.class, 217));
        assertEquals(217, available.size());
        assertTrue(available.remove("LINKER_GRID"));
        String source = Files.readString(Path.of(
                "src/main/java/com/ytdd9527/networksexpansion/setup/SetupUtil.java"));
        var selected = match(source, "ExpansionItems\\.([A-Z_0-9]+)\\.registerThis\\(\\)");
        assertEquals(215, selected.size());
        assertTrue(selected.contains("AUTHOR_WICKIDCOW"));
        assertTrue(selected.add("PLACEHOLDER_ITEM"));
        assertEquals(available, selected,
                "Review any new expansion item or unregistered template before private repair");
    }

    @Test
    void onlyFinalPublicStaticSlimefunTemplatesAreConsideredForMaintenance() {
        for (Class<?> source : new Class<?>[] {NetworksSlimefunItemStacks.class, ExpansionItemStacks.class}) {
            for (var field : DrawerMaintenanceDefinitions.stackFields(
                    source, source == NetworksSlimefunItemStacks.class ? 72 : 217)) {
                assertTrue(Modifier.isPublic(field.getModifiers()));
                assertTrue(Modifier.isStatic(field.getModifiers()));
                assertTrue(Modifier.isFinal(field.getModifiers()));
                assertEquals(SlimefunItemStack.class, field.getType());
            }
        }
    }

    @Test
    void unsupportedOrChangedCatalogSizeRefusesInsteadOfSkippingUnknownIds() {
        assertThrows(IllegalStateException.class,
                () -> DrawerMaintenanceDefinitions.stackFields(NetworksSlimefunItemStacks.class, 71));
        assertThrows(IllegalStateException.class,
                () -> DrawerMaintenanceDefinitions.stackFields(ExpansionItemStacks.class, 216));
        assertThrows(IllegalStateException.class,
                () -> DrawerMaintenanceDefinitions.stackFields(ExpansionItemStacks.class, 218));
    }

    @Test
    void maintenanceDefinitionsNeverInvokeRealMachineConstructorsOrSetupIntegration() throws Exception {
        String path = "src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerMaintenanceDefinitions.java";
        String source = Files.readString(Path.of(path));
        assertFalse(source.contains("NetworkSlimefunItems.class"));
        assertFalse(source.contains("ExpansionItems.class"));
        assertFalse(source.contains("setupIntegration()"));
        assertFalse(source.contains("setupAll()"));
        assertTrue(source.contains("RecipeType.NULL"));
        assertTrue(source.contains("new ItemStack(official)"));
        assertFalse(source.contains("new BlockMenuPreset"));
        assertTrue(source.contains("public boolean canUse(@NotNull Player player"));
        assertTrue(source.contains("new BlockBreakHandler(false, false)"));
        assertTrue(source.contains("event.setCancelled(true)"));
        assertTrue(source.contains("implements NotConfigurable, WitherProof"));
    }

    private static Set<String> names(java.util.List<java.lang.reflect.Field> fields) {
        Set<String> set = new HashSet<>();
        for (var f : fields) assertTrue(set.add(f.getName()), "Duplicate template field " + f.getName());
        return set;
    }

    private static Set<String> match(String source, String expression) {
        var result = new HashSet<String>();
        var matcher = Pattern.compile(expression).matcher(source);
        while (matcher.find()) assertTrue(result.add(matcher.group(1)),
                "Duplicate official item registration " + matcher.group(1));
        return result;
    }
}

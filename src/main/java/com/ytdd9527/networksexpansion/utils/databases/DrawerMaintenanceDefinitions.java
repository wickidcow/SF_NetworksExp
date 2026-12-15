package com.ytdd9527.networksexpansion.utils.databases;

import com.ytdd9527.networksexpansion.core.items.SpecialSlimefunItem;
import com.ytdd9527.networksexpansion.implementation.ExpansionItemStacks;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.slimefun.NetworksSlimefunItemStacks;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.items.ItemState;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.attributes.NotConfigurable;
import io.github.thebusybiscuit.slimefun4.core.attributes.WitherProof;
import io.github.thebusybiscuit.slimefun4.core.handlers.BlockBreakHandler;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wither;
import org.bukkit.event.block.BlockBreakEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Read-only Slimefun ID definitions for maintenance-only drawer classification.
 *
 * <p>Never load NetworkSlimefunItems or ExpansionItems here: their constructors,
 * preRegister hooks, menu presets and runtime integrations can alter the world
 * before a private drawer database is reconciled. Only the stack-template
 * classes are accessed. No recipes, ticker callbacks or menus are installed by
 * the sterile definitions. A new server restart must register real items.
 *
 * <p>The field count and exact source registration manifest are regression
 * guarded; any changed addon catalog must be reviewed before migration.
 */
public final class DrawerMaintenanceDefinitions {
    private static final int ORIGINAL_STACK_FIELDS = 72;
    private static final int EXPANSION_STACK_FIELDS = 216;
    private static final String NEVER_REGISTERED_EXPANSION_FIELD = "LINKER_GRID";

    private DrawerMaintenanceDefinitions() {}

    /** Names only; does not run either stack-template class's static initializer. */
    static List<Field> stackFields(Class<?> source, int expected) {
        List<Field> fields = new ArrayList<>();
        for (Field field : source.getDeclaredFields()) {
            if (Modifier.isPublic(field.getModifiers())
                    && Modifier.isStatic(field.getModifiers())
                    && Modifier.isFinal(field.getModifiers())
                    && field.getType() == SlimefunItemStack.class) {
                fields.add(field);
            }
        }
        fields.sort(Comparator.comparing(Field::getName));
        if (fields.size() != expected) {
            throw new IllegalStateException(
                    "Networks Doctor template inventory changed: " + source.getName()
                            + " expected " + expected + ", found " + fields.size());
        }
        return List.copyOf(fields);
    }

    /**
     * Use on the server primary thread only, after explicit MAINTENANCE_ONLY
     * selection. The caller must leave query workers, listeners and shared
     * tickers unstarted, and must require a full restart before normal runtime.
     *
     * @return number of registered sterile, gameplay-free definitions
     */
    public static int registerSterileDefinitions(Networks owner) {
        if (owner == null || owner != Networks.getInstance() || !owner.isEnabled()
                || !Bukkit.isPrimaryThread() || !Networks.isDrawerMaintenanceOnly()) {
            throw new IllegalStateException("Networks Doctor definitions require a live maintenance-only owner");
        }

        // Validate the full catalog before publishing *any* Slimefun ID.
        var original = stackFields(NetworksSlimefunItemStacks.class, ORIGINAL_STACK_FIELDS);
        var expansion = stackFields(ExpansionItemStacks.class, EXPANSION_STACK_FIELDS);
        var definitions = new ArrayList<SlimefunItemStack>(original.size() + expansion.size());
        var identities = new HashSet<String>();
        collect(original, false, definitions, identities);
        // A disabled expansion may leave historical private stock behind. Do
        // not re-enable any of its definitions merely to make a repair pass
        // look successful; their rows must remain deferred until an operator
        // explicitly enables the compatible feature and retries.
        if (Networks.getConfigManager().isNetworksExpansionEnabled()) {
            collect(expansion, true, definitions, identities);
        }

        // This is a category for internal definitions, not a normal user guide page.
        ItemGroup privateGroup = new ItemGroup(
                new NamespacedKey(owner, "networks_doctor_maintenance_only"),
                new ItemStack(Material.BARRIER));
        // Ordinary registration writes Items.yml defaults and reads gameplay
        // flags back from that file. Explicitly admit only previously enabled IDs.
        var prepared = new ArrayList<SterileItem>(definitions.size());
        int deferred = 0;
        for (SlimefunItemStack official : definitions) {
            if (!Networks.isDrawerMaintenanceOnly() || !Bukkit.isPrimaryThread()) {
                throw new IllegalStateException("Networks maintenance generation retired during definition setup");
            }
            String id = official.getItemId();
            if (SlimefunItem.getById(id) != null) {
                throw new IllegalStateException("Networks Doctor identity already registered: " + id);
            }
            // The vanilla copy detaches the SlimefunItemStack subtype while retaining
            // its material/PDC/lore/custom-model bytes. Never mutate the template.
            ItemStack detached = new ItemStack(official);
            String storedId = Slimefun.getItemDataService().getItemData(detached).orElse(null);
            if (!id.equals(storedId) || detached.getType().isAir() || detached.getAmount() != 1) {
                throw new IllegalStateException("Networks Doctor template is not an exact Slimefun ID: " + id);
            }
            if (!maintenanceConfiguredEnabled(Slimefun.getItemCfg().getValue(id + ".enabled"))) {
                deferred++;
                continue;
            }
            prepared.add(new SterileItem(privateGroup, detached, id));
        }
        if (deferred > 0) {
            owner.getLogger().warning("Networks Doctor deferred " + deferred
                    + " definition(s) without an explicit enabled item setting; "
                    + "their private stock remains unclassified and cannot authorize completion.");
        }
        int count = 0;
        for (SterileItem shadow : prepared) {
            String id = shadow.getId();
            if (!Networks.isDrawerMaintenanceOnly() || !Bukkit.isPrimaryThread()
                    || SlimefunItem.getById(id) != null
                    || !maintenanceConfiguredEnabled(Slimefun.getItemCfg().getValue(id + ".enabled"))) {
                throw new IllegalStateException("Networks Doctor definition admission changed: " + id);
            }
            shadow.register(owner);
            if (SlimefunItem.getById(id) != shadow || shadow.getState() != ItemState.ENABLED
                    || !shadow.isHidden() || shadow.isUseableInWorkbench()
                    || shadow.isEnchantable() || shadow.isDisenchantable()
                    || Slimefun.getRegistry().getTickerBlocks().contains(id)
                    || Slimefun.getRegistry().getMenuPresets().containsKey(id)) {
                throw new IllegalStateException("Networks Doctor definition acquired gameplay handlers: " + id);
            }
            count++;
        }
        return count;
    }

    private static void collect(List<Field> fields, boolean expansion,
                                List<SlimefunItemStack> templates, Set<String> identities) {
        for (Field field : fields) {
            if (expansion && NEVER_REGISTERED_EXPANSION_FIELD.equals(field.getName())) {
                continue;
            }
            final SlimefunItemStack template;
            try {
                template = (SlimefunItemStack) field.get(null);
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException("Cannot read official Networks item stack: " + field.getName(), failure);
            }
            if (template == null || template.getItemId() == null
                    || !template.getItemId().matches("NTW_[A-Z0-9_]+")) {
                throw new IllegalStateException("Invalid Networks Doctor item template: " + field.getName());
            }
            String id = template.getItemId();
            if (!identities.add(id)) {
                throw new IllegalStateException("Duplicate Networks Doctor item identity: " + id);
            }
            if (!expansion || SpecialSlimefunItem.isEnabledForConfiguredRegistration(id)) {
                templates.add(template);
            }
        }
    }

    static boolean maintenanceConfiguredEnabled(Object saved) {
        return Boolean.TRUE.equals(saved);
    }

    /**
     * No gameplay handlers or recipes. A protective break veto is deliberately
     * present: absence of a handler is not a veto in core block destruction.
     */
    private static final class SterileItem extends SlimefunItem implements NotConfigurable, WitherProof {
        private SterileItem(ItemGroup group, ItemStack template, String id) {
            super(group, template, id, RecipeType.NULL, new ItemStack[9]);
            setHidden(true);
            setUseableInWorkbench(false);
            enchantable = false;
            disenchantable = false;
        }

        @Override
        public boolean canUse(@NotNull Player player, boolean sendMessage) {
            return false;
        }

        @Override
        public void preRegister() {
            addItemHandler(new BlockBreakHandler(false, false) {
                @Override
                public void onPlayerBreak(@NotNull BlockBreakEvent event, @NotNull ItemStack item,
                        @NotNull List<ItemStack> drops) {
                    event.setCancelled(true);
                }
            });
        }

        @Override
        public void onAttack(@NotNull Block block, @NotNull Wither wither) {
            // No particles, drops, block mutation or world access.
        }

        @Override
        public void load() {
            // Never publish a guide entry or even a NULL recipe.
        }
    }
}

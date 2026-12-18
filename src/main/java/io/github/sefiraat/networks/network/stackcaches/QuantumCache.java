package io.github.sefiraat.networks.network.stackcaches;

import com.balugaq.netex.utils.Lang;
import com.ytdd9527.networksexpansion.utils.TextUtil;
import net.kyori.adventure.text.Component;
import io.github.sefiraat.networks.utils.DisplayNameUtils;
import io.github.sefiraat.networks.utils.StackUtils;
import lombok.Getter;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Thread-safe amount and stored-item state for Network Quantum Storage. */
public class QuantumCache extends ItemStackCache {

    @Nullable
    private ItemMeta storedItemMeta;
    private final boolean supportsCustomMaxAmount;

    private volatile long limit;
    private volatile long amount;

    @Getter
    private volatile boolean voidExcess;

    // Only compared on the same live cache under its monitor. Never persisted with stored items.
    private transient long mutationRevision;

    public synchronized long getMutationRevision() {
        return mutationRevision;
    }

    private void changed() {
        if (mutationRevision < Long.MAX_VALUE) mutationRevision++;
    }

    private void updateAmount(long value) {
        if (this.amount != value) changed();
        this.amount = value;
    }

    public synchronized void setVoidExcess(boolean voidExcess) {
        if (this.voidExcess != voidExcess) changed();
        this.voidExcess = voidExcess;
    }

    public QuantumCache(
        @Nullable ItemStack storedItem,
        long amount,
        int limit,
        boolean voidExcess,
        boolean supportsCustomMaxAmount) {
        this(storedItem, amount, (long) limit, voidExcess, supportsCustomMaxAmount);
    }

    public QuantumCache(
        @Nullable ItemStack storedItem,
        long amount,
        long limit,
        boolean voidExcess,
        boolean supportsCustomMaxAmount) {
        super(storedItem);
        this.storedItemMeta = storedItem == null ? null : storedItem.getItemMeta();
        final long repairedAmount = repairLegacyNegative(amount);
        // Never truncate persisted contents merely because an older custom limit is malformed or too small.
        this.limit = Math.max(Math.max(1L, limit), repairedAmount);
        this.amount = clampAmount(repairedAmount, this.limit);
        this.voidExcess = voidExcess;
        this.supportsCustomMaxAmount = supportsCustomMaxAmount;
    }

    public int getLimit() {
        return limit > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) limit;
    }

    public long getLimitLong() {
        return limit;
    }

    public synchronized void setLimit(long newLimit) {
        // Lowering a configured limit must never delete already stored items.
        long effective = Math.max(Math.max(1L, newLimit), this.amount);
        if (this.limit != effective) changed();
        this.limit = effective;
    }

    public int getAmountInt() {
        return amount > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) amount;
    }

    public long getAmountLong() {
        return amount;
    }

    public synchronized void setAmount(int newAmount) {
        setAmount((long) newAmount);
    }

    public synchronized void setAmount(long newAmount) {
        updateAmount(clampAmount(repairLegacyNegative(newAmount), this.limit));
    }

    /**
     * Adds an incoming amount and returns the unaccepted remainder. In void mode the excess is intentionally
     * consumed and therefore the remainder is zero.
     */
    public synchronized int increaseAmount(int incoming) {
        if (incoming <= 0) {
            return 0;
        }

        final long capacity = Math.max(0L, this.limit - this.amount);
        final int accepted = (int) Math.min((long) incoming, capacity);
        updateAmount(this.amount + accepted);
        return this.voidExcess ? 0 : incoming - accepted;
    }

    /**
     * Atomically validates the live assigned template and accepts a matching source stack.
     * The caller commits the returned remainder to its source inventory. Keeping matching
     * and quantity mutation under one cache lock prevents conversion of an incoming item
     * into a different item assigned between those two operations.
     *
     * @return unaccepted source quantity; zero also represents deliberate void-excess disposal
     */
    public synchronized int increaseMatchingAmount(@NotNull ItemStack incoming) {
        if (incoming.getAmount() <= 0) {
            return 0;
        }
        if (!StackUtils.itemsMatch(this, incoming)) {
            return incoming.getAmount();
        }
        return increaseAmount(incoming.getAmount());
    }

    /**
     * Accept a long-sized offer against the live assigned template in one
     * cache operation. The template is never modified. Exact admission
     * rejects a non-void offer that cannot fit in full.
     */
    public synchronized long increaseMatchingAmountLong(@NotNull ItemStack template, long incoming, boolean exact) {
        if (incoming <= 0L) return 0L;
        if (!StackUtils.itemsMatch(this, template)) return incoming;
        final QuantumBulkAdmission.Plan plan = QuantumBulkAdmission.plan(
            this.amount, this.limit, incoming, this.voidExcess, exact);
        updateAmount(plan.stored());
        return plan.remainder();
    }

    /**
     * Restores a previously withdrawn amount without applying void-excess semantics.
     *
     * @return any amount that could not be restored
     */
    public synchronized int restoreAmount(int restored) {
        if (restored <= 0) {
            return 0;
        }
        final long capacity = Math.max(0L, this.limit - this.amount);
        final int accepted = (int) Math.min((long) restored, capacity);
        updateAmount(this.amount + accepted);
        return restored - accepted;
    }

    public synchronized void reduceAmount(int removed) {
        if (removed <= 0) {
            return;
        }
        updateAmount(Math.max(0L, this.amount - removed));
    }

    @Nullable
    public synchronized ItemStack withdrawItem(int requested) {
        if (requested <= 0 || this.amount <= 0 || this.getItemStack() == null) {
            return null;
        }

        final int withdrawn = (int) Math.min(this.amount, (long) requested);
        if (withdrawn <= 0) {
            return null;
        }

        final ItemStack clone = this.getItemStack().clone();
        clone.setAmount(withdrawn);
        updateAmount(this.amount - withdrawn);
        return clone;
    }

    @Nullable
    public synchronized ItemStack withdrawItem() {
        final ItemStack stored = this.getItemStack();
        return stored == null ? null : withdrawItem(stored.getMaxStackSize());
    }

    @Override
    @Nullable
    public synchronized ItemStack getItemStack() {
        return super.getItemStack();
    }

    @Override
    public synchronized void setItemStack(@Nullable ItemStack itemStack) {
        ItemMeta meta = itemStack == null ? null : itemStack.getItemMeta();
        super.setItemStack(itemStack);
        storedItemMeta = meta;
        changed();
    }

    @Nullable
    public synchronized ItemMeta getStoredItemMeta() {
        return this.storedItemMeta;
    }

    public boolean supportsCustomMaxAmount() {
        return this.supportsCustomMaxAmount;
    }

    public void addMetaLore(@NotNull ItemMeta itemMeta) {
        List<Component> old = itemMeta.lore();
        final List<Component> lore = old != null ? new ArrayList<>(old) : new ArrayList<>();
        lore.add(Component.empty());
        lore.add(TextUtil.component(storedItemLine()));
        lore.add(TextUtil.component(storedAmountLine()));
        if (this.supportsCustomMaxAmount) {
            lore.add(TextUtil.component(customLimitLine()));
        }
        itemMeta.lore(lore);
    }

    /** Updates historical cache lore defensively, even when an older item has missing lines. */
    public void updateMetaLore(@NotNull ItemMeta itemMeta) {
        final List<Component> previous = itemMeta.lore();
        final List<Component> existing = previous == null ? new ArrayList<>() : new ArrayList<>(previous);
        final int requiredTail = this.supportsCustomMaxAmount ? 3 : 2;
        while (existing.size() < requiredTail) {
            existing.add(Component.empty());
        }

        final int base = existing.size() - requiredTail;
        existing.set(base, TextUtil.component(storedItemLine()));
        existing.set(base + 1, TextUtil.component(storedAmountLine()));
        if (this.supportsCustomMaxAmount) {
            existing.set(base + 2, TextUtil.component(customLimitLine()));
        }
        itemMeta.lore(existing);
    }

    private @NotNull String storedItemLine() {
        String itemName = Lang.getString("messages.normal-operation.quantum_cache.empty");
        if (getItemStack() != null) {
            itemName = DisplayNameUtils.getDisplayName(getItemStack());
        }
        return String.format(Lang.getString("messages.normal-operation.quantum_cache.stored_item"), itemName);
    }

    private @NotNull String storedAmountLine() {
        return String.format(
            Lang.getString("messages.normal-operation.quantum_cache.stored_amount"), getAmountLong());
    }

    private @NotNull String customLimitLine() {
        return String.format(
            Lang.getString("messages.normal-operation.quantum_cache.custom_max_limit"), getLimitLong());
    }

    private static long repairLegacyNegative(long value) {
        if (value < -2_000_000_000L) {
            return value == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(value);
        }
        return Math.max(0L, value);
    }

    private static long clampAmount(long value, long limit) {
        return Math.max(0L, Math.min(value, Math.max(1L, limit)));
    }
}

package io.Yomicer.magicExpansion.utils;

import com.jeff_media.morepersistentdatatypes.DataType;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.Yomicer.magicExpansion.MagicExpansion;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.utils.SlimefunUtils;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import io.Yomicer.magicExpansion.utils.compat.ItemStackHelper;
import io.github.thebusybiscuit.slimefun4.core.attributes.EnergyNetComponent;
import io.github.thebusybiscuit.slimefun4.core.networks.energy.EnergyNetComponentType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataHolder;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;

/**
 * 网络量子存储统一封装类。
 * <p>
 * 整合 Networks / NetworksExpansion 插件中与量子存储相关的全部代码：
 * NamespacedKey、PDC 读写、量子存储数据类型、QuantumCache，
 * 并提供带"最大值保护 / 数据溢出保护"的存入方法，以及生态缸输出格剩余容量计算。
 */
public final class NetworkStorage {

    /** NetworksExpansion 量子存储方块类名（反射使用，避免硬依赖） */
    private static final String QUANTUM_STORAGE_BLOCK_CLASS =
            "io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage";

    private NetworkStorage() {
    }

    // ==================== NamespacedKeys（兼容 官方 / 中文 / 新版 三种 key） ====================

    public static final String NETWORKS_ID = "networks"; // Official version / Chinese localized version
    public static final String NETWORKS_CHANGED_ID = "networks-changed"; // Xinzi version

    public static final NamespacedKey ITEM = newKey("item");
    public static final NamespacedKey ITEM2 = customNewKey(NETWORKS_ID, "item");
    public static final NamespacedKey ITEM3 = customNewKey(NETWORKS_CHANGED_ID, "item");

    public static final NamespacedKey AMOUNT = newKey("amount");
    public static final NamespacedKey AMOUNT2 = customNewKey(NETWORKS_ID, "amount");
    public static final NamespacedKey AMOUNT3 = customNewKey(NETWORKS_CHANGED_ID, "amount");

    public static final NamespacedKey MAX_AMOUNT = newKey("max_amount");
    public static final NamespacedKey MAX_AMOUNT2 = customNewKey(NETWORKS_ID, "max_amount");
    public static final NamespacedKey MAX_AMOUNT3 = customNewKey(NETWORKS_CHANGED_ID, "max_amount");

    public static final NamespacedKey VOID = newKey("void");
    public static final NamespacedKey VOID2 = customNewKey(NETWORKS_ID, "void");
    public static final NamespacedKey VOID3 = customNewKey(NETWORKS_CHANGED_ID, "void");

    public static final NamespacedKey SUPPORTS_CUSTOM_MAX_AMOUNT = newKey("supports_custom_max_amount");

    public static final NamespacedKey QUANTUM_STORAGE_INSTANCE = newKey("quantum_storage");
    public static final NamespacedKey QUANTUM_STORAGE_INSTANCE2 = customNewKey(NETWORKS_ID, "quantum_storage");
    public static final NamespacedKey QUANTUM_STORAGE_INSTANCE3 = customNewKey(NETWORKS_CHANGED_ID, "quantum_storage");

    public static NamespacedKey newKey(@NotNull String key) {
        return new NamespacedKey("networks", key);
    }

    public static NamespacedKey customNewKey(@NotNull String namespace, @NotNull String key) {
        return new NamespacedKey(namespace, key);
    }

    // ==================== PDC 读写工具（原 DataTypeMethods） ====================

    @Nullable
    public static <T, Z> Z getCustom(@NotNull PersistentDataHolder holder, @NotNull NamespacedKey key, @NotNull PersistentDataType<T, Z> type) {
        return holder.getPersistentDataContainer().get(key, type);
    }

    @NotNull
    public static <T, Z> Optional<Z> getOptionalCustom(@NotNull PersistentDataHolder holder, @NotNull NamespacedKey key, @NotNull PersistentDataType<T, Z> type) {
        return Optional.ofNullable(getCustom(holder, key, type));
    }

    public static <T, Z> @NotNull Z getCustom(@NotNull PersistentDataHolder holder, @NotNull NamespacedKey key, @NotNull PersistentDataType<T, Z> type, @NotNull Z defaultVal) {
        return holder.getPersistentDataContainer().getOrDefault(key, type, defaultVal);
    }

    public static <T, Z> boolean hasCustom(@NotNull PersistentDataHolder holder, @NotNull NamespacedKey key, @NotNull PersistentDataType<T, Z> type) {
        return holder.getPersistentDataContainer().has(key, type);
    }

    public static <T, Z> void setCustom(@NotNull PersistentDataHolder holder, @NotNull NamespacedKey key, @NotNull PersistentDataType<T, Z> type, @NotNull Z obj) {
        holder.getPersistentDataContainer().set(key, type, obj);
    }

    public static <T, Z> void removeCustom(@NotNull PersistentDataHolder holder, @NotNull NamespacedKey key) {
        holder.getPersistentDataContainer().remove(key);
    }

    // ==================== 量子存储 PDC 数据类型（原 PersistentQuantumStorageType） ====================

    public static final PersistentDataType<PersistentDataContainer, QuantumCache> QUANTUM_STORAGE_TYPE =
            new PersistentDataType<>() {
                @Override
                public @NotNull Class<PersistentDataContainer> getPrimitiveType() {
                    return PersistentDataContainer.class;
                }

                @Override
                public @NotNull Class<QuantumCache> getComplexType() {
                    return QuantumCache.class;
                }

                @Override
                public @NotNull PersistentDataContainer toPrimitive(@NotNull QuantumCache complex, @NotNull PersistentDataAdapterContext context) {
                    final PersistentDataContainer container = context.newPersistentDataContainer();

                    if (complex.getItemStack() != null) {
                        container.set(ITEM, DataType.ITEM_STACK, complex.getItemStack());
                    }
                    container.set(AMOUNT, DataType.LONG, complex.getAmountLong());
                    container.set(MAX_AMOUNT, DataType.LONG, complex.getLimitLong());
                    container.set(VOID, DataType.BOOLEAN, complex.isVoidExcess());
                    container.set(SUPPORTS_CUSTOM_MAX_AMOUNT, DataType.BOOLEAN, complex.supportsCustomMaxAmount());
                    return container;
                }

                @Override
                public @NotNull QuantumCache fromPrimitive(@NotNull PersistentDataContainer primitive, @NotNull PersistentDataAdapterContext context) {
                    ItemStack item = primitive.get(ITEM, DataType.ITEM_STACK);
                    if (item == null) {
                        item = primitive.get(ITEM2, DataType.ITEM_STACK);
                    }
                    if (item == null) {
                        item = primitive.get(ITEM3, DataType.ITEM_STACK);
                    }

                    long amount = readAmount(primitive);
                    long limit = readLimit(primitive);
                    boolean voidExcess = readVoidExcess(primitive);
                    boolean supportsCustomMaxAmount =
                            primitive.getOrDefault(SUPPORTS_CUSTOM_MAX_AMOUNT, DataType.BOOLEAN, false);

                    return new QuantumCache(item, amount, limit, voidExcess, supportsCustomMaxAmount);
                }
            };

    private static long readAmount(@NotNull PersistentDataContainer primitive) {
        Long amount;
        try {
            amount = primitive.get(AMOUNT, DataType.LONG);
            if (amount == null) {
                amount = primitive.get(AMOUNT2, DataType.LONG);
            }
            if (amount == null) {
                amount = primitive.getOrDefault(AMOUNT3, DataType.LONG, 0L);
            }
        } catch (Throwable ignored) {
            Integer amountI;
            amountI = primitive.get(AMOUNT, DataType.INTEGER);
            if (amountI == null) {
                amountI = primitive.get(AMOUNT2, DataType.INTEGER);
            }
            if (amountI == null) {
                amountI = primitive.getOrDefault(AMOUNT3, DataType.INTEGER, 0);
            }
            amount = amountI.longValue();
        }
        return amount;
    }

    private static long readLimit(@NotNull PersistentDataContainer primitive) {
        Long limit;
        try {
            limit = primitive.get(MAX_AMOUNT, DataType.LONG);
            if (limit == null) {
                limit = primitive.get(MAX_AMOUNT2, DataType.LONG);
            }
            if (limit == null) {
                limit = primitive.getOrDefault(MAX_AMOUNT3, DataType.LONG, 64L);
            }
        } catch (Throwable ignored) {
            Integer limitI;
            limitI = primitive.get(MAX_AMOUNT, DataType.INTEGER);
            if (limitI == null) {
                limitI = primitive.get(MAX_AMOUNT2, DataType.INTEGER);
            }
            if (limitI == null) {
                limitI = primitive.getOrDefault(MAX_AMOUNT3, DataType.INTEGER, 64);
            }
            limit = limitI.longValue();
        }
        return limit;
    }

    private static boolean readVoidExcess(@NotNull PersistentDataContainer primitive) {
        Boolean voidExcess = primitive.get(VOID, DataType.BOOLEAN);
        if (voidExcess == null) {
            voidExcess = primitive.get(VOID2, DataType.BOOLEAN);
        }
        if (voidExcess == null) {
            voidExcess = primitive.getOrDefault(VOID3, DataType.BOOLEAN, false);
        }
        return voidExcess;
    }

    // ==================== ItemStack 缓存（原 ItemStackCache） ====================

    public static class ItemStackCache {

        private @Nullable ItemStack itemStack;
        private @Nullable ItemMeta itemMeta = null;
        private boolean metaCached = false;

        public ItemStackCache(@Nullable ItemStack itemStack) {
            this.itemStack = itemStack;
        }

        @Nullable
        public ItemStack getItemStack() {
            return this.itemStack;
        }

        public void setItemStack(ItemStack itemStack) {
            this.itemStack = itemStack;
            this.metaCached = false;
            this.itemMeta = null;
        }

        @Nullable
        public ItemMeta getItemMeta() {
            if (this.itemMeta == null && !this.metaCached) {
                this.itemMeta = itemStack == null ? null : itemStack.hasItemMeta() ? itemStack.getItemMeta() : null;
                this.metaCached = true;
            }
            return this.itemMeta;
        }

        @Nullable
        public Material getItemType() {
            return this.itemStack == null ? null : this.itemStack.getType();
        }
    }

    // ==================== 量子缓存（原 QuantumCache） ====================

    public static class QuantumCache extends ItemStackCache {

        @Nullable
        private final ItemMeta storedItemMeta;

        private final boolean supportsCustomMaxAmount;

        private long limit;

        private long amount;

        private boolean voidExcess;

        public QuantumCache(
                @Nullable ItemStack storedItem,
                long amount,
                long limit,
                boolean voidExcess,
                boolean supportsCustomMaxAmount) {
            super(storedItem);
            this.storedItemMeta = storedItem == null ? null : storedItem.getItemMeta();
            this.amount = amount;
            this.limit = limit;
            this.voidExcess = voidExcess;
            this.supportsCustomMaxAmount = supportsCustomMaxAmount;
        }

        public int getLimit() {
            return limit > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) limit;
        }

        public long getLimitLong() {
            return limit;
        }

        public void setLimit(long limit) {
            this.limit = limit;
        }

        public long getAmount() {
            return amount;
        }

        public long getAmountLong() {
            return amount;
        }

        public int getAmountInt() {
            return amount > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) amount;
        }

        public boolean isVoidExcess() {
            return voidExcess;
        }

        public void setVoidExcess(boolean voidExcess) {
            this.voidExcess = voidExcess;
        }

        @Nullable
        public ItemMeta getStoredItemMeta() {
            return storedItemMeta;
        }

        public void setAmount(int amount) {
            if (amount < -2_000_000_000) {
                this.amount = -amount; // just for data fix in some case, normally nothing will reach -2B
            } else {
                this.amount = amount;
            }
        }

        public void setAmount(long amount) {
            if (amount < -2_000_000_000) {
                this.amount = -amount; // just for data fix in some case, normally nothing will reach -2B
            } else {
                this.amount = amount;
            }
        }

        public boolean supportsCustomMaxAmount() {
            return supportsCustomMaxAmount;
        }

        public int increaseAmount(int amount) {
            if (amount <= 0) {
                return 0;
            }

            long free = this.limit > this.amount ? this.limit - this.amount : 0L;
            long accepted = Math.min((long) amount, free);
            this.amount += accepted;
            long excess = (long) amount - accepted;

            if (excess > 0L && !this.voidExcess) {
                return (int) Math.min(Integer.MAX_VALUE, excess);
            }
            return 0;
        }

        // long 版本：支持超过 int 上限的批量存入（供以太生态阵列等大数量场景使用）
        // 返回本次因超过容量上限而未能写入的数量（voidExcess=true 时返回 0，表示全部吃掉）
        public long increaseAmount(long amount) {
            if (amount <= 0L) {
                return 0L;
            }

            long free = this.limit > this.amount ? this.limit - this.amount : 0L;
            long accepted = Math.min(amount, free);
            this.amount += accepted;
            long excess = amount - accepted;
            return excess > 0L && !this.voidExcess ? excess : 0L;
        }

        public void reduceAmount(int amount) {
            this.amount = this.amount - amount;
        }

        @Nullable
        public ItemStack withdrawItem(int amount) {
            if (this.getItemStack() == null) {
                return null;
            }
            final ItemStack clone = this.getItemStack().clone();
            clone.setAmount((int) Math.min(this.amount, amount));
            reduceAmount(clone.getAmount());
            return clone;
        }

        @Nullable
        public ItemStack withdrawItem() {
            if (this.getItemStack() == null) {
                return null;
            }
            return withdrawItem(this.getItemStack().getMaxStackSize());
        }

        public void addMetaLore(@NotNull ItemMeta itemMeta) {
            List<String> old = itemMeta.getLore();
            final List<String> lore = old != null ? new ArrayList<>(old) : new ArrayList<>();
            String itemName = "Empty";
            if (getItemStack() != null) {
                itemName = ItemStackHelper.getDisplayName(this.getItemStack());
            }
            lore.add("");
            lore.add(String.format("§eItem: %s", itemName));
            lore.add(String.format("§eAmount: §f%s", this.getAmount()));
            if (this.supportsCustomMaxAmount) {
                lore.add(String.format("§eCurrent capacity limit: §c%s", this.getLimit()));
            }

            itemMeta.setLore(lore);
        }

        public void updateMetaLore(@NotNull ItemMeta itemMeta) {
            List<String> lore = itemMeta.hasLore() ? itemMeta.getLore() : new ArrayList<>();
            if (lore == null) {
                lore = new ArrayList<>();
            }
            String itemName = "Empty";
            if (getItemStack() != null) {
                itemName = ItemStackHelper.getDisplayName(this.getItemStack());
            }
            final int loreIndexModifier = this.supportsCustomMaxAmount ? 1 : 0;
            lore.set(lore.size() - 2 - loreIndexModifier, String.format("§eItem: %s", itemName));
            lore.set(lore.size() - 1 - loreIndexModifier, String.format("§eAmount: §f%s", this.getAmount()));
            if (this.supportsCustomMaxAmount) {
                lore.set(lore.size() - loreIndexModifier, String.format("§eCurrent capacity limit: §c%s", this.getLimit()));
            }

            itemMeta.setLore(lore);
        }
    }

    // ==================== 高层 API（生态缸等机器调用） ====================

    private static @Nullable NamespacedKey findStorageKey(@Nullable ItemMeta meta) {
        if (meta == null) {
            return null;
        }
        if (hasCustom(meta, QUANTUM_STORAGE_INSTANCE, QUANTUM_STORAGE_TYPE)) {
            return QUANTUM_STORAGE_INSTANCE;
        }
        if (hasCustom(meta, QUANTUM_STORAGE_INSTANCE2, QUANTUM_STORAGE_TYPE)) {
            return QUANTUM_STORAGE_INSTANCE2;
        }
        if (hasCustom(meta, QUANTUM_STORAGE_INSTANCE3, QUANTUM_STORAGE_TYPE)) {
            return QUANTUM_STORAGE_INSTANCE3;
        }
        return null;
    }

    /**
     * 从物品的 ItemMeta 中读取网络量子存储缓存（兼容三种 key 变体）。
     *
     * @param meta 物品元数据
     * @return 量子缓存；不存在时返回 null
     */
    @Nullable
    public static QuantumCache getQuantumCache(@NotNull ItemMeta meta) {
        NamespacedKey key = findStorageKey(meta);
        return key == null ? null : getCustom(meta, key, QUANTUM_STORAGE_TYPE);
    }

    /**
     * 判断物品是否为"已绑定物品类型"的网络量子存储物品。
     *
     * @param item 槽位中的物品
     * @return true 表示已连接量子存储（可接收指定物品）
     */
    public static boolean isQuantumStorageItem(@Nullable ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        try {
            QuantumCache cache = getQuantumCache(item.getItemMeta());
            return cache != null && cache.getItemStack() != null && !cache.getItemStack().getType().isAir();
        } catch (IllegalArgumentException invalidData) {
            // Historical or corrupt typed data must not abort the machine ticker.
            // The caller can use local output without rewriting the storage item.
            return false;
        }
    }

    /**
     * 判断方块是否为 NetworksExpansion 的量子存储方块（NetworkQuantumStorage）。
     *
     * @param sfItem 目标方块对应的 SlimefunItem
     * @return true 表示是量子存储方块
     */
    public static boolean isQuantumStorageBlock(@Nullable SlimefunItem sfItem) {
        return sfItem != null && QUANTUM_STORAGE_BLOCK_CLASS.equals(sfItem.getClass().getName());
    }

    /**
     * 虚空之触绑定到量子存储方块时，把产物直接存入该方块的量子缓存。
     * <p>
     * 通过反射调用 NetworksExpansion 的 getCaches / tryInputItem / syncBlock，
     * 最大值与溢出保护由插件自身的 QuantumCache 处理（容量封顶、可配 voidExcess）。
     *
     * @param location 量子存储方块坐标
     * @param output   本次产出的物品
     * @return 未能存入的剩余数量；0 表示全部存入成功
     */
    public static long storeToQuantumStorageBlock(@NotNull Location location, @NotNull ItemStack output) {
        return depositBlock(location, output, output.getAmount(), false);
    }

    /** Store a long quantity into a reflected Networks quantum-storage block. */
    public static long storeToQuantumStorageBlock(@NotNull Location location, @NotNull ItemStack prototype, long outputAmount) {
        return depositBlock(location, prototype, outputAmount, false);
    }

    /** Exact admission; an uncertain outcome is never a clean rejection. */
    public static boolean storeToQuantumStorageBlockExact(
            @NotNull Location location, @NotNull ItemStack prototype, long outputAmount) {
        return outputAmount > 0L && depositBlock(location, prototype, outputAmount, true) == 0L;
    }

    public static final class UncertainBlockDeposit extends IllegalStateException {
        private UncertainBlockDeposit(Location location, QuantumDepositReceipt.Uncertain failure) {
            super("Quantum Storage at " + location + ": " + failure.getMessage(), failure);
        }
    }

    /** Check ownership before any remote cache lookup. Never load a bound chunk. */
    public static boolean canAccess(Location location) {
        return location.getWorld() != null && Bukkit.isOwnedByCurrentRegion(location)
                && location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    private static final String OUTPUT_HOLD_KEY = "magic_quantum_output_hold_v1";
    private static volatile QuantumHoldJournal holds;

    public static synchronized void startQuantumHolds(MagicExpansion plugin) {
        if (holds != null) holds.close();
        holds = new QuantumHoldJournal(plugin.getDataFolder().toPath().resolve("quantum-holds"), plugin.getLogger());
    }

    public static synchronized void stopQuantumHolds() {
        if (holds != null) holds.close();
    }

    private static QuantumHoldJournal.Source key(Location source) {
        return new QuantumHoldJournal.Source(source.getWorld().getUID(),
                source.getBlockX(), source.getBlockY(), source.getBlockZ());
    }

    private static boolean suspended(Location source) {
        var journal = holds;
        return journal == null || journal.pausedAll() || (journal.hasHolds() && journal.contains(key(source)));
    }

    /** A fault stops this source rather than replaying an unconfirmed production cycle. */
    public static boolean isQuantumOutputHeld(Location source) {
        if (suspended(source)) return true;
        SlimefunBlockData data = StorageCacheUtils.getBlock(source);
        return data != null && data.getData(OUTPUT_HOLD_KEY) != null;
    }

    public static void holdQuantumOutput(Location source, UncertainBlockDeposit failure) {
        hold(source, StorageCacheUtils.getBlock(source), failure.getMessage(), failure);
    }

    private static void hold(Location source, SlimefunBlockData owner, String detail, Throwable failure) {
        // Record the stop independently before asking the possibly failing block store for another write.
        if (!holds.pause(key(source), detail)) return;
        MagicExpansion.getInstance().getLogger().log(Level.SEVERE,
                "Quantum production held for manual reconciliation at " + source
                        + " (" + detail + "). Output and automatic retries are suspended.", failure);
        try {
            SlimefunBlockData data = StorageCacheUtils.getBlock(source);
            if (data != null && data == owner && data.isDataLoaded() && !data.isPendingRemove()
                    && data.getData(OUTPUT_HOLD_KEY) == null) {
                data.setData(OUTPUT_HOLD_KEY, detail);
                if (!detail.equals(data.getData(OUTPUT_HOLD_KEY))) {
                    throw new IllegalStateException("Source marker readback failed");
                }
            } else if (data != owner || data == null || data.isPendingRemove() || !data.isDataLoaded()) {
                throw new IllegalStateException("Original source unavailable");
            }
        } catch (RuntimeException | LinkageError markerFailure) {
            MagicExpansion.getInstance().getLogger().log(Level.SEVERE,
                    "Could not record Quantum output hold in source block data at " + source, markerFailure);
        }
    }

    /**
     * A non-negative result is the only quantity eligible for local output.
     * A negative result stops this cycle, including any local fallback.
     */
    public static long produceQuantum(BlockMenu menu, EnergyNetComponent machine, int cost,
                                      Location target, ItemStack template, long offered, boolean exact) {
        Location source = menu.getLocation();
        if (offered <= 0 || cost <= 0 || !canAccess(source) || !canAccess(target)) return -1;
        SlimefunBlockData owner = StorageCacheUtils.getBlock(source);
        if (owner == null || !ownsSource(source, owner, menu, machine)
                || machine.getEnergyComponentType() != EnergyNetComponentType.CONSUMER
                || machine.getCapacityLong() <= 0) return -1;
        long before = machine.getChargeLong(source, owner);
        if (before < cost) return -1;

        // Never nest the source monitor around a foreign cache operation.
        long remainder;
        try {
            remainder = depositBlock(target, template, offered, exact);
        } catch (UncertainBlockDeposit failure) {
            hold(source, owner, failure.getMessage() + ", energyBefore=" + before + ", cost=" + cost, failure);
            return -1;
        }
        try {
            synchronized (owner) {
                if (!ownsSource(source, owner, menu, machine) || machine.getChargeLong(source, owner) != before) {
                    throw new IllegalStateException("Source changed during Quantum production");
                }
                if (remainder == offered) return remainder;
                // These three consumers use the core's plain long field, without capacitor visuals.
                // removeCharge logs and absorbs a rejected submission *after* the field can change.
                // Preserve the exception so that cache readback alone cannot authorize local output.
                owner.setData("energy-charge", Long.toString(before - cost));
                if (!ownsSource(source, owner, menu, machine) || machine.getChargeLong(source, owner) != before - cost
                        || !Long.toString(before - cost).equals(owner.getData("energy-charge"))) {
                    throw new IllegalStateException("Quantum energy debit could not be verified");
                }
                return remainder;
            }
        } catch (RuntimeException | LinkageError failure) {
            hold(source, owner, "target=" + target + ", offered=" + offered + ", remaining=" + remainder
                    + ", energyBefore=" + before + ", cost=" + cost, failure);
            return -1;
        }
    }

    private static boolean ownsSource(Location source, SlimefunBlockData owner, BlockMenu menu,
                                      EnergyNetComponent machine) {
        return owner.isDataLoaded() && !owner.isPendingRemove() && owner.getBlockMenu() == menu
                && StorageCacheUtils.getBlock(source) == owner && SlimefunItem.getById(owner.getSfId()) == machine
                && !suspended(source) && owner.getData(OUTPUT_HOLD_KEY) == null;
    }

    // Resolve once per cache class, including the optional historical int-only
    // integration. Do not catch a missing bulk method on every production tick.
    private record Access(Method item, Method amount, Method limit, Method voidMode,
                          Method bulk, Method input, Method sync) {
        static Access resolve(Class<?> cache) throws ReflectiveOperationException {
            Class<?> storage = Class.forName(QUANTUM_STORAGE_BLOCK_CLASS);
            Class<?> type = cache;
            // Use the API's declared parameter for derived cache implementations.
            while (type.getSuperclass() != null && !type.getName().equals(
                    "io.github.sefiraat.networks.network.stackcaches.QuantumCache")) {
                type = type.getSuperclass();
            }
            if (type == Object.class) type = cache;
            Method bulk = null;
            Method input = null;
            try {
                bulk = storage.getMethod("tryInputAmount", Location.class, ItemStack.class,
                        long.class, type, boolean.class);
            } catch (NoSuchMethodException absent) {
                input = storage.getMethod("tryInputItem", Location.class, ItemStack[].class, type);
            }
            return new Access(type.getMethod("getItemStack"), type.getMethod("getAmountLong"),
                    type.getMethod("getLimitLong"), type.getMethod("isVoidExcess"), bulk, input,
                    storage.getMethod("syncBlock", Location.class, type));
        }
    }

    private static final ClassValue<Access> ACCESS = new ClassValue<>() {
        @Override protected Access computeValue(Class<?> type) {
            try {
                return Access.resolve(type);
            } catch (ReflectiveOperationException unavailable) {
                throw new IllegalStateException("Unsupported Quantum Storage API", unavailable);
            }
        }
    };

    private static long depositBlock(Location location, ItemStack prototype, long outputAmount, boolean exact) {
        if (outputAmount <= 0L) return 0L;
        if (prototype.getType().isAir() || !canAccess(location)) return outputAmount;
        try {
            Class<?> cls = Class.forName(QUANTUM_STORAGE_BLOCK_CLASS);
            Map<?, ?> caches = (Map<?, ?>) cls.getMethod("getCaches").invoke(null);
            Object cache = caches.get(location);
            if (cache == null) return outputAmount;

            synchronized (cache) {
                SlimefunBlockData data = StorageCacheUtils.getBlock(location);
                if (caches.get(location) != cache || data == null || !data.isDataLoaded()
                        || data.isPendingRemove() || !cls.isInstance(SlimefunItem.getById(data.getSfId()))) {
                    return outputAmount;
                }
                var access = ACCESS.get(cache.getClass());
                ItemStack stored = (ItemStack) access.item().invoke(cache);
                if (stored == null || stored.getType().isAir()
                        || !SlimefunUtils.isItemSimilar(prototype, stored, true)) return outputAmount;

                // Resolve all API shapes before the first mutation.
                var amountReader = access.amount();
                var limitReader = access.limit();
                var voidReader = access.voidMode();
                long initial = ((Number) amountReader.invoke(cache)).longValue();
                long limit = ((Number) limitReader.invoke(cache)).longValue();
                boolean voidExcess = (boolean) voidReader.invoke(cache);
                var bulk = access.bulk();
                if (bulk != null) {
                    String baseline = data.getData("stored_amount");
                    if (bulk.getReturnType() != long.class) return outputAmount;
                    class Bulk implements QuantumDepositReceipt.BulkPort, QuantumDepositReceipt.InterruptedWrite {
                        private void requireCurrent() throws ReflectiveOperationException {
                            if (caches.get(location) != cache || StorageCacheUtils.getBlock(location) != data
                                    || !data.isDataLoaded() || data.isPendingRemove()
                                    || ((Number) limitReader.invoke(cache)).longValue() != limit
                                    || (boolean) voidReader.invoke(cache) != voidExcess) {
                                throw new IllegalStateException("Storage changed during bulk insertion");
                            }
                        }

                        @Override public long insert(long offered) throws ReflectiveOperationException {
                            requireCurrent();
                            try {
                                return (long) bulk.invoke(null, location, prototype.clone(), offered, cache, exact);
                            } catch (InvocationTargetException interrupted) {
                                if (!(interrupted.getCause() instanceof RuntimeException)) throw interrupted;
                                try {
                                    return QuantumDepositReceipt.reconcile(offered, initial, limit, voidExcess,
                                            exact, baseline, this);
                                } catch (ReflectiveOperationException | RuntimeException | LinkageError unresolved) {
                                    interrupted.addSuppressed(unresolved);
                                    throw interrupted;
                                }
                            }
                        }

                        @Override public long currentAmount() throws ReflectiveOperationException {
                            if (!Thread.holdsLock(cache) || access.item().invoke(cache) != stored
                                    || !SlimefunUtils.isItemSimilar(prototype, stored, true)) {
                                throw new IllegalStateException("Quantum template changed");
                            }
                            return amount();
                        }

                        @Override public String storedAmount() {
                            return data.getData("stored_amount");
                        }

                        @Override public void syncExisting() throws ReflectiveOperationException {
                            requireCurrent();
                            access.sync().invoke(null, location, cache);
                            requireCurrent();
                            if (!Boolean.toString(voidExcess).equals(data.getData("void_excess"))) {
                                throw new IllegalStateException("Quantum void setting changed");
                            }
                        }

                        @Override public long amount() throws ReflectiveOperationException {
                            requireCurrent();
                            return ((Number) amountReader.invoke(cache)).longValue();
                        }

                        @Override public void verifySync() throws ReflectiveOperationException {
                            if (!Long.toString(amount()).equals(data.getData("stored_amount"))) {
                                throw new IllegalStateException("Quantum bulk sync receipt disagrees with live cache");
                            }
                        }
                    }
                    try {
                        return QuantumDepositReceipt.depositBulk(outputAmount, initial, limit, voidExcess, exact, new Bulk());
                    } catch (QuantumDepositReceipt.Uncertain uncertain) {
                        throw new UncertainBlockDeposit(location, uncertain);
                    }
                }

                var inputMethod = access.input();
                var syncMethod = access.sync();
                QuantumDepositReceipt.Port port = new QuantumDepositReceipt.Port() {
                    private void requireCurrent() throws ReflectiveOperationException {
                        if (caches.get(location) != cache || StorageCacheUtils.getBlock(location) != data
                                || !data.isDataLoaded() || data.isPendingRemove()
                                || ((Number) limitReader.invoke(cache)).longValue() != limit
                                || (boolean) voidReader.invoke(cache) != voidExcess) {
                            throw new IllegalStateException("Storage changed during insertion");
                        }
                    }

                    @Override public int insert(int batch) throws ReflectiveOperationException {
                        requireCurrent();
                        ItemStack[] input = {prototype.clone()};
                        input[0].setAmount(batch);
                        inputMethod.invoke(null, location, input, cache);
                        ItemStack leftover = input[0];
                        return leftover == null ? 0 : leftover.getAmount();
                    }

                    @Override public long amount() throws ReflectiveOperationException {
                        requireCurrent();
                        return ((Number) amountReader.invoke(cache)).longValue();
                    }

                    @Override public void sync() throws ReflectiveOperationException {
                        requireCurrent();
                        // Networks 1.0.70 already syncs in tryInputItem.
                        if (Long.toString(amount()).equals(data.getData("stored_amount"))) return;
                        syncMethod.invoke(null, location, cache);
                        long observed = amount();
                        // The maintained Networks implementation syncs this cache
                        // key. Equality is only a cache-level receipt, not DB durability.
                        if (!Long.toString(observed).equals(data.getData("stored_amount"))) {
                            throw new IllegalStateException("Quantum Storage sync receipt disagrees with live cache");
                        }
                    }
                };

                try {
                    return QuantumDepositReceipt.deposit(outputAmount, initial, limit, voidExcess, exact, port);
                } catch (QuantumDepositReceipt.Uncertain uncertain) {
                    throw new UncertainBlockDeposit(location, uncertain);
                }
            }
        } catch (UncertainBlockDeposit uncertain) {
            throw uncertain;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            // Only preflight failures reach here; mutation failures have a separate contract.
            return outputAmount;
        }
    }

    /**
     * 向量子存储物品中存入产物（最大值保护 / 数据溢出保护）。
     * <p>
     * 只写入"剩余空间"以内且不超过 int 上限的数量，不会超出容量，也不会发生数值溢出；
     * 写入成功后会同步更新物品 Lore 并写回 ItemMeta。
     *
     * @param storageItem 量子存储物品（调用方需要把写入后的物品放回槽位）
     * @param output      本次产出的物品
     * @return 未能存入的剩余数量；0 表示全部存入成功
     */
    public static long store(@NotNull ItemStack storageItem, @NotNull ItemStack output) {
        return store(storageItem, output, output.getAmount());
    }

    /**
     * 向量子存储物品中存入产物，以"物品模板 + long 数量"的方式批量存入，
     * 突破 ItemStack 单次 int 上限（1.20.5+ 大数量构造校验）。
     * <p>
     * 与 {@link #store(ItemStack, ItemStack)} 相比，本方法不依赖 ItemStack#getAmount()（int 上限），
     * 而是把总数量以 long 传入，支持超过 21 亿的批量产出（以太生态阵列场景）；
     * 内部仍做容量封顶与溢出保护，写入后同步刷新物品 Lore。
     *
     * @param storageItem 量子存储物品（调用方需要把写入后的物品放回槽位）
     * @param prototype   物品模板（数量随意，仅用于比对物品类型）
     * @param outputAmount 本次待存的总数量（long，可超过 int 上限）
     * @return 未能存入的剩余数量；0 表示全部存入成功
     */
    public static long store(@NotNull ItemStack storageItem, @NotNull ItemStack prototype, long outputAmount) {
        if (outputAmount <= 0L) {
            return 0L;
        }
        return depositPortable(storageItem, prototype, outputAmount, false);
    }

    /**
     * Store a complete long-sized production batch into a quantum-storage item,
     * or leave the item unchanged when the full batch cannot fit.
     */
    public static boolean storeExact(
            @NotNull ItemStack storageItem, @NotNull ItemStack prototype, long outputAmount) {
        return outputAmount > 0L && depositPortable(storageItem, prototype, outputAmount, true) == 0L;
    }

    /** Only report accepted output after detached metadata is committed to the stack. */
    private static long depositPortable(ItemStack storageItem, ItemStack prototype, long outputAmount, boolean exact) {
        if (storageItem.getAmount() != 1 || !storageItem.hasItemMeta()) {
            return outputAmount;
        }

        // ItemMeta is detached from the live stack. Preserve the original compound
        // and its unknown fields rather than serializing a reduced QuantumCache.
        ItemMeta meta = storageItem.getItemMeta();
        PersistentDataContainer holder = meta.getPersistentDataContainer();
        boolean primary = holder.has(QUANTUM_STORAGE_INSTANCE);
        boolean alternate = holder.has(QUANTUM_STORAGE_INSTANCE3);
        if (primary == alternate) {
            return outputAmount;
        }
        NamespacedKey key = primary ? QUANTUM_STORAGE_INSTANCE : QUANTUM_STORAGE_INSTANCE3;
        if (!holder.has(key, PersistentDataType.TAG_CONTAINER)) {
            return outputAmount;
        }
        final PersistentDataContainer raw;
        final QuantumCache cache;
        try {
            raw = holder.get(key, PersistentDataType.TAG_CONTAINER);
            cache = getCustom(meta, key, QUANTUM_STORAGE_TYPE);
        } catch (IllegalArgumentException invalidData) {
            return outputAmount;
        }
        if (raw == null || cache == null
                || cache.getItemStack() == null
                || !SlimefunUtils.isItemSimilar(prototype, cache.getItemStack(), true)) {
            return outputAmount;
        }

        synchronized (cache) {
            long before = cache.getAmountLong();
            long leftover = exact
                    ? (PortableQuantumAmount.apply(raw, cache, outputAmount) ? 0L : outputAmount)
                    : PortableQuantumAmount.applyPartial(raw, cache, outputAmount);
            // A full void-enabled exact deposit accepts the batch without a write.
            if (cache.getAmountLong() == before) {
                return leftover;
            }
            holder.set(key, PersistentDataType.TAG_CONTAINER, raw);
            refreshLore(meta, cache);
            return storageItem.setItemMeta(meta) ? leftover : outputAmount;
        }
    }

    /**
     * 计算输出槽位还能放入多少个物品（方案A：只统计空槽，每个空槽 = 64 个产出位）。
     * <p>
     * 该限制只在"未连接外部存储"时生效；连接量子存储/魔法存储终端时不做此限制。
     *
     * @param menu        机器菜单
     * @param outputSlots 输出槽位
     * @param output      本次产出的物品（方案A下不参与计算，保留参数仅为兼容调用方）
     * @return 还能容纳的数量（含整数溢出保护）
     */
    public static int calculateFitAmount(@NotNull BlockMenu menu, int[] outputSlots, @NotNull ItemStack output) {
        int emptySlots = 0;
        for (int slot : outputSlots) {
            ItemStack item = menu.getItemInSlot(slot);
            if (item == null || item.getType().isAir()) {
                emptySlots++;
            }
        }
        // 整数溢出保护（48 槽最多 3072，实际不会触发）
        return emptySlots > Integer.MAX_VALUE / 64 ? Integer.MAX_VALUE : emptySlots * 64;
    }

    public static void refreshLore(@NotNull ItemMeta meta, @NotNull QuantumCache cache) {
        try {
            cache.updateMetaLore(meta);
        } catch (Throwable t) {
            List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
            if (lore == null) {
                lore = new ArrayList<>();
            }
            int suffix = cache.supportsCustomMaxAmount() ? 3 : 2;
            while (suffix-- > 0 && !lore.isEmpty()) {
                lore.remove(lore.size() - 1);
            }
            meta.setLore(lore);
            cache.addMetaLore(meta);
        }
    }
}

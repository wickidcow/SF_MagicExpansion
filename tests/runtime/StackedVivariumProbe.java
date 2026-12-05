package audit;

import static io.Yomicer.magicExpansion.utils.itemUtils.newItem.idDecorator;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.BlockDataController;
import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import io.Yomicer.magicExpansion.MagicExpansion;
import io.Yomicer.magicExpansion.items.generators.FishOutputMachine;
import io.Yomicer.magicExpansion.items.generators.FishOutputMachineStack;
import io.Yomicer.magicExpansion.items.misc.CargoCoreMore;
import io.Yomicer.magicExpansion.items.misc.CargoFragment;
import io.Yomicer.magicExpansion.items.misc.fish.FishKeys;
import io.Yomicer.magicExpansion.items.tools.VoidTouch;
import io.Yomicer.magicExpansion.utils.SameItemJudge;
import io.Yomicer.magicExpansion.utils.NetworkStorage;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.attributes.EnergyNetComponent;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.SlimefunItems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.java.JavaPlugin;

/** Real-server conservation test for the large-output stacked vivarium path. */
public final class StackedVivariumProbe extends JavaPlugin {
    private static final long EXPECTED_BATCH = 1_374_252_095_126_592L;
    private final FixtureChunkTickets tickets = new FixtureChunkTickets(this);

    @Override
    public void onEnable() {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                runProbe();
                tickets.assertEmpty();
                getLogger().info("FIXTURE_TICKETS_RELEASED");
                publish("STACKED_VIVARIUM_PASS\n"
                        + "batch=" + EXPECTED_BATCH + "\n"
                        + "small_destination=unchanged\n"
                        + "unlimited_destination=exact\n"
                        + "portable_ticker=exact_and_energy_conserved\n"
                        + "portable_serialized_roundtrip=metadata_preserved\n"
                        + "normal_vivarium_split_output=single_energy_charge\n"
                        + "normal_vivarium_local_receipt=partial_and_zero\n"
                        + "normal_vivarium_malformed_storage=unchanged_local_fallback\n"
                        + "normal_vivarium_cargo=bounded_cache_receipt_and_local_fallback\n"
                        + "live_network_quantum=partial_exact_void_and_source_hold\n");
            } catch (Throwable error) {
                getLogger().log(Level.SEVERE, "STACKED_VIVARIUM_FATAL", error);
                publish("STACKED_VIVARIUM_FAIL\nfatal=" + error + "\n");
            }
            requestShutdown();
        }, 60L);
    }

    @Override
    public void onDisable() {
        tickets.close();
    }

    private void runProbe() {
        SlimefunItem stackItem = SlimefunItem.getById(idDecorator("FISH_VIVARIUM_STACK"));
        SlimefunItem targetItem = SlimefunItem.getById(idDecorator("CARGO_TERMINAL_RENEW"));
        SlimefunItem fragmentItem = SlimefunItem.getById(idDecorator("CARGO_FRAGMENT"));
        SlimefunItem voidTouchItem = SlimefunItem.getById(idDecorator("VOID_TOUCH"));
        SlimefunItem normalVivarium = SlimefunItem.getById(idDecorator("FISH_VIVARIUM"));

        check(stackItem instanceof FishOutputMachineStack, "Missing stacked vivarium registration");
        check(targetItem instanceof CargoCoreMore, "Missing rebuilt Magic Storage registration");
        check(fragmentItem instanceof CargoFragment, "Missing Aether Cargo Chest registration");
        check(voidTouchItem instanceof VoidTouch, "Missing Void Touch registration");
        check(normalVivarium != null, "Missing normal vivarium registration");
        check(stackItem.getBlockTicker() != null, "Stacked vivarium has no ticker");

        Location stackLocation = new Location(Bukkit.getWorlds().getFirst(), 17_000, 80, 17_000);
        Location targetLocation = new Location(Bukkit.getWorlds().getFirst(), 17_010, 80, 17_000);
        Fixture stack = createFixture(stackItem, stackLocation);
        Fixture target = createFixture(targetItem, targetLocation);

        try {
            ItemStack outputTemplate = ItemStack.deserialize(SlimefunItems.COPPER_DUST.serialize());
            outputTemplate.setAmount(1);
            target.data().setData("item_type_0", SameItemJudge.itemToBase64(outputTemplate));
            target.data().setData("item_count_0", "90");
            target.data().setData("item_max_0", "100");

            ItemStack fragment = fragmentItem.getItem().clone();
            fragment.setAmount(1);
            var fragmentMeta = fragment.getItemMeta();
            fragmentMeta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "cargo_item_json"),
                    PersistentDataType.STRING,
                    SameItemJudge.itemToBase64(ItemStack.deserialize(normalVivarium.getItem().serialize())));
            fragmentMeta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "cargo_amount"),
                    PersistentDataType.INTEGER,
                    Integer.MAX_VALUE);
            fragment.setItemMeta(fragmentMeta);
            stack.menu().replaceExistingItem(0, fragment);

            ItemStack fish = new ItemStack(Material.COD);
            var fishMeta = fish.getItemMeta();
            fishMeta.getPersistentDataContainer().set(
                    FishKeys.FISH_TYPE, PersistentDataType.STRING, "CopperDustFish");
            fishMeta.getPersistentDataContainer().set(
                    FishKeys.FISH_WEIGHT, PersistentDataType.DOUBLE, 64.0D);
            fishMeta.getPersistentDataContainer().set(
                    FishKeys.FISH_WEIGHT_RARITY, PersistentDataType.STRING, "MAX_WEIGHT_FISH");
            fish.setItemMeta(fishMeta);
            stack.menu().replaceExistingItem(49, fish);

            ItemStack touch = voidTouchItem.getItem().clone();
            touch.setAmount(1);
            var touchMeta = touch.getItemMeta();
            touchMeta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "touch_x"),
                    PersistentDataType.INTEGER, targetLocation.getBlockX());
            touchMeta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "touch_y"),
                    PersistentDataType.INTEGER, targetLocation.getBlockY());
            touchMeta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "touch_z"),
                    PersistentDataType.INTEGER, targetLocation.getBlockZ());
            touchMeta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "touch_world"),
                    PersistentDataType.STRING, targetLocation.getWorld().getName());
            touch.setItemMeta(touchMeta);
            stack.menu().replaceExistingItem(50, touch);

            EnergyNetComponent energy = (EnergyNetComponent) stackItem;
            long initialCharge = 100_000L;
            energy.setCharge(stackLocation, initialCharge, stack.data());

            check(io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem.getByItem(
                    SameItemJudge.itemFromBase64(fragmentMeta.getPersistentDataContainer().get(
                            new NamespacedKey(MagicExpansion.getInstance(), "cargo_item_json"),
                            PersistentDataType.STRING))) instanceof io.Yomicer.magicExpansion.items.generators.FishOutputMachine,
                    "Fragment fixture did not decode into a registered normal vivarium");
            check(com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils.getSlimefunItem(targetLocation) == targetItem,
                    "Bound storage fixture is not visible to the native block cache");
            check(io.Yomicer.magicExpansion.items.generators.FishOutputMachine.FISH_OUTPUT_MAP.containsKey("CopperDustFish"),
                    "Fixture fish is missing from the actual output map");

            // Capacity 100 with 90 already stored cannot accept the huge batch.
            stackItem.getBlockTicker().tick(stack.block(), stackItem, stack.data());
            check("90".equals(target.data().getData("item_count_0")),
                    "Small Cargo Core destination partially accepted stacked-vivarium output");
            check(energy.getChargeLong(stackLocation, stack.data()) == initialCharge,
                    "Failed exact deposit consumed energy");

            // The exact path must refuse invalid, full and pending-removal
            // destinations before it changes either the count or machine energy.
            String originalType = target.data().getData("item_type_0");
            byte[] originalBinding = stack.menu().getItemInSlot(50).serializeAsBytes();
            byte[] originalFish = stack.menu().getItemInSlot(49).serializeAsBytes();
            byte[] originalFragment = stack.menu().getItemInSlot(0).serializeAsBytes();
            String[][] rejected = {
                    {"0", "-1"},
                    {"-5", "-1"},
                    {"invalid", "-1"},
                    {"90", "invalid"},
                    {"90", "-2"},
                    {"90", "80"},
                    {Long.toString(Long.MAX_VALUE - EXPECTED_BATCH + 1L), "-1"},
                    {"90", Long.toString(90L + EXPECTED_BATCH - 1L)}
            };
            for (String[] test : rejected) {
                target.data().setData("item_count_0", test[0]);
                target.data().setData("item_max_0", test[1]);
                stackItem.getBlockTicker().tick(stack.block(), stackItem, stack.data());
                check(test[0].equals(target.data().getData("item_count_0")), "Rejected exact Cargo balance changed");
                check(test[1].equals(target.data().getData("item_max_0")), "Rejected exact Cargo limit changed");
                check(originalType.equals(target.data().getData("item_type_0")), "Rejected exact Cargo type changed");
                check(energy.getChargeLong(stackLocation, stack.data()) == initialCharge, "Rejected exact Cargo consumed energy");
            }
            target.data().setData("item_count_0", "90");
            target.data().setData("item_max_0", "-1");
            target.data().setPendingRemove(true);
            try {
                stackItem.getBlockTicker().tick(stack.block(), stackItem, stack.data());
                check("90".equals(target.data().getData("item_count_0")), "Pending removal accepted exact Cargo output");
                check(energy.getChargeLong(stackLocation, stack.data()) == initialCharge, "Pending exact Cargo consumed energy");
                // Direct native data check: a caller's earlier lookup may be stale.
                try {
                    var exact = FishOutputMachine.class.getDeclaredMethod(
                            "storeItemToExistingSlotCachedLongExact",
                            SlimefunBlockData.class, ItemStack.class, long.class);
                    exact.setAccessible(true);
                    check(!(boolean) exact.invoke(null, target.data(), outputTemplate, EXPECTED_BATCH),
                            "Direct exact admission accepted pending-removal data");
                    check("90".equals(target.data().getData("item_count_0")), "Direct pending Cargo changed balance");
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Could not verify exact Cargo admission", failure);
                }
            } finally {
                target.data().setPendingRemove(false);
            }
            check(Arrays.equals(originalBinding, stack.menu().getItemInSlot(50).serializeAsBytes()), "Exact Cargo binding changed");
            check(Arrays.equals(originalFish, stack.menu().getItemInSlot(49).serializeAsBytes()), "Exact Cargo fish changed");
            check(Arrays.equals(originalFragment, stack.menu().getItemInSlot(0).serializeAsBytes()), "Exact Cargo fragment changed");

            // Unlimited storage must receive the complete long batch in one transaction.
            target.data().setData("item_max_0", "-1");
            stackItem.getBlockTicker().tick(stack.block(), stackItem, stack.data());

            long stored = Long.parseLong(target.data().getData("item_count_0"));
            check(stored == 90L + EXPECTED_BATCH,
                    "Unlimited Cargo Core stored " + stored + " instead of " + (90L + EXPECTED_BATCH)
                            + "; charge=" + energy.getChargeLong(stackLocation, stack.data()));
            check(stored > Integer.MAX_VALUE,
                    "Stacked vivarium output was truncated to the legacy int range");
            check(energy.getChargeLong(stackLocation, stack.data())
                            == initialCharge - FishOutputMachineStack.ENERGY_CONSUMPTION,
                    "Successful exact deposit did not consume exactly one machine energy cost");

            verifyPortable(stackItem, stack, energy, stackLocation, outputTemplate, initialCharge);
            if (Boolean.parseBoolean(System.getenv("MAGIC_AUDIT_NETWORKS_BULK"))) {
                verifyStackedNetworkBulk(stackItem, stack, stackLocation, outputTemplate, touch, energy, initialCharge);
            }
            verifyOrdinaryVivarium(normalVivarium, stackLocation.clone().add(2, 0, 0), outputTemplate, fish,
                    target, touch);
        } finally {
            cleanup(stackLocation);
            cleanup(targetLocation);
        }
    }

    /** The paired candidate must receive the actual registered stacked ticker's huge batch. */
    @SuppressWarnings("unchecked")
    private void verifyStackedNetworkBulk(SlimefunItem machine, Fixture source, Location location,
                                         ItemStack template, ItemStack originalTouch,
                                         EnergyNetComponent energy, long initialCharge) {
        SlimefunItem quantum = Slimefun.getRegistry().getAllSlimefunItems().stream()
                .filter(NetworkStorage::isQuantumStorageBlock)
                .sorted(java.util.Comparator.comparing(SlimefunItem::getId))
                .findFirst().orElseThrow();
        Location destination = location.clone().add(4, 0, 0);
        Fixture target = createFixture(quantum, destination);
        Map<Location, Object> caches = null;
        Object cache = null;
        try {
            Class<?> type = quantum.getClass();
            caches = (Map<Location, Object>) type.getMethod("getCaches").invoke(null);
            quantum.getBlockTicker().tick(target.block(), quantum, target.data());
            cache = caches.get(destination);
            check(cache != null, "Paired Quantum cache missing");
            check(type.getMethod("tryInputAmount", Location.class, ItemStack.class, long.class,
                    cache.getClass(), boolean.class).getReturnType() == long.class, "Paired bulk API missing");
            type.getMethod("setItem", BlockMenu.class, ItemStack.class, long.class)
                    .invoke(null, target.menu(), template.clone(), 90L);
            var amount = cache.getClass().getMethod("getAmountLong");
            var limit = cache.getClass().getMethod("setLimit", long.class);
            var voidMode = cache.getClass().getMethod("setVoidExcess", boolean.class);
            var storedItem = cache.getClass().getMethod("getItemStack");
            limit.invoke(cache, 100L);
            voidMode.invoke(cache, false);

            ItemStack touch = originalTouch.clone();
            var meta = touch.getItemMeta();
            meta.getPersistentDataContainer().set(new NamespacedKey(MagicExpansion.getInstance(), "touch_x"),
                    PersistentDataType.INTEGER, destination.getBlockX());
            meta.getPersistentDataContainer().set(new NamespacedKey(MagicExpansion.getInstance(), "touch_y"),
                    PersistentDataType.INTEGER, destination.getBlockY());
            meta.getPersistentDataContainer().set(new NamespacedKey(MagicExpansion.getInstance(), "touch_z"),
                    PersistentDataType.INTEGER, destination.getBlockZ());
            check(touch.setItemMeta(meta), "Could not bind paired storage");
            source.menu().replaceExistingItem(50, touch);
            byte[] binding = source.menu().getItemInSlot(50).serializeAsBytes();
            byte[] fish = source.menu().getItemInSlot(49).serializeAsBytes();
            byte[] fragment = source.menu().getItemInSlot(0).serializeAsBytes();
            byte[] storedBytes = ((ItemStack) storedItem.invoke(cache)).serializeAsBytes();
            energy.setCharge(location, initialCharge, source.data());
            machine.getBlockTicker().tick(source.block(), machine, source.data());
            check(((Number) amount.invoke(cache)).longValue() == 90L, "Undersized paired storage changed");
            check(energy.getChargeLong(location, source.data()) == initialCharge, "Rejected bulk charged energy");

            limit.invoke(cache, 90L + EXPECTED_BATCH);
            machine.getBlockTicker().tick(source.block(), machine, source.data());
            check(((Number) amount.invoke(cache)).longValue() == 90L + EXPECTED_BATCH,
                    "Actual stacked Quantum bulk production was truncated or refused");
            check(Long.toString(90L + EXPECTED_BATCH).equals(target.data().getData("stored_amount")),
                    "Actual stacked Quantum bulk receipt missing");
            check(energy.getChargeLong(location, source.data()) ==
                    initialCharge - FishOutputMachineStack.ENERGY_CONSUMPTION, "Bulk production energy mismatch");

            voidMode.invoke(cache, true);
            energy.setCharge(location, initialCharge, source.data());
            machine.getBlockTicker().tick(source.block(), machine, source.data());
            check(((Number) amount.invoke(cache)).longValue() == 90L + EXPECTED_BATCH,
                    "Configured full void bulk changed count");
            check(energy.getChargeLong(location, source.data()) ==
                    initialCharge - FishOutputMachineStack.ENERGY_CONSUMPTION, "Void bulk energy mismatch");
            check(Arrays.equals(binding, source.menu().getItemInSlot(50).serializeAsBytes()), "Bulk binding changed");
            check(Arrays.equals(fish, source.menu().getItemInSlot(49).serializeAsBytes()), "Bulk fish changed");
            check(Arrays.equals(fragment, source.menu().getItemInSlot(0).serializeAsBytes()), "Bulk fragment changed");
            check(Arrays.equals(storedBytes, ((ItemStack) storedItem.invoke(cache)).serializeAsBytes()), "Bulk template changed");
            getLogger().info("LIVE_STACKED_NETWORKS_BULK_PASS");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Paired Quantum fixture failed", failure);
        } finally {
            if (caches != null && cache != null) caches.remove(destination, cache);
            cleanup(destination);
        }
    }

    private static final NamespacedKey EXTRA = new NamespacedKey("historical", "extra_field");
    private static final NamespacedKey OUTER = new NamespacedKey("historical", "outer_field");

    private static ItemStack portable(ItemStack template, long limit, boolean legacyInt, boolean voidExcess) {
        ItemStack item = new ItemStack(Material.BARREL);
        var meta = item.getItemMeta();
        var holder = meta.getPersistentDataContainer();
        var cache = new NetworkStorage.QuantumCache(template.clone(), 10L, limit, voidExcess, false);
        var raw = NetworkStorage.QUANTUM_STORAGE_TYPE.toPrimitive(cache, holder.getAdapterContext());
        raw.remove(NetworkStorage.AMOUNT);
        if (legacyInt) {
            raw.set(NetworkStorage.AMOUNT3, PersistentDataType.INTEGER, 10);
        } else {
            raw.set(NetworkStorage.AMOUNT3, PersistentDataType.LONG, 10L);
        }
        raw.set(EXTRA, PersistentDataType.STRING, "keep nested historical metadata");
        holder.set(OUTER, PersistentDataType.STRING, "keep outer historical metadata");
        holder.set(NetworkStorage.QUANTUM_STORAGE_INSTANCE3, PersistentDataType.TAG_CONTAINER, raw);
        meta.setLore(List.of("Historical prefix", "", "Item", "Amount"));
        check(item.setItemMeta(meta), "Could not construct portable fixture");
        return item;
    }

    private static PersistentDataContainer rawPortable(ItemStack item) {
        var holder = item.getItemMeta().getPersistentDataContainer();
        check("keep outer historical metadata".equals(holder.get(OUTER, PersistentDataType.STRING)),
                "Outer metadata changed");
        check(!holder.has(NetworkStorage.QUANTUM_STORAGE_INSTANCE), "Storage namespace rewritten");
        var raw = holder.get(NetworkStorage.QUANTUM_STORAGE_INSTANCE3, PersistentDataType.TAG_CONTAINER);
        check(raw != null, "Alternate storage compound missing");
        check("keep nested historical metadata".equals(raw.get(EXTRA, PersistentDataType.STRING)),
                "Unknown nested storage metadata lost");
        check(!raw.has(NetworkStorage.AMOUNT), "Amount namespace rewritten");
        return raw;
    }

    private static void verifyPortable(SlimefunItem machine, Fixture stack, EnergyNetComponent energy,
                                       Location location, ItemStack template, long initialCharge) {
        // Exercise the real registered ticker, not only the detached helper.
        ItemStack small = portable(template, 100L, false, false);
        stack.menu().replaceExistingItem(50, small);
        energy.setCharge(location, initialCharge, stack.data());
        byte[] before = stack.menu().getItemInSlot(50).serializeAsBytes();
        machine.getBlockTicker().tick(stack.block(), machine, stack.data());
        check(Arrays.equals(before, stack.menu().getItemInSlot(50).serializeAsBytes()),
                "Rejected portable batch changed the physical slot bytes");
        check(energy.getChargeLong(location, stack.data()) == initialCharge,
                "Rejected portable batch consumed energy");

        ItemStack wide = portable(template, Long.MAX_VALUE, false, false);
        stack.menu().replaceExistingItem(50, wide);
        machine.getBlockTicker().tick(stack.block(), machine, stack.data());
        ItemStack actual = stack.menu().getItemInSlot(50);
        check(actual != null && actual.getAmount() == 1, "Portable stack identity/amount changed");
        long expected = 10L + EXPECTED_BATCH;
        var raw = rawPortable(actual);
        check(Long.valueOf(expected).equals(raw.get(NetworkStorage.AMOUNT3, PersistentDataType.LONG)),
                "Portable ticker did not deposit the complete long batch");
        check(Long.valueOf(Long.MAX_VALUE).equals(raw.get(NetworkStorage.MAX_AMOUNT, PersistentDataType.LONG)),
                "Portable capacity changed");
        check(energy.getChargeLong(location, stack.data()) == initialCharge - FishOutputMachineStack.ENERGY_CONSUMPTION,
                "Portable ticker did not consume exactly one energy cost");

        // Native item serialization roundtrip, not a world restart.
        ItemStack restored = ItemStack.deserializeBytes(actual.serializeAsBytes());
        check(Long.valueOf(expected).equals(rawPortable(restored).get(NetworkStorage.AMOUNT3, PersistentDataType.LONG)),
                "Portable count/type lost across native item serialization");
        check(NetworkStorage.storeExact(restored, template, 1L), "Restored portable item cannot receive a deposit");
        check(Long.valueOf(expected + 1L).equals(rawPortable(restored).get(NetworkStorage.AMOUNT3, PersistentDataType.LONG)),
                "Restored portable item deposit incorrect");

        ItemStack legacy = portable(template, Long.MAX_VALUE, true, false);
        check(NetworkStorage.storeExact(legacy, template, 1L), "Historical integer deposit rejected");
        check(Integer.valueOf(11).equals(rawPortable(legacy).get(NetworkStorage.AMOUNT3, PersistentDataType.INTEGER)),
                "Historical integer type or value changed");
        before = legacy.serializeAsBytes();
        check(!NetworkStorage.storeExact(legacy, template, Long.MAX_VALUE - 11L),
                "Historical integer overflow admitted");
        check(Arrays.equals(before, legacy.serializeAsBytes()), "Integer overflow rejection changed bytes");

        ItemStack voided = portable(template, 10L, false, true);
        before = voided.serializeAsBytes();
        check(NetworkStorage.storeExact(voided, template, Long.MAX_VALUE), "Configured full void refused");
        check(Arrays.equals(before, voided.serializeAsBytes()), "Full void changed bytes");

        ItemStack stacked = portable(template, Long.MAX_VALUE, false, false);
        stacked.setAmount(2);
        before = stacked.serializeAsBytes();
        check(!NetworkStorage.storeExact(stacked, template, 1L), "Stacked portable item admitted");
        check(Arrays.equals(before, stacked.serializeAsBytes()), "Rejected stacked item changed bytes");

        // The partial APIs used by ordinary vivariums must conserve leftovers
        // and must not rebuild the original portable compound.
        ItemStack partial = portable(template, 25L, false, true);
        check(NetworkStorage.store(partial, template, 20L) == 5L,
                "Partial long deposit did not return the exact excess");
        check(Long.valueOf(25L).equals(rawPortable(partial).get(NetworkStorage.AMOUNT3, PersistentDataType.LONG)),
                "Partial deposit lost the original amount alias or stored count");
        before = partial.serializeAsBytes();
        ItemStack offered = template.clone();
        offered.setAmount(3);
        check(NetworkStorage.store(partial, offered) == 3L, "Full partial store voided excess");
        check(Arrays.equals(before, partial.serializeAsBytes()), "Full partial store changed bytes");
        check(offered.getAmount() == 3, "Partial store mutated its input");
        ItemStack partialLegacy = portable(template, Long.MAX_VALUE, true, false);
        before = partialLegacy.serializeAsBytes();
        check(NetworkStorage.store(partialLegacy, template, Long.MAX_VALUE) == Long.MAX_VALUE,
                "Unrepresentable partial integer deposit was admitted");
        check(Arrays.equals(before, partialLegacy.serializeAsBytes()), "Partial integer refusal changed bytes");
        check(NetworkStorage.store(partialLegacy, offered) == 0L, "Representable partial integer deposit rejected");
        check(Integer.valueOf(13).equals(rawPortable(partialLegacy).get(NetworkStorage.AMOUNT3, PersistentDataType.INTEGER)),
                "Partial integer deposit changed historical type or quantity");
        before = stacked.serializeAsBytes();
        check(NetworkStorage.store(stacked, offered) == 3L, "Partial store admitted stacked destination");
        check(Arrays.equals(before, stacked.serializeAsBytes()), "Partial stack refusal changed bytes");
    }

    private void verifyOrdinaryVivarium(SlimefunItem machine, Location location, ItemStack template, ItemStack sourceFish,
                                         Fixture target, ItemStack touch) {
        check(machine instanceof FishOutputMachine, "Normal vivarium registration changed");
        check(machine.getBlockTicker() != null, "Normal vivarium ticker missing");
        Fixture fixture = createFixture(machine, location);
        try {
            EnergyNetComponent energy = (EnergyNetComponent) machine;
            long initial = 100_000L;
            ItemStack fish = sourceFish.clone();
            var meta = fish.getItemMeta();
            meta.getPersistentDataContainer().set(FishKeys.FISH_WEIGHT, PersistentDataType.DOUBLE, 20.0D);
            meta.getPersistentDataContainer().set(FishKeys.FISH_WEIGHT_RARITY, PersistentDataType.STRING, "COMMON_FISH");
            fish.setItemMeta(meta);
            fixture.menu().replaceExistingItem(49, fish);
            byte[] originalFish = fixture.menu().getItemInSlot(49).serializeAsBytes();

            // Ten already stored, five free, twenty produced: five external and
            // fifteen local must be one production cycle, not two energy debits.
            fixture.menu().replaceExistingItem(50, portable(template, 15L, false, false));
            energy.setCharge(location, initial, fixture.data());
            machine.getBlockTicker().tick(fixture.block(), machine, fixture.data());
            check(Long.valueOf(15L).equals(rawPortable(fixture.menu().getItemInSlot(50))
                    .get(NetworkStorage.AMOUNT3, PersistentDataType.LONG)), "Split external count incorrect");
            check(ordinaryOutput(fixture.menu(), template) == 15, "Split local output incorrect");
            check(energy.getChargeLong(location, fixture.data()) == initial - FishOutputMachine.ENERGY_CONSUMPTION,
                    "Split output charged energy more than once");

            // Full portable: no external mutation, all output local, one debit.
            resetOrdinaryOutput(fixture.menu(), false);
            byte[] full = fixture.menu().getItemInSlot(50).serializeAsBytes();
            energy.setCharge(location, initial, fixture.data());
            machine.getBlockTicker().tick(fixture.block(), machine, fixture.data());
            check(Arrays.equals(full, fixture.menu().getItemInSlot(50).serializeAsBytes()), "Full portable changed");
            check(ordinaryOutput(fixture.menu(), template) == 20, "Local-only production incorrect");
            check(energy.getChargeLong(location, fixture.data()) == initial - FishOutputMachine.ENERGY_CONSUMPTION,
                    "Local-only production energy incorrect");

            // Fully external: no local output, one debit.
            resetOrdinaryOutput(fixture.menu(), false);
            fixture.menu().replaceExistingItem(50, portable(template, 100L, false, false));
            energy.setCharge(location, initial, fixture.data());
            machine.getBlockTicker().tick(fixture.block(), machine, fixture.data());
            check(Long.valueOf(30L).equals(rawPortable(fixture.menu().getItemInSlot(50))
                    .get(NetworkStorage.AMOUNT3, PersistentDataType.LONG)), "Full external production incorrect");
            check(ordinaryOutput(fixture.menu(), template) == 0, "External output duplicated locally");
            check(energy.getChargeLong(location, fixture.data()) == initial - FishOutputMachine.ENERGY_CONSUMPTION,
                    "Full external production energy incorrect");

            // Full portable and blocked local slots: no production or debit.
            resetOrdinaryOutput(fixture.menu(), true);
            fixture.menu().replaceExistingItem(50, portable(template, 10L, false, false));
            full = fixture.menu().getItemInSlot(50).serializeAsBytes();
            energy.setCharge(location, initial, fixture.data());
            machine.getBlockTicker().tick(fixture.block(), machine, fixture.data());
            check(Arrays.equals(full, fixture.menu().getItemInSlot(50).serializeAsBytes()), "Blocked portable changed");
            check(ordinaryOutput(fixture.menu(), template) == 0, "Blocked machine produced output");
            check(energy.getChargeLong(location, fixture.data()) == initial, "Blocked production consumed energy");
            // A malformed nested amount must not abort the registered ticker or
            // mutate the storage item; the normal local destination remains usable.
            resetOrdinaryOutput(fixture.menu(), false);
            ItemStack malformed = portable(template, 100L, false, false);
            var malformedMeta = malformed.getItemMeta();
            var malformedHolder = malformedMeta.getPersistentDataContainer();
            var malformedRaw = malformedHolder.get(NetworkStorage.QUANTUM_STORAGE_INSTANCE3, PersistentDataType.TAG_CONTAINER);
            malformedRaw.set(NetworkStorage.AMOUNT3, PersistentDataType.STRING, "not a count");
            malformedHolder.set(NetworkStorage.QUANTUM_STORAGE_INSTANCE3, PersistentDataType.TAG_CONTAINER, malformedRaw);
            check(malformed.setItemMeta(malformedMeta), "Could not construct malformed storage fixture");
            fixture.menu().replaceExistingItem(50, malformed);
            byte[] malformedBefore = fixture.menu().getItemInSlot(50).serializeAsBytes();
            check(!NetworkStorage.isQuantumStorageItem(malformed), "Malformed storage admitted");
            energy.setCharge(location, initial, fixture.data());
            machine.getBlockTicker().tick(fixture.block(), machine, fixture.data());
            check(Arrays.equals(malformedBefore, fixture.menu().getItemInSlot(50).serializeAsBytes()),
                    "Malformed storage bytes changed");
            check(ordinaryOutput(fixture.menu(), template) == 20, "Malformed storage prevented local output");
            check(energy.getChargeLong(location, fixture.data()) == initial - FishOutputMachine.ENERGY_CONSUMPTION,
                    "Malformed storage fallback energy incorrect");

            // Registered ordinary ticker against the existing Cargo destination:
            // partial, full, unlimited-near-overflow and malformed bounds.
            fixture.menu().replaceExistingItem(50, touch.clone());
            byte[] touchBefore = fixture.menu().getItemInSlot(50).serializeAsBytes();
            String originalType = target.data().getData("item_type_0");
            String[][] cargoCases = {
                    {"90", "100", "100", "10", "false"},
                    {"100", "100", "100", "20", "false"},
                    {"100", "100", "100", "0", "true"},
                    {Long.toString(Long.MAX_VALUE - 3L), "-1", Long.toString(Long.MAX_VALUE), "17", "false"},
                    {"90", "invalid", "90", "20", "false"},
                    {"90", "80", "90", "20", "false"},
                    {"-5", "-1", "-5", "20", "false"},
                    {"0", "-1", "0", "20", "false"},
                    {"invalid", "-1", "invalid", "20", "false"}
            };
            for (String[] cargoCase : cargoCases) {
                target.data().setData("item_count_0", cargoCase[0]);
                target.data().setData("item_max_0", cargoCase[1]);
                resetOrdinaryOutput(fixture.menu(), Boolean.parseBoolean(cargoCase[4]));
                energy.setCharge(location, initial, fixture.data());
                machine.getBlockTicker().tick(fixture.block(), machine, fixture.data());
                check(cargoCase[2].equals(target.data().getData("item_count_0")), "Cargo balance mismatch: " + Arrays.toString(cargoCase));
                check(cargoCase[1].equals(target.data().getData("item_max_0")), "Cargo limit changed");
                check(originalType.equals(target.data().getData("item_type_0")), "Cargo type changed");
                check(ordinaryOutput(fixture.menu(), template) == Integer.parseInt(cargoCase[3]), "Cargo local remainder mismatch");
                long expectedCharge = Boolean.parseBoolean(cargoCase[4]) ? initial : initial - FishOutputMachine.ENERGY_CONSUMPTION;
                check(energy.getChargeLong(location, fixture.data()) == expectedCharge, "Cargo energy receipt mismatch");
            }
            target.data().setData("item_count_0", "90");
            target.data().setData("item_max_0", "100");
            resetOrdinaryOutput(fixture.menu(), false);
            energy.setCharge(location, initial, fixture.data());
            target.data().setPendingRemove(true);
            try {
                machine.getBlockTicker().tick(fixture.block(), machine, fixture.data());
                check("90".equals(target.data().getData("item_count_0")), "Pending removal accepted cargo output");
                check(ordinaryOutput(fixture.menu(), template) == 20, "Pending removal lost local fallback");
                check(energy.getChargeLong(location, fixture.data()) == initial - FishOutputMachine.ENERGY_CONSUMPTION,
                        "Pending removal fallback energy mismatch");
            } finally {
                target.data().setPendingRemove(false);
            }
            check("90".equals(target.data().getData("item_count_0")), "Rejected cargo write replayed after cancellation");
            check(Arrays.equals(touchBefore, fixture.menu().getItemInSlot(50).serializeAsBytes()), "Cargo binding item changed");

            verifyLiveNetworkQuantum(machine, fixture, location, template, touch, energy, initial);

            // Invoke the actual local receipt path against a native BlockMenu:
            // one bucket slot admits fewer than 64, a second attempt admits zero.
            resetOrdinaryOutput(fixture.menu(), true);
            fixture.menu().replaceExistingItem(0, new ItemStack(Material.AIR));
            ItemStack offered = new ItemStack(Material.BUCKET, 64);
            try {
                var insert = FishOutputMachine.class.getDeclaredMethod(
                        "pushLocalOutput", BlockMenu.class, ItemStack.class, int[].class);
                insert.setAccessible(true);
                int accepted = (int) insert.invoke(null, fixture.menu(), offered, ORDINARY_OUTPUT);
                check(accepted == offered.getMaxStackSize(), "Local receipt ignored native bucket capacity");
                check(fixture.menu().getItemInSlot(0).getAmount() == accepted, "Local receipt count differs from inventory");
                check((int) insert.invoke(null, fixture.menu(), offered, ORDINARY_OUTPUT) == 0,
                        "Full local destination reported accepted output");
                check(offered.getAmount() == 64, "Local receipt mutated the offered template");
                for (int slot : ORDINARY_OUTPUT) {
                    if (slot != 0) {
                        ItemStack existing = fixture.menu().getItemInSlot(slot);
                        check(existing.getType() == Material.DIRT && existing.getAmount() == 64,
                                "Local receipt changed unrelated output slot");
                    }
                }
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not exercise local insertion receipt", error);
            }
            check(Arrays.equals(originalFish, fixture.menu().getItemInSlot(49).serializeAsBytes()), "Fish input changed");
        } finally {
            cleanup(location);
        }
    }

    /** Native registered Networks storage, not the detached portable storage decoder. */
    @SuppressWarnings("unchecked")
    private void verifyLiveNetworkQuantum(SlimefunItem machine, Fixture source, Location sourceLocation,
                                          ItemStack template, ItemStack originalTouch,
                                          EnergyNetComponent energy, long initialCharge) {
        SlimefunItem quantum = Slimefun.getRegistry().getAllSlimefunItems().stream()
                .filter(NetworkStorage::isQuantumStorageBlock)
                .sorted(java.util.Comparator.comparing(SlimefunItem::getId))
                .findFirst().orElseThrow(() -> new IllegalStateException("No registered Networks Quantum Storage"));
        Location destination = sourceLocation.clone().add(2, 0, 0);
        Fixture target = createFixture(quantum, destination);
        Map<Location, Object> caches = null;
        Object cache = null;
        try {
            Class<?> type = quantum.getClass();
            caches = (Map<Location, Object>) type.getMethod("getCaches").invoke(null);
            check(quantum.getBlockTicker() != null, "Networks Quantum ticker missing");
            quantum.getBlockTicker().tick(target.block(), quantum, target.data());
            cache = caches.get(destination);
            check(cache != null, "Native Networks cache was not initialized");
            type.getMethod("setItem", BlockMenu.class, ItemStack.class, long.class)
                    .invoke(null, target.menu(), template.clone(), 90L);
            var amount = cache.getClass().getMethod("getAmountLong");
            var limit = cache.getClass().getMethod("setLimit", long.class);
            var voidMode = cache.getClass().getMethod("setVoidExcess", boolean.class);
            limit.invoke(cache, 100L);
            voidMode.invoke(cache, false);
            check(((Number) amount.invoke(cache)).longValue() == 90L, "Native Quantum binding failed");

            ItemStack touch = originalTouch.clone();
            var meta = touch.getItemMeta();
            meta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "touch_x"),
                    PersistentDataType.INTEGER, destination.getBlockX());
            meta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "touch_y"),
                    PersistentDataType.INTEGER, destination.getBlockY());
            meta.getPersistentDataContainer().set(
                    new NamespacedKey(MagicExpansion.getInstance(), "touch_z"),
                    PersistentDataType.INTEGER, destination.getBlockZ());
            check(touch.setItemMeta(meta), "Native Quantum binding metadata rejected");
            source.menu().replaceExistingItem(50, touch);
            byte[] binding = source.menu().getItemInSlot(50).serializeAsBytes();
            resetOrdinaryOutput(source.menu(), false);
            energy.setCharge(sourceLocation, initialCharge, source.data());
            machine.getBlockTicker().tick(source.block(), machine, source.data());
            check(((Number) amount.invoke(cache)).longValue() == 100L, "Native Quantum partial receipt mismatch");
            check("100".equals(target.data().getData("stored_amount")), "Native Quantum sync receipt missing");
            check(ordinaryOutput(source.menu(), template) == 10, "Native Quantum local remainder mismatch");
            check(energy.getChargeLong(sourceLocation, source.data())
                    == initialCharge - FishOutputMachine.ENERGY_CONSUMPTION, "Native Quantum split energy mismatch");

            check(!NetworkStorage.storeToQuantumStorageBlockExact(destination, template, 1L),
                    "Full non-void Quantum accepted exact output");
            check(((Number) amount.invoke(cache)).longValue() == 100L, "Full refusal changed amount");
            long batch = (long) Integer.MAX_VALUE + 5L;
            limit.invoke(cache, 100L + batch);
            check(NetworkStorage.storeToQuantumStorageBlockExact(destination, template, batch),
                    "Native Quantum long exact output failed");
            check(((Number) amount.invoke(cache)).longValue() == 100L + batch, "Native Quantum long receipt truncated");
            check(Long.toString(100L + batch).equals(target.data().getData("stored_amount")),
                    "Native Quantum long sync receipt mismatch");
            voidMode.invoke(cache, true);
            check(NetworkStorage.storeToQuantumStorageBlockExact(destination, template, 20L),
                    "Configured full void Quantum refused output");
            check(((Number) amount.invoke(cache)).longValue() == 100L + batch, "Void mode exceeded capacity");
            check(Arrays.equals(binding, source.menu().getItemInSlot(50).serializeAsBytes()),
                    "Native Quantum binding changed");

            // The additive marker simulates a persisted incident on this disposable
            // source. It must halt the registered ticker before any new generation.
            source.data().setData("magic_quantum_output_hold_v1", "disposable native hold fixture");
            resetOrdinaryOutput(source.menu(), false);
            energy.setCharge(sourceLocation, initialCharge, source.data());
            machine.getBlockTicker().tick(source.block(), machine, source.data());
            check(NetworkStorage.isQuantumOutputHeld(sourceLocation), "Source hold was ignored");
            check(((Number) amount.invoke(cache)).longValue() == 100L + batch, "Held source replayed external output");
            check(ordinaryOutput(source.menu(), template) == 0, "Held source fell back to local output");
            check(energy.getChargeLong(sourceLocation, source.data()) == initialCharge, "Held source consumed energy");
            getLogger().info("LIVE_QUANTUM_RECEIPT_PASS");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Native Networks compatibility fixture failed", failure);
        } finally {
            if (caches != null && cache != null) caches.remove(destination, cache);
            cleanup(destination);
        }
    }

    private static final int[] ORDINARY_OUTPUT = {
            0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,
            18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,35,
            36,37,38,42,43,44,45,46,47,51,52,53
    };

    private static int ordinaryOutput(BlockMenu menu, ItemStack template) {
        int total = 0;
        for (int slot : ORDINARY_OUTPUT) {
            ItemStack item = menu.getItemInSlot(slot);
            if (item != null && item.isSimilar(template)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private static void resetOrdinaryOutput(BlockMenu menu, boolean blocked) {
        for (int slot : ORDINARY_OUTPUT) {
            menu.replaceExistingItem(slot, blocked ? new ItemStack(Material.DIRT, 64) : new ItemStack(Material.AIR));
        }
    }

    private Fixture createFixture(SlimefunItem item, Location location) {
        World world = location.getWorld();
        check(world != null, "Fixture world missing");
        Chunk chunk = tickets.hold(location);

        BlockDataController blocks = Slimefun.getDatabaseManager().getBlockDataController();
        blocks.getChunkData(chunk);
        Block block = location.getBlock();
        Material material = item.getItem().getType();
        check(material.isBlock(), item.getId() + " is not placeable");
        block.setType(material, false);

        SlimefunBlockData data = blocks.createBlock(location, item.getId());
        BlockMenu menu = data.getBlockMenu();
        check(data.isDataLoaded(), item.getId() + " block data did not load");
        check(menu != null, item.getId() + " menu did not initialize");
        Slimefun.getTickerTask().pauseMachineTicker(location);
        return new Fixture(blocks, block, data, menu);
    }

    private void cleanup(Location location) {
        try {
            Slimefun.getTickerTask().resumeMachineTicker(location);
            Slimefun.getDatabaseManager().getBlockDataController().removeBlockData(location);
            location.getBlock().setType(Material.AIR, false);
            tickets.release(location);
        } catch (Throwable error) {
            throw new IllegalStateException("Stacked vivarium fixture cleanup failed at " + location, error);
        }
    }

    private void publish(String text) {
        try {
            Files.writeString(Path.of("stacked-vivarium-result.txt"), text);
        } catch (Exception error) {
            getLogger().log(Level.SEVERE, "Could not save stacked vivarium evidence", error);
        }
    }

    private void requestShutdown() {
        // Finish the current callback and queued chunk listeners before stopping.
        // Paper treats shutdown with a heartbeat older than 1 second as a hard timeout.
        Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 2L);
    }

    private static void check(boolean condition, String explanation) {
        if (!condition) throw new IllegalStateException(explanation);
    }

    private record Fixture(BlockDataController blocks, Block block, SlimefunBlockData data, BlockMenu menu) {}
}

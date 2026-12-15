package audit;

import static io.Yomicer.magicExpansion.utils.itemUtils.newItem.idDecorator;

import com.xzavier0722.mc.plugin.slimefun4.storage.controller.SlimefunBlockData;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.Yomicer.magicExpansion.MagicExpansion;
import io.Yomicer.magicExpansion.items.generators.FishOutputMachine;
import io.Yomicer.magicExpansion.items.generators.FishOutputMachineStack;
import io.Yomicer.magicExpansion.items.misc.fish.FishKeys;
import io.Yomicer.magicExpansion.utils.NetworkStorage;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.slimefun.NetworkSlimefunItems;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.core.attributes.EnergyNetComponent;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.implementation.SlimefunItems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

/** Disposable restart and rejected-write test plugin, never packaged with MagicExpansion. */
public final class QuantumProductionRestartProbe extends JavaPlugin {
    private static final long ENERGY = 100_000;
    private static final String HOLD = "magic_quantum_output_hold_v1";
    private static final Path ROOT = Path.of("quantum-probe");
    private String phase;
    private NetworkQuantumStorage storage;
    private SlimefunItem ordinary;
    private SlimefunItem stacked;
    private Location origin;

    private enum Case {
        CONTROL(10, 30, false, false),
        AFTER_ADD(10, 30, false, false),
        AFTER_SYNC(10, 30, false, false),
        SPLIT(54, 64, false, true),
        BEFORE_ADD(10, 10, true, true),
        RETIRED(10, 10, true, false),
        VOID(64, 64, false, false),
        NO_SPACE(60, 60, false, false),
        PARTIAL_EXACT(10, 29, true, false),
        VOID_LOST_RETURN(60, 64, true, false),
        ENERGY_MOVED(10, 30, true, false),
        FALSE_SUCCESS(10, 10, true, true);

        final long initial, expected;
        final boolean held, normal;
        Case(long initial, long expected, boolean held, boolean normal) {
            this.initial = initial;
            this.expected = expected;
            this.held = held;
            this.normal = normal;
        }
    }

    /** Only the selected cache call fails. Insertion, matching, block sync and the machine ticker are real. */
    public static final class InterruptedCache extends QuantumCache {
        private final Case scenario;
        private final Location destination;
        int calls;

        private InterruptedCache(Case scenario, Location destination, ItemStack item) {
            super(item, scenario.initial, 64L, scenario == Case.VOID_LOST_RETURN, false);
            this.scenario = scenario;
            this.destination = destination;
        }

        @Override
        public synchronized long increaseMatchingAmountLong(ItemStack item, long quantity, boolean exact) {
            check(++calls == 1 && quantity == 20 && exact != scenario.normal, "Repeated or malformed offer");
            if (scenario == Case.PARTIAL_EXACT) {
                // Reproduce the original #63 fault, including the inconsistent partial receipt.
                check(super.increaseMatchingAmountLong(item, quantity - 1, true) == 0, "Partial setup");
                return 1;
            }
            if (scenario == Case.FALSE_SUCCESS) return 0;
            if (scenario == Case.ENERGY_MOVED) {
                long left = super.increaseMatchingAmountLong(item, quantity, exact);
                var source = destination.clone().subtract(1, 0, 0);
                var data = StorageCacheUtils.getBlock(source);
                var machine = (EnergyNetComponent) SlimefunItem.getById(data.getSfId());
                machine.setCharge(source, ENERGY - 1, data);
                return left;
            }
            if (scenario == Case.RETIRED) {
                QuantumCache replacement = new QuantumCache(getItemStack().clone(), 10L, 64L, false, false);
                check(NetworkQuantumStorage.getCaches().replace(destination, this, replacement), "Retire failed");
                super.increaseMatchingAmountLong(item, quantity, exact);
            } else if (scenario != Case.BEFORE_ADD) {
                long remainder = super.increaseMatchingAmountLong(item, quantity, exact);
                check(remainder == (scenario == Case.SPLIT ? 10 : 0), "Unexpected native remainder");
                if (scenario == Case.AFTER_SYNC || scenario == Case.VOID_LOST_RETURN) {
                    NetworkQuantumStorage.syncBlock(destination, this);
                }
            }
            throw new IllegalStateException("Injected Quantum interruption " + scenario);
        }
    }

    @Override public void onEnable() {
        try {
            phase = Files.readString(ROOT.resolve("phase")).trim();
            check(java.util.Set.of("seed", "verify", "baseline", "reject", "reopen").contains(phase), "Unknown phase");
            origin = new Location(Bukkit.getWorlds().getFirst(), 17120, 96, 17120);
            for (Case scenario : Case.values()) {
                Slimefun.getTickerTask().pauseMachineTicker(at(scenario, false));
                Slimefun.getTickerTask().pauseMachineTicker(at(scenario, true));
            }
            Bukkit.getScheduler().runTaskLater(this, this::start, 60L);
        } catch (Throwable error) {
            fail(error);
        }
    }

    private Location at(Case scenario, boolean target) {
        return origin.clone().add((scenario.ordinal() % 8) * 2 + (target ? 1 : 0), 0, scenario.ordinal() / 8 * 2);
    }

    private void start() {
        try {
            storage = NetworkSlimefunItems.NETWORK_QUANTUM_STORAGE_0;
            ordinary = SlimefunItem.getById(idDecorator("FISH_VIVARIUM"));
            stacked = SlimefunItem.getById(idDecorator("FISH_VIVARIUM_STACK"));
            check(ordinary instanceof FishOutputMachine && stacked instanceof FishOutputMachineStack
                    && storage.getMaxAmount() == 64L, "Unexpected registrations");
            check(ordinary.getBlockTicker().isSynchronized() && stacked.getBlockTicker().isSynchronized(),
                    "Machine ticker is not owner-scheduled");
            var chunk = origin.getChunk();
            check(chunk.addPluginChunkTicket(this), "No chunk ticket");
            var controller = Slimefun.getDatabaseManager().getBlockDataController();
            if (phase.equals("seed")) {
                controller.getChunkData(chunk);
                var saves = new ArrayList<CompletableFuture<?>>();
                for (Case scenario : Case.values()) seed(scenario, saves);
                CompletableFuture.allOf(saves.toArray(CompletableFuture[]::new)).whenComplete((ok, error) ->
                        Bukkit.getScheduler().runTask(this, () -> {
                            try {
                                if (error != null) throw new IllegalStateException("Inventory save failed", error);
                                origin.getWorld().save();
                                pass();
                            } catch (Throwable failure) { fail(failure); }
                        }));
            } else {
                controller.getChunkDataAsync(chunk).whenComplete((data, error) ->
                        Bukkit.getScheduler().runTask(this, () -> {
                            if (error != null) fail(error);
                            else awaitLoad();
                        }));
            }
        } catch (Throwable error) {
            fail(error);
        }
    }

    private void awaitLoad() {
        new BukkitRunnable() {
            int attempts;
            @Override public void run() {
                try {
                    check(++attempts < 160, "Stored machine did not load");
                    for (Case scenario : Case.values()) {
                        if (StorageCacheUtils.getMenu(at(scenario, false)) == null
                                || StorageCacheUtils.getMenu(at(scenario, true)) == null) return;
                    }
                    cancel();
                    if (!phase.equals("verify")) {
                        rejectedCharge();
                        pass();
                        return;
                    }
                    for (Case scenario : Case.values()) {
                        var target = at(scenario, true);
                        var data = StorageCacheUtils.getBlock(target);
                        check(storage.getId().equals(data.getSfId()), "Lost storage ID");
                        check(Long.toString(scenario.expected).equals(data.getData("stored_amount")), "Lost amount");
                        // Rehydrate the real production cache from the saved inventory and metadata.
                        if (!NetworkQuantumStorage.getCaches().containsKey(target)) {
                            storage.getBlockTicker().tick(target.getBlock(), storage, data);
                        }
                        check(NetworkQuantumStorage.getCaches().get(target).getClass() == QuantumCache.class,
                                "Test cache survived restart");
                        inspect(scenario);
                    }
                    pass();
                } catch (Throwable error) {
                    cancel();
                    fail(error);
                }
            }
        }.runTaskTimer(this, 1L, 5L);
    }

    // Run only on a copy of the seeded, stopped test world with the pinned #747 controller.
    // Reject the source's queued writes after cache mutation, leaving the target fully writable.
    @SuppressWarnings("unchecked")
    private void rejectedCharge() throws Exception {
        var source = at(Case.CONTROL, false);
        var target = at(Case.CONTROL, true);
        var from = StorageCacheUtils.getBlock(source);
        var to = StorageCacheUtils.getBlock(target);
        if (!NetworkQuantumStorage.getCaches().containsKey(target)) {
            storage.getBlockTicker().tick(target.getBlock(), storage, to);
        }
        var cache = NetworkQuantumStorage.getCaches().get(target);
        var machine = (EnergyNetComponent) stacked;
        boolean reopen = phase.equals("reopen");
        boolean baseline = phase.equals("baseline");
        check(from.getData(HOLD) == null, "Rejected core hold unexpectedly present");
        check(machine.getChargeLong(source, from) == 74000, "Unexpected cold source energy");
        check(cache.getAmountLong() == (reopen ? 50 : 30), "Unexpected cold stock");
        check(NetworkStorage.isQuantumOutputHeld(source) == reopen, "Independent stop mismatch");
        check(!NetworkStorage.isQuantumOutputHeld(at(Case.AFTER_ADD, false)), "Unrelated producer stopped");
        if (!reopen) {
            var controller = Slimefun.getDatabaseManager().getBlockDataController();
            var field = controller.getClass().getDeclaredField("pendingUniversalMigrations");
            field.setAccessible(true);
            var pending = (java.util.Map<String, Object>) field.get(controller);
            Object sentinel = new Object();
            String location = from.getKey();
            check(pending.putIfAbsent(location, sentinel) == null, "Source already pending");
            try {
                stacked.getBlockTicker().tick(source.getBlock(), stacked, from);
            } finally {
                check(pending.remove(location, sentinel), "Test guard changed");
            }
            check((from.getData(HOLD) != null) == !baseline, "Unexpected in-memory hold");
        }
        check(NetworkStorage.isQuantumOutputHeld(source) == !baseline, "Lost source suspension");
        if (!baseline) {
            for (int i = 0; i < 3; i++) stacked.getBlockTicker().tick(source.getBlock(), stacked, from);
        }
        long charge = machine.getChargeLong(source, from);
        check(charge == (reopen ? 74000 : 48000), "Energy was retried or silently adjusted");
        check(cache.getAmountLong() == 50 && "50".equals(to.getData("stored_amount")), "Stock replayed");
        check(countLocal(from.getBlockMenu(), cache.getItemStack()) == 0, "Unexpected local output");
        getLogger().info("REJECTED_DEBIT " + phase + " stock=50 local=0 energy=" + charge
                + " held=" + NetworkStorage.isQuantumOutputHeld(source) + " coreMarker=" + (from.getData(HOLD) != null));
    }

    private SlimefunBlockData create(Location location, SlimefunItem item) {
        var controller = Slimefun.getDatabaseManager().getBlockDataController();
        check(StorageCacheUtils.getBlock(location) == null, "Fixture occupied");
        location.getBlock().setType(item.getItem().getType(), false);
        var data = controller.createBlock(location, item.getId());
        check(data.isDataLoaded() && data.getBlockMenu() != null, "No loaded menu");
        return data;
    }

    private void seed(Case scenario, ArrayList<CompletableFuture<?>> saves) throws Exception {
        Location source = at(scenario, false);
        Location target = at(scenario, true);
        SlimefunItem machine = scenario.normal ? ordinary : stacked;
        var from = create(source, machine);
        var to = create(target, storage);
        var menu = from.getBlockMenu();
        ItemStack template = ItemStack.deserialize(SlimefunItems.COPPER_DUST.serialize());
        template.setAmount(1);
        QuantumCache cache = switch (scenario) {
            case CONTROL, VOID, NO_SPACE -> new QuantumCache(template, scenario.initial, 64L, scenario == Case.VOID, false);
            default -> new InterruptedCache(scenario, target, template);
        };
        NetworkQuantumStorage.getCaches().put(target, cache);
        NetworkQuantumStorage.updateDisplayItem(to.getBlockMenu(), cache);
        NetworkQuantumStorage.syncBlock(target, cache);
        if (!scenario.normal) {
            ItemStack child = ordinary.getItem().clone();
            child.setAmount(1);
            menu.replaceExistingItem(0, child);
        }
        ItemStack fish = new ItemStack(Material.COD);
        var fishMeta = fish.getItemMeta();
        var fields = fishMeta.getPersistentDataContainer();
        fields.set(FishKeys.FISH_TYPE, PersistentDataType.STRING, "CopperDustFish");
        fields.set(FishKeys.FISH_WEIGHT, PersistentDataType.DOUBLE, 20.0D);
        fields.set(FishKeys.FISH_WEIGHT_RARITY, PersistentDataType.STRING, "COMMON_FISH");
        fields.set(new NamespacedKey("historical", "payload"), PersistentDataType.BYTE_ARRAY, new byte[]{-1, 3, 44});
        check(fish.setItemMeta(fishMeta), "Fish metadata");
        menu.replaceExistingItem(49, fish);
        ItemStack touch = SlimefunItem.getById(idDecorator("VOID_TOUCH")).getItem().clone();
        var meta = touch.getItemMeta();
        var keys = meta.getPersistentDataContainer();
        var plugin = MagicExpansion.getInstance();
        keys.set(new NamespacedKey(plugin, "touch_world"), PersistentDataType.STRING, target.getWorld().getName());
        keys.set(new NamespacedKey(plugin, "touch_x"), PersistentDataType.INTEGER, target.getBlockX());
        keys.set(new NamespacedKey(plugin, "touch_y"), PersistentDataType.INTEGER, target.getBlockY());
        keys.set(new NamespacedKey(plugin, "touch_z"), PersistentDataType.INTEGER, target.getBlockZ());
        check(touch.setItemMeta(meta), "Binding metadata");
        menu.replaceExistingItem(50, touch);
        ((EnergyNetComponent) machine).setCharge(source, ENERGY, from);
        Files.write(ROOT.resolve(scenario + ".fish"), menu.getItemInSlot(49).serializeAsBytes());
        Files.write(ROOT.resolve(scenario + ".binding"), menu.getItemInSlot(50).serializeAsBytes());
        Files.write(ROOT.resolve(scenario + ".template"), template.serializeAsBytes());
        machine.getBlockTicker().tick(source.getBlock(), machine, from);
        if (cache instanceof InterruptedCache fault) check(fault.calls == 1, "Expected exactly one fault");
        inspect(scenario);
        menu.markDirty();
        to.getBlockMenu().markDirty();
        var controller = Slimefun.getDatabaseManager().getBlockDataController();
        saves.add(controller.saveBlockInventoryAsync(from));
        saves.add(controller.saveBlockInventoryAsync(to));
    }

    private void inspect(Case scenario) throws Exception {
        var source = at(scenario, false);
        var target = at(scenario, true);
        var from = StorageCacheUtils.getBlock(source);
        var to = StorageCacheUtils.getBlock(target);
        var machine = scenario.normal ? ordinary : stacked;
        check(from.getSfId().equals(machine.getId()), "Source changed");
        var menu = from.getBlockMenu();
        check(NetworkStorage.isQuantumOutputHeld(source) == scenario.held, scenario + " hold mismatch");
        if (scenario.held) {
            String marker = from.getData(HOLD);
            check(marker != null && marker.contains("offered=20"), scenario + " lost incident");
            check(marker.contains("energyBefore=" + ENERGY) && marker.contains("cost="), "Missing energy evidence");
            for (int i = 0; i < 3; i++) machine.getBlockTicker().tick(source.getBlock(), machine, from);
            check(marker.equals(from.getData(HOLD)), "Hold changed");
        }
        QuantumCache cache = NetworkQuantumStorage.getCaches().get(target);
        long charge = ((EnergyNetComponent) machine).getChargeLong(source, from);
        long cost = scenario.normal ? FishOutputMachine.ENERGY_CONSUMPTION : FishOutputMachineStack.ENERGY_CONSUMPTION;
        long expectedEnergy = scenario == Case.ENERGY_MOVED ? ENERGY - 1
                : ENERGY - (scenario.held || scenario == Case.NO_SPACE ? 0 : cost);
        check(charge == expectedEnergy, scenario + " energy " + charge);
        boolean voiding = scenario == Case.VOID || scenario == Case.VOID_LOST_RETURN;
        check(cache.getAmountLong() == scenario.expected && cache.isVoidExcess() == voiding
                && Long.toString(scenario.expected).equals(to.getData("stored_amount")), scenario + " balance");
        checkItem(scenario, "fish", menu.getItemInSlot(49));
        checkItem(scenario, "binding", menu.getItemInSlot(50));
        checkItem(scenario, "template", cache.getItemStack());
        var binding = menu.getItemInSlot(50).getItemMeta().getPersistentDataContainer();
        var plugin = MagicExpansion.getInstance();
        check(target.getWorld().getName().equals(binding.get(new NamespacedKey(plugin, "touch_world"),
                        PersistentDataType.STRING))
                && target.getBlockX() == binding.get(new NamespacedKey(plugin, "touch_x"), PersistentDataType.INTEGER)
                && target.getBlockY() == binding.get(new NamespacedKey(plugin, "touch_y"), PersistentDataType.INTEGER)
                && target.getBlockZ() == binding.get(new NamespacedKey(plugin, "touch_z"), PersistentDataType.INTEGER),
                scenario + " target changed");
        int local = countLocal(menu, cache.getItemStack());
        check(local == (scenario == Case.SPLIT ? 10 : 0), scenario + " local output " + local);
        getLogger().info("QUANTUM_LEDGER " + phase + " " + scenario + " stored=" + scenario.expected
                + " local=" + local + " energy=" + charge + " held=" + scenario.held);
    }

    private void checkItem(Case scenario, String role, ItemStack item) throws Exception {
        String key = scenario + "." + role;
        byte[] bytes = item.serializeAsBytes();
        if (phase.equals("seed")) {
            check(Arrays.equals(Files.readAllBytes(ROOT.resolve(key)), bytes), key + " changed during tick");
        } else {
            // The independent verifier compares every typed NBT field in the two
            // original byte streams, including keys unknown to this plugin.
            Files.write(ROOT.resolve(key + ".reloaded"), bytes, StandardOpenOption.CREATE_NEW);
        }
    }

    private static int countLocal(BlockMenu menu, ItemStack item) {
        int count = 0;
        for (int i = 0; i < 54; i++) {
            ItemStack other = menu.getItemInSlot(i);
            if (other != null && other.isSimilar(item)) count += other.getAmount();
        }
        return count;
    }

    private void pass() throws Exception {
        Files.writeString(ROOT.resolve(phase + ".pass"), "PASS " + phase + " " + ProcessHandle.current().pid(),
                StandardOpenOption.CREATE_NEW);
        Bukkit.shutdown();
    }

    private void fail(Throwable t) {
        getLogger().log(Level.SEVERE, "QUANTUM_PRODUCTION_FAILED " + phase, t);
        Bukkit.shutdown();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

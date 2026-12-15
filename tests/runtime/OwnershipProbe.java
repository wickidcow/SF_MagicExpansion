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

/** Disposable foreign-thread and unloaded-destination test plugin, never packaged with MagicExpansion. */
public final class OwnershipProbe extends JavaPlugin {
    private static final long ENERGY = 100_000;
    private static final String HOLD = "magic_quantum_output_hold_v1";
    private static final Path ROOT = Path.of("quantum-probe");
    private String phase;
    private NetworkQuantumStorage storage;
    private SlimefunItem ordinary;
    private SlimefunItem stacked, simple;
    private Location origin;

    private enum Case {
        STACKED(10, 30), NORMAL(54, 64), SIMPLE(54, 64);

        final long initial, expected;
        Case(long initial, long expected) {
            this.initial = initial;
            this.expected = expected;
        }
    }

    private SlimefunItem producer(Case scenario) {
        return switch (scenario) {
            case STACKED -> stacked;
            case NORMAL -> ordinary;
            case SIMPLE -> simple;
        };
    }

    // A denied destination must never even be used as a map key.
    private static final class NoLookup extends Location {
        NoLookup(Location loc, int offset) {
            super(loc.getWorld(), loc.getX() + offset, loc.getY(), loc.getZ());
        }

        @Override public int hashCode() {
            throw new AssertionError("Destination lookup while access denied");
        }
    }

    @Override public void onEnable() {
        try {
            phase = Files.readString(ROOT.resolve("phase")).trim();
            check(java.util.Set.of("seed", "verify").contains(phase), "Unknown phase");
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
            simple = SlimefunItem.getById(idDecorator("FISH_VIVARIUM_EASY"));
            check(simple instanceof io.Yomicer.magicExpansion.items.generators.FishOutputMachineEasy
                    && simple.getBlockTicker().isSynchronized(), "Unexpected simple vivarium");
            var chunk = origin.getChunk();
            check(chunk.addPluginChunkTicket(this), "No chunk ticket");
            var controller = Slimefun.getDatabaseManager().getBlockDataController();
            if (phase.equals("seed")) {
                controller.getChunkData(chunk);
                var rejected = new ArrayList<CompletableFuture<?>>();
                for (Case scenario : Case.values()) negative(scenario, rejected);
                CompletableFuture.allOf(rejected.toArray(CompletableFuture[]::new)).whenComplete((done, failure) ->
                        Bukkit.getScheduler().runTask(this, () -> {
                            if (failure != null) fail(failure);
                            else positive();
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

    private void positive() {
        try {
            var saves = new ArrayList<CompletableFuture<?>>();
            for (Case scenario : Case.values()) {
                Location source = at(scenario, false);
                Location target = at(scenario, true);
                var from = StorageCacheUtils.getBlock(source);
                var to = StorageCacheUtils.getBlock(target);
                var machine = producer(scenario);
                var cache = NetworkQuantumStorage.getCaches().get(target);
                check(cache.getAmountLong() == scenario.initial
                        && Long.toString(scenario.initial).equals(to.getData("stored_amount")), "Foreign mutation");
                check(((EnergyNetComponent) machine).getChargeLong(source, from) == ENERGY, "Foreign debit");
                check(countLocal(from.getBlockMenu(), cache.getItemStack()) == 0, "Foreign output");
                check(!NetworkStorage.isQuantumOutputHeld(source), "Unexpected hold");
                check(!target.getWorld().isChunkLoaded((target.getBlockX() + 16384) >> 4, target.getBlockZ() >> 4),
                        "Remote chunk loaded");
                getLogger().info("OWNER_REFUSAL_PASS " + scenario + " foreignThread=true unloaded=true");
                machine.getBlockTicker().tick(source.getBlock(), machine, from);
                inspect(scenario);
                from.getBlockMenu().markDirty();
                to.getBlockMenu().markDirty();
                var controller = Slimefun.getDatabaseManager().getBlockDataController();
                saves.add(controller.saveBlockInventoryAsync(from));
                saves.add(controller.saveBlockInventoryAsync(to));
            }
            CompletableFuture.allOf(saves.toArray(CompletableFuture[]::new)).whenComplete((ok, error) ->
                    Bukkit.getScheduler().runTask(this, () -> {
                        try {
                            if (error != null) throw new IllegalStateException("Save failed", error);
                            origin.getWorld().save();
                            pass();
                        } catch (Throwable failure) { fail(failure); }
                    }));
        } catch (Throwable failure) { fail(failure); }
    }

    private SlimefunBlockData create(Location location, SlimefunItem item) {
        var controller = Slimefun.getDatabaseManager().getBlockDataController();
        check(StorageCacheUtils.getBlock(location) == null, "Fixture occupied");
        location.getBlock().setType(item.getItem().getType(), false);
        var data = controller.createBlock(location, item.getId());
        check(data.isDataLoaded() && data.getBlockMenu() != null, "No loaded menu");
        return data;
    }

    private void negative(Case scenario, ArrayList<CompletableFuture<?>> checks) throws Exception {
        Location source = at(scenario, false);
        Location target = at(scenario, true);
        SlimefunItem machine = producer(scenario);
        var from = create(source, machine);
        var to = create(target, storage);
        var menu = from.getBlockMenu();
        ItemStack template = ItemStack.deserialize(SlimefunItems.COPPER_DUST.serialize());
        template.setAmount(1);
        QuantumCache cache = new QuantumCache(template, scenario.initial, 64L, false, false);
        NetworkQuantumStorage.getCaches().put(target, cache);
        NetworkQuantumStorage.updateDisplayItem(to.getBlockMenu(), cache);
        NetworkQuantumStorage.syncBlock(target, cache);
        if (scenario == Case.STACKED) {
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
        check(NetworkStorage.canAccess(source) && NetworkStorage.canAccess(target), "Bad control");
        var remote = new NoLookup(target, 16384);
        check(!target.getWorld().isChunkLoaded(remote.getBlockX() >> 4, remote.getBlockZ() >> 4), "Chunk already loaded");
        deny(remote, machine, menu, template, scenario);
        var block = source.getBlock();
        var ticker = machine.getBlockTicker();
        var guarded = new NoLookup(target, 0);
        var item = template.clone();
        checks.add(CompletableFuture.runAsync(() -> {
            check(!Bukkit.isPrimaryThread() && !Bukkit.isOwnedByCurrentRegion(source), "Unexpected owner");
            ticker.tick(block, machine, from);
            deny(guarded, machine, menu, item, scenario);
        }));
    }

    private static void deny(Location target, SlimefunItem machine, BlockMenu menu, ItemStack item, Case scenario) {
        check(!NetworkStorage.canAccess(target), "Destination admitted");
        check(!NetworkStorage.storeToQuantumStorageBlockExact(target, item, 20L), "Exact write");
        check(NetworkStorage.storeToQuantumStorageBlock(target, item, 20L) == 20L, "Bulk write");
        check(NetworkStorage.storeToQuantumStorageBlock(target, item) == 1L, "Stack write");
        boolean exact = scenario == Case.STACKED;
        check(NetworkStorage.produceQuantum(menu, (EnergyNetComponent) machine, exact ? 26000 : 260,
                target, item, 20L, exact) == -1L, "Producer admitted an unsafe destination");
    }

    private void inspect(Case scenario) throws Exception {
        var source = at(scenario, false);
        var target = at(scenario, true);
        var from = StorageCacheUtils.getBlock(source);
        var to = StorageCacheUtils.getBlock(target);
        var machine = producer(scenario);
        check(from.getSfId().equals(machine.getId()), "Source changed");
        var menu = from.getBlockMenu();
        check(!NetworkStorage.isQuantumOutputHeld(source) && from.getData(HOLD) == null, "Unexpected hold");
        QuantumCache cache = NetworkQuantumStorage.getCaches().get(target);
        long charge = ((EnergyNetComponent) machine).getChargeLong(source, from);
        long expectedEnergy = scenario == Case.STACKED ? 74000 : 99740;
        check(charge == expectedEnergy, scenario + " energy " + charge);
        boolean voiding = false;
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
        check(local == (scenario == Case.STACKED ? 0 : 10), scenario + " local output " + local);
        getLogger().info("QUANTUM_LEDGER " + phase + " " + scenario + " stored=" + scenario.expected
                + " local=" + local + " energy=" + charge + " held=false");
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

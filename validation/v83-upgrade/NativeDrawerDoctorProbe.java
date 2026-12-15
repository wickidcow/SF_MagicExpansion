package networksprobe;

import com.balugaq.netex.api.data.StorageUnitData;
import com.balugaq.netex.api.enums.StorageUnitType;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import com.ytdd9527.networksexpansion.implementation.machines.unit.NetworksDrawer;
import com.ytdd9527.networksexpansion.utils.databases.DataSource;
import com.ytdd9527.networksexpansion.utils.databases.DataStorage;
import io.github.sefiraat.networks.Networks;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

/** Disposable old-release seed and readback. Compiled only against the two published jars. */
public final class NativeDrawerDoctorProbe extends JavaPlugin {
    private static final String DRAWER = "NTW_EXPANSION_CARGO_STORAGE_UNIT_13";
    private static final String WIRE = "COPPER_WIRE";
    private static final String STEEL = "STEEL_INGOT";
    private static final float WIRE_MODEL = 2200308F;
    private static final float STEEL_MODEL = 2200080F;
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000084");
    private static final int BIG = Integer.MAX_VALUE;
    private static final int SECOND = 19;
    private static final int CONTROL = 7;
    private static final int PLAIN = 13;
    private final Properties ids = new Properties();
    private boolean created;
    private boolean seeded;
    private boolean requested;
    private int awaitingBlock;
    private String phase;

    private Path file(String name) {
        return getDataFolder().toPath().getParent().resolve("native-drawer-doctor-" + name);
    }

    private Location placed() { return new Location(Bukkit.getWorlds().getFirst(), 160, 100, 160); }
    private Location portable() { return placed().clone().add(3, 0, 0); }

    @Override public void onEnable() {
        if (!"disposable".equals(System.getProperty("networks.native.drawer.doctor"))) {
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        try {
            phase = Files.readString(file("phase.txt")).strip();
            require(List.of("seed", "baseline", "ordinary", "restored", "admit", "check").contains(phase), "Unknown fixture phase");
            if (!phase.equals("seed")) {
                try (var in = Files.newInputStream(file("ids.properties"))) { ids.load(in); }
            }
        } catch (Exception failure) {
            fail(failure);
            return;
        }
        new BukkitRunnable() {
            private boolean ticket;
            private int attempts;
            @Override public void run() {
                try {
                    require(++attempts < 2200, "Drawer Doctor phase deadline");
                    require(Bukkit.isPrimaryThread() && Bukkit.getOnlinePlayers().isEmpty(),
                        "Fixture requires a player-free owning thread");
                    if (!Slimefun.getRegistryRuntimeService().getSnapshot().isInitialRegistrationFinalized()) return;
                    if (!ticket) {
                        require(placed().getChunk().addPluginChunkTicket(NativeDrawerDoctorProbe.this), "No chunk ticket");
                        ticket = true;
                    }
                    require(Networks.getDataSource() != null && Networks.getQueryQueue() != null
                            && Networks.getQueryQueue().isAcceptingTasks(), "Drawer storage unavailable");
                    boolean done = phase.equals("seed") ? seed() : verify();
                    if (done && OldQuantum.run(phase)) {
                        cancel();
                        Files.writeString(file("result.txt"), "PASS " + phase + "\n");
                        getLogger().info("NATIVE_DRAWER_DOCTOR_PASS " + phase + " world=" + placed().getWorld().getUID());
                        Bukkit.shutdown();
                    }
                } catch (Exception | LinkageError | AssertionError failure) {
                    cancel();
                    fail(failure);
                }
            }
        }.runTaskTimer(this, 40L, 5L);
    }

    private boolean seed() throws Exception {
        var definition = SlimefunItem.getById(DRAWER);
        require(definition instanceof NetworksDrawer, "Native drawer definition absent");
        if (!created) {
            placed().getChunk().load();
            require(StorageCacheUtils.getBlock(placed()) == null, "Seed would replace existing block");
            placed().getBlock().setType(definition.getItem().getType());
            var controller = Slimefun.getDatabaseManager().getBlockDataController();
            var data = controller.createBlock(placed(), DRAWER);
            if (!data.isDataLoaded()) controller.loadBlockData(data);
            created = true;
        }
        if (StorageCacheUtils.getMenu(placed()) == null) return false;
        if (!seeded) {
            ItemStack old = registered(WIRE, WIRE_MODEL);
            var meta = old.getItemMeta();
            var model = meta.getCustomModelDataComponent();
            // Deliberate historical numeric lane with an unrelated extra lane.
            // The complete before/after ItemStack comparison must retain it.
            model.setFloats(List.of(0F, 19F));
            meta.setCustomModelDataComponent(model);
            require(old.setItemMeta(meta), "Could not make historical numeric fixture");
            require(DataSource.getItemStack(DataSource.getBase64String(old)).getItemMeta()
                    .getCustomModelDataComponent().getFloats().equals(List.of(0F, 19F)),
                "Historical model already normalized before database seed");
            ItemStack canonical = registered(STEEL, STEEL_MODEL);
            ItemStack vanilla = new ItemStack(Material.DIAMOND);
            var owner = Bukkit.getOfflinePlayer(OWNER);
            var first = DataStorage.createStorageUnitData(owner, StorageUnitType.END_GAME_MAX, placed());
            NetworksDrawer.addBlockInfo(placed(), first.getId(), false, false);
            NetworksDrawer.requestData(placed(), first.getId());
            var second = DataStorage.createStorageUnitData(owner, StorageUnitType.END_GAME_MAX, portable());
            second.setPlaced(false);
            require(!second.isPlaced(), "Portable seed did not persist unplaced state");
            int wireId = DataStorage.getItemId(old);
            int steelId = DataStorage.getItemId(canonical);
            int vanillaId = DataStorage.getItemId(vanilla);
            require(wireId != steelId && wireId != vanillaId && steelId != vanillaId, "Template IDs collided");
            require(first.addStoredItem0(placed(), old, BIG, false, true) == BIG, "Maximum drawer amount seed");
            require(second.addStoredItem0(portable(), old, SECOND, false, true) == SECOND, "Portable amount seed");
            require(first.addStoredItem0(placed(), canonical, CONTROL, false, true) == CONTROL, "Canonical seed");
            require(second.addStoredItem0(portable(), vanilla, PLAIN, false, true) == PLAIN, "Vanilla seed");
            require(first.getTotalAmountLong() == (long) BIG + CONTROL, "Placed long ledger overflow");
            require(second.getTotalAmountLong() == SECOND + PLAIN, "Portable seed ledger differs");
            ids.setProperty("placed", Integer.toString(first.getId()));
            ids.setProperty("portable", Integer.toString(second.getId()));
            ids.setProperty("wire", Integer.toString(wireId));
            ids.setProperty("steel", Integer.toString(steelId));
            ids.setProperty("vanilla", Integer.toString(vanillaId));
            try (var out = Files.newOutputStream(file("ids.properties"))) { ids.store(out, "disposable fixture"); }
            DataStorage.saveAmountChange();
            seeded = true;
        }
        if (Networks.getQueryQueue().getTaskAmount() != 0 || DataStorage.isSaveInFlight()
                || DataStorage.getPendingAmountChangeCount() != 0) return false;
        return true;
    }

    private boolean verify() throws Exception {
        require(SlimefunItem.getById(DRAWER) instanceof NetworksDrawer, "Real drawer definition not restored");
        placed().getChunk().load();
        if (!requested) {
            DataStorage.requestStorageData(id("placed"));
            DataStorage.requestStorageData(id("portable"));
            requested = true;
        }
        if (!DataStorage.isContainerLoaded(id("placed")) || !DataStorage.isContainerLoaded(id("portable"))) return false;
        StorageUnitData first = DataStorage.getCachedStorageData(id("placed")).orElseThrow();
        StorageUnitData second = DataStorage.getCachedStorageData(id("portable")).orElseThrow();
        var block = StorageCacheUtils.getBlock(placed());
        if (block == null) {
            require(++awaitingBlock <= 100, "Missing Slimefun drawer record in " + placed().getWorld().getUID());
            return false;
        }
        require(DRAWER.equals(block.getSfId()), "Unexpected drawer ID " + block.getSfId());
        require(placed().getBlock().getType() == SlimefunItem.getById(DRAWER).getItem().getType(),
            "Placed drawer material changed");
        require(first.isPlaced() && !second.isPlaced(), "Placed/portable identities changed");
        require(first.getOwner().getUniqueId().equals(OWNER) && second.getOwner().getUniqueId().equals(OWNER),
            "Drawer owners changed");
        require(first.getSizeType() == StorageUnitType.END_GAME_MAX
                && second.getSizeType() == StorageUnitType.END_GAME_MAX, "Drawer tier changed");
        require(first.getStoredItemsMap().size() == 2 && second.getStoredItemsMap().size() == 2,
            "Stored item IDs changed");
        require(first.getStoredItemsMap().get(id("wire")).getAmount() == BIG, "Maximum balance changed");
        require(second.getStoredItemsMap().get(id("wire")).getAmount() == SECOND, "Portable balance changed");
        require(first.getStoredItemsMap().get(id("steel")).getAmount() == CONTROL, "Canonical balance changed");
        require(second.getStoredItemsMap().get(id("vanilla")).getAmount() == PLAIN, "Vanilla balance changed");
        require(first.getTotalAmountLong() == (long) BIG + CONTROL, "Long aggregate changed");
        require(second.getTotalAmountLong() == SECOND + PLAIN, "Portable aggregate changed");
        boolean repaired = phase.equals("admit") || phase.equals("check");
        ItemStack wire = DataSource.getItemStack(Files.readString(file(repaired ? "wire-after.txt" : "wire-before.txt")));
        require(wire.getItemMeta().getCustomModelDataComponent().getFloats().equals(List.of(repaired ? WIRE_MODEL : 0F, 19F)),
                "Historic model changed unexpectedly");
        require(first.getStoredItemsMap().get(id("wire")).isSimilar(registered(WIRE, WIRE_MODEL))
                && second.getStoredItemsMap().get(id("wire")).isSimilar(registered(WIRE, WIRE_MODEL)), "Stored wire identity changed");
        return true;
    }

    private int id(String key) { return Integer.parseInt(ids.getProperty(key)); }

    private static ItemStack registered(String id, float expected) {
        var definition = SlimefunItem.getById(id);
        require(definition != null, "Missing registered item " + id);
        ItemStack item = ItemStack.deserializeBytes(definition.getItem().serializeAsBytes());
        item.setAmount(1);
        require(!item.getItemMeta().getCustomModelDataComponent().getFloats().isEmpty()
                && item.getItemMeta().getCustomModelDataComponent().getFloats().getFirst() == expected,
            "Configured v83 model does not match " + id);
        return item;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private void fail(Throwable failure) {
        getLogger().log(java.util.logging.Level.SEVERE, "NATIVE_DRAWER_DOCTOR_FAIL " + phase, failure);
        try { Files.writeString(file("result.txt"), "FAIL " + phase + ": " + failure + "\n"); }
        catch (Exception ignored) { }
        Bukkit.shutdown();
    }
}

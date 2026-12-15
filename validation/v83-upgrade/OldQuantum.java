package networksprobe;

import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.github.sefiraat.networks.network.stackcaches.QuantumCache;
import io.github.sefiraat.networks.slimefun.NetworkSlimefunItems;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.sefiraat.networks.slimefun.network.QuantumCacheLifecycle;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Disposable, single-phase JVM. Compile against public v83 and its selected historical Networks jar. */
final class OldQuantum {
    private static final long COUNT = 70_368_744_177_665L;
    private static final int OUTPUT = 17;
    private static final Path TEMPLATE = Path.of("plugins", "native-drawer-doctor-quantum-template.bin");
    private static final NamespacedKey OWNER = new NamespacedKey("networkstest", "physical_owner");
    private static boolean created;
    private static CompletableFuture<Void> save;
    private static int attempts;

    private OldQuantum() {}

    static boolean run(String phase) throws Exception {
        require(Bukkit.isPrimaryThread() && Bukkit.getOnlinePlayers().isEmpty(), "Requires empty owning thread");
        require(++attempts <= 240, "Timed out awaiting Quantum inventory, native cache or save");
        final boolean seed = phase.equals("seed");
        final boolean admit = phase.equals("admit");
        final long expected = switch (phase) {
            case "seed", "baseline", "ordinary", "restored" -> COUNT;
            case "admit", "check" -> COUNT + 1L;
            default -> throw new AssertionError("Unknown Quantum phase " + phase);
        };
        final var location = new Location(Bukkit.getWorlds().getFirst(), 168, 100, 168);
        location.getChunk().load();
        final var storage = NetworkSlimefunItems.NETWORK_QUANTUM_STORAGE_14;
        final var controller = Slimefun.getDatabaseManager().getBlockDataController();
        final var caches = NetworkQuantumStorage.getCaches();
        require(storage != null && storage.getMaxAmount() >= COUNT + 1L, "Missing tier-14 capacity");
        if (seed && !created) {
            require(!Files.exists(TEMPLATE) && StorageCacheUtils.getBlock(location) == null
                && !caches.containsKey(location), "Refusing to overwrite a Quantum fixture");
            // Pause only the new location before registration to avoid a tick creating an empty cache.
            require(Slimefun.getTickerTask().pauseMachineTicker(location), "Already paused Quantum fixture");
            location.getBlock().setType(storage.getItem().getType());
            final var record = controller.createBlock(location, storage.getId());
            if (!record.isDataLoaded()) controller.loadBlockData(record);
            created = true;
        }
        final var data = StorageCacheUtils.getBlock(location);
        final var menu = StorageCacheUtils.getMenu(location);
        if (data == null || !data.isDataLoaded() || menu == null) return false;
        require(storage.getId().equals(data.getSfId())
            && location.getBlock().getType() == storage.getItem().getType(), "Tier-14 block changed");
        if (seed && save == null) {
            final ItemStack template = new ItemStack(Material.DIAMOND);
            template.editMeta(meta -> {
                meta.displayName(Component.text("Persisted owner diamond"));
                meta.getPersistentDataContainer().set(OWNER, PersistentDataType.STRING, "persisted-quantum-owner");
            });
            Files.write(TEMPLATE, template.serializeAsBytes(), StandardOpenOption.CREATE_NEW);
            // Synthetic high count. The final unit passes through the old public input API.
            final var fresh = new QuantumCache(template, COUNT - 1L, storage.getMaxAmount(),
                false, storage.supportsCustomMaxAmount());
            synchronized (QuantumCacheLifecycle.initializationLock(location)) {
                require(caches.putIfAbsent(location.clone(), fresh) == null, "Unexpected cache before seed");
            }
            // A different material prevents the normal ticker from topping up the output.
            menu.replaceExistingItem(NetworkQuantumStorage.OUTPUT_SLOT, new ItemStack(Material.EMERALD, OUTPUT));
        }
        // On every later boot wait for the actual production ticker to hydrate the saved menu.
        // Never replace, retire or manually reconstruct a recovered cache.
        final var cache = caches.get(location);
        if (cache == null) return false;
        if (save != null && !save.isDone()) return false;
        final byte[] original = Files.readAllBytes(TEMPLATE);
        final boolean inserting = (seed || admit) && save == null;
        synchronized (cache) {
            require(caches.get(location) == cache, "Stale Quantum cache");
            final long before = inserting ? expected - 1L : expected;
            require(cache.getAmountLong() == before && cache.getLimitLong() == storage.getMaxAmount()
                && !cache.isVoidExcess(), "Quantum balance, capacity or void mode changed");
            if (!(seed && inserting)) {
                require(Long.toString(before).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT))
                    && "false".equals(data.getData(NetworkQuantumStorage.BS_VOID)), "Quantum block data changed");
            }
            require(cache.getItemStack() != null && ItemStack.deserializeBytes(original).equals(cache.getItemStack())
                && "persisted-quantum-owner".equals(cache.getItemStack().getItemMeta()
                    .getPersistentDataContainer().get(OWNER, PersistentDataType.STRING)), "Quantum template changed");
            if (!inserting) {
                Files.write(Path.of("quantum-" + phase + ".bin"), cache.getItemStack().serializeAsBytes(),
                        StandardOpenOption.CREATE_NEW);
                Files.write(Path.of("reference-" + phase + ".bin"), ItemStack.deserializeBytes(original).serializeAsBytes(),
                        StandardOpenOption.CREATE_NEW);
            }
            if (inserting) {
                final ItemStack one = ItemStack.deserializeBytes(original);
                require(one.getAmount() == 1, "Expected one input item");
                NetworkQuantumStorage.tryInputItem(location, new ItemStack[]{one}, cache);
                require(one.getAmount() == 0 && cache.getAmountLong() == expected
                    && Long.toString(expected).equals(data.getData(NetworkQuantumStorage.BS_AMOUNT))
                    && "false".equals(data.getData(NetworkQuantumStorage.BS_VOID)), "Quantum admission failed");
                NetworkQuantumStorage.updateDisplayItem(menu, cache);
                menu.markDirty();
            }
            require(new ItemStack(Material.EMERALD, OUTPUT).equals(menu.getItemInSlot(NetworkQuantumStorage.OUTPUT_SLOT)),
                "Quantum output changed");
        }
        if (inserting) {
            save = controller.saveBlockInventoryAsync(data);
            if (seed) require(Slimefun.getTickerTask().resumeMachineTicker(location), "Lost Quantum pause");
            return false;
        }
        if (save != null) {
            save.join();
            location.getWorld().save();
        }
        Bukkit.getLogger().info("NATIVE_QUANTUM_UPGRADE_PASS phase=" + phase + " stored=" + expected
            + " tier=14 output=" + OUTPUT + " templateMatched=true");
        return true;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}

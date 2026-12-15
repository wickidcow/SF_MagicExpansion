package com.wickidcow.doctorfixture;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

/** Isolated IE2 production call. No placed machine, energy tick, storage record or world writes. */
final class NativeProducer {
    private NativeProducer() {}

    static ItemStack uranium() throws Exception {
        require("disposable".equals(System.getProperty("sfl.history.producer"))
                && Bukkit.isPrimaryThread() && Bukkit.getOnlinePlayers().isEmpty(), "Not a disposable server");
        World world = Bukkit.getWorlds().getFirst();
        var location = new Location(world, 161, 100, 161);
        require(world.getEnvironment() == World.Environment.NORMAL && world.isChunkLoaded(10, 10)
                && Bukkit.isOwnedByCurrentRegion(location), "Load and own the fixture chest chunk first");
        Block block = location.getBlock();
        require(block.getType().isAir(), "Fixture biome lookup must use unoccupied air");

        var quarry = SlimefunItem.getById("IE_GEO_QUARRY");
        var registered = SlimefunItem.getById("SMALL_URANIUM");
        require(quarry != null && registered != null && quarry.getClass().getName().equals(
            "net.guizhanss.infinityexpansion2.implementation.items.machines.GeoQuarry"), "Missing GEO fixture");
        var preset = Slimefun.getRegistry().getMenuPresets().get(quarry.getId());
        require(preset != null, "Missing registered quarry menu");
        var resource = Slimefun.getRegistry().getGEOResources().values().stream()
            .filter(r -> "slimefun:uranium".equals(r.getKey().toString())).findFirst().orElseThrow();
        byte[] original = registered.getItem().serializeAsBytes();
        byte[] geo = resource.getItem().serializeAsBytes();
        var type = quarry.getClass();
        var slotsMethod = type.getSuperclass().getDeclaredMethod("getOutputSlots");
        slotsMethod.setAccessible(true);
        int[] slots = (int[]) slotsMethod.invoke(quarry);
        int speed = (int) type.getMethod("getSpeed").invoke(quarry);
        require(slots.length > 0 && speed == 1, "Expected the standard one-item quarry");
        var process = type.getDeclaredMethod("process", Block.class, BlockMenu.class);
        process.setAccessible(true);
        var products = type.getDeclaredMethod("getProductPool", Biome.class, World.Environment.class);
        products.setAccessible(true);
        @SuppressWarnings("unchecked")
        var pool = (List<ItemStack>) products.invoke(quarry, block.getBiome(), world.getEnvironment());
        var prior = new ArrayList<>(pool);
        Field ticks = tickCounter(type);
        int before = ticks.getInt(quarry);
        try {
            // Same constrained normal pool as IE2's release probe. Independent rare
            // discoveries precede this pool, so retry them on a fresh detached menu.
            pool.clear();
            pool.add(resource.getItem());
            ticks.setInt(quarry, 0);
            for (int attempt = 1; attempt <= 5; attempt++) {
                var menu = new BlockMenu(preset, location);
                for (int slot : slots) {
                    var priorItem = menu.getItemInSlot(slot);
                    require(priorItem == null || priorItem.getType().isAir(), "Occupied quarry output");
                }
                require(Boolean.TRUE.equals(process.invoke(quarry, block, menu)), "IE2 declined production");
                ItemStack result = null;
                for (int slot : slots) {
                    ItemStack item = menu.getItemInSlot(slot);
                    if (item == null || item.getType().isAir()) continue;
                    require(result == null && item.getAmount() == speed, "Unexpected GEO quantity");
                    result = item.clone();
                }
                require(result != null, "Missing physical menu output");
                if (!"SMALL_URANIUM".equals(Slimefun.getItemDataService()
                        .getItemData(result.getItemMeta()).orElse(null))) continue;
                require(result.getType() == Material.PLAYER_HEAD && result.isSimilar(registered.getItem())
                        && result.isSimilar(resource.getItem()), "GEO and registered uranium differ");
                Bukkit.getLogger().info("NATIVE_GEO_PRODUCER_PASS item=SMALL_URANIUM amount=1"
                    + " detachedMenu=true attempts=" + attempt);
                return result;
            }
            throw new AssertionError("No uranium output in five quarry cycles");
        } finally {
            ticks.setInt(quarry, before);
            pool.clear();
            pool.addAll(prior);
            require(Arrays.equals(original, registered.getItem().serializeAsBytes())
                && Arrays.equals(geo, resource.getItem().serializeAsBytes()), "Shared template mutated");
        }
    }

    private static Field tickCounter(Class<?> type) throws ReflectiveOperationException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField("tickCount");
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException absent) {
                // GuizhanLib's ticking superclass is relocated inside IE2.
            }
        }
        throw new NoSuchFieldException("tickCount");
    }

    private static void require(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}

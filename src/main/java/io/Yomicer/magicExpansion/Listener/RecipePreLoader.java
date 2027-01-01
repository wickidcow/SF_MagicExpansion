package io.Yomicer.magicExpansion.Listener;

import io.Yomicer.magicExpansion.utils.log.Debug;
import io.github.thebusybiscuit.slimefun4.api.events.SlimefunItemRegistryFinalizedEvent;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class RecipePreLoader implements Listener {

    // 存储每种机器类型的配方列表
    private static final Map<RecipeType, List<Map<ItemStack, Integer>>> RECIPES_BY_TYPE = new ConcurrentHashMap<>();

    // 外部常量引用
    public static final List<Map<ItemStack, Integer>> ENHANCED_CRAFTING_TABLE_RECIPES = getOrCreateList(RecipeType.ENHANCED_CRAFTING_TABLE);
    public static final List<Map<ItemStack, Integer>> ARMOR_FORGE_RECIPES = getOrCreateList(RecipeType.ARMOR_FORGE);
    public static final List<Map<ItemStack, Integer>> ANCIENT_ALTAR_RECIPES = getOrCreateList(RecipeType.ANCIENT_ALTAR);
    public static final List<Map<ItemStack, Integer>> GOLD_PAN_RECIPES = getOrCreateList(RecipeType.GOLD_PAN);
    public static final List<Map<ItemStack, Integer>> HEATED_PRESSURE_CHAMBER_RECIPES = getOrCreateList(RecipeType.HEATED_PRESSURE_CHAMBER);
    public static final List<Map<ItemStack, Integer>> MAGIC_WORKBENCH_RECIPES = getOrCreateList(RecipeType.MAGIC_WORKBENCH);
    public static final List<Map<ItemStack, Integer>> ORE_CRUSHER_RECIPES = getOrCreateList(RecipeType.ORE_CRUSHER);

    @EventHandler
    public void onSlimefunRegistryFinalized(SlimefunItemRegistryFinalizedEvent event) {

        long start = System.currentTimeMillis();

        // RecipeType matching has always used reference identity. Keep the original
        // registry source and relative item order within each machine.
        Map<RecipeType, List<Map<ItemStack, Integer>>> targets = new IdentityHashMap<>();
        targets.put(RecipeType.ENHANCED_CRAFTING_TABLE, ENHANCED_CRAFTING_TABLE_RECIPES);
        targets.put(RecipeType.ARMOR_FORGE, ARMOR_FORGE_RECIPES);
        targets.put(RecipeType.ANCIENT_ALTAR, ANCIENT_ALTAR_RECIPES);
        targets.put(RecipeType.GOLD_PAN, GOLD_PAN_RECIPES);
        targets.put(RecipeType.HEATED_PRESSURE_CHAMBER, HEATED_PRESSURE_CHAMBER_RECIPES);
        targets.put(RecipeType.MAGIC_WORKBENCH, MAGIC_WORKBENCH_RECIPES);
        targets.put(RecipeType.ORE_CRUSHER, ORE_CRUSHER_RECIPES);
        var counter = new RecipeInputs();
        for (SlimefunItem item : Slimefun.getRegistry().getSlimefunItemIds().values()) {
            if (item == null) continue;
            var target = targets.get(item.getRecipeType());
            if (target == null) continue;
            var inputs = counter.snapshot(item.getRecipe());
            if (!inputs.isEmpty()) target.add(inputs);
        }
        targets.forEach((type, recipes) ->
                Debug.logInfo("Loaded [" + getRecipeTypeName(type) + "] recipe type: " + recipes.size() + " items"));
        long time = System.currentTimeMillis() - start;
        Debug.logInfo("✅ Recipe preload completed in " + time + "ms");
    }

    private String getRecipeTypeName(RecipeType type) {
        // 如果你有自定义名称映射,可以在这里加
        Map<RecipeType, String> NAMES = new HashMap<>();
        NAMES.put(RecipeType.ENHANCED_CRAFTING_TABLE, "Enhanced Crafting Table");
        NAMES.put(RecipeType.ARMOR_FORGE, "Armor Forge");
        NAMES.put(RecipeType.ANCIENT_ALTAR, "Ancient Altar");
        NAMES.put(RecipeType.GOLD_PAN, "Gold Pan");
        NAMES.put(RecipeType.HEATED_PRESSURE_CHAMBER, "Heated Pressure Chamber");
        NAMES.put(RecipeType.MAGIC_WORKBENCH, "Magic Workbench");
        NAMES.put(RecipeType.ORE_CRUSHER, "Ore Crusher");

        return NAMES.getOrDefault(type, type.toString());
    }


    private static List<Map<ItemStack, Integer>> getOrCreateList(RecipeType type) {
        List<Map<ItemStack, Integer>> list = new ArrayList<>();
        RECIPES_BY_TYPE.put(type, Collections.unmodifiableList(list));
        return list;
    }

    // ✅ 获取某个机器的所有配方
    public static List<Map<ItemStack, Integer>> getRecipes(RecipeType type) {
        return RECIPES_BY_TYPE.getOrDefault(type, Collections.emptyList());
    }

    // ✅ 获取所有已加载类型
    public static Set<RecipeType> getLoadedTypes() {
        return Collections.unmodifiableSet(new HashSet<>(RECIPES_BY_TYPE.keySet()));
    }


}

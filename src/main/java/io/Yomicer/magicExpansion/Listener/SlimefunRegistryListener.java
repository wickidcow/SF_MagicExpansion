package io.Yomicer.magicExpansion.Listener;

import io.Yomicer.magicExpansion.utils.log.Debug;
import io.github.thebusybiscuit.slimefun4.api.events.SlimefunItemRegistryFinalizedEvent;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public class SlimefunRegistryListener implements Listener {


    // 预加载的 增强型合成台 配方列表(静态常量)
    public static final List<Map<String, Integer>> ENHANCED_CRAFTING_TABLE_RECIPES = new ArrayList<>();

    public static final List<Map<String, Integer>> ARMOR_FORGE_RECIPES = new ArrayList<>();

    public static final List<Map<String, Integer>> ANCIENT_ALTAR_RECIPES = new ArrayList<>();

    public static final List<Map<String, Integer>> GOLD_PAN_RECIPES = new ArrayList<>();

    public static final List<Map<String, Integer>> HEATED_PRESSURE_CHAMBER_RECIPES = new ArrayList<>();

    public static final List<Map<String, Integer>> MAGIC_WORKBENCH_RECIPES = new ArrayList<>();

    public static final List<Map<String, Integer>> ORE_CRUSHER_RECIPES = new ArrayList<>();

    @EventHandler
    public void onSlimefunRegistryFinalized(SlimefunItemRegistryFinalizedEvent event) {

        // RecipeType matching has always used reference identity. Keep the original
        // registry source and relative item order within each machine.
        Map<RecipeType, List<Map<String, Integer>>> targets = new IdentityHashMap<>();
        targets.put(RecipeType.ENHANCED_CRAFTING_TABLE, ENHANCED_CRAFTING_TABLE_RECIPES);
        targets.put(RecipeType.ARMOR_FORGE, ARMOR_FORGE_RECIPES);
        targets.put(RecipeType.ANCIENT_ALTAR, ANCIENT_ALTAR_RECIPES);
        targets.put(RecipeType.GOLD_PAN, GOLD_PAN_RECIPES);
        targets.put(RecipeType.HEATED_PRESSURE_CHAMBER, HEATED_PRESSURE_CHAMBER_RECIPES);
        targets.put(RecipeType.MAGIC_WORKBENCH, MAGIC_WORKBENCH_RECIPES);
        targets.put(RecipeType.ORE_CRUSHER, ORE_CRUSHER_RECIPES);
        for (SlimefunItem item : Slimefun.getRegistry().getAllSlimefunItems()) {
            if (item == null) continue;
            var target = targets.get(item.getRecipeType());
            if (target == null) continue;
            ItemStack[] recipe = item.getRecipe();
            Map<String, Integer> recipeMap = new HashMap<>();

            // 遍历配方中的每个物品
            for (ItemStack requiredItem : recipe) {
                if (requiredItem == null || requiredItem.getType() == Material.AIR) {
                    continue; // 忽略空槽位
                }

                int requiredAmount = requiredItem.getAmount();

                // 判断是否为 SlimefunItem
                String itemKey;
                SlimefunItem slimefunItem = SlimefunItem.getByItem(requiredItem);
                if (slimefunItem != null) {
                    // 如果是 SlimefunItem,使用其 ID 作为键
                    itemKey = "sf:" + slimefunItem.getId();
                } else {
                    // 如果不是 SlimefunItem,则默认为原版物品
                    itemKey = "mc:" + requiredItem.getType().name();
                }

                // 整合相同物品的数量
                recipeMap.put(itemKey, recipeMap.getOrDefault(itemKey, 0) + requiredAmount);
            }

            // 将整合后的配方存入列表
            target.add(recipeMap);
        }

    }

}

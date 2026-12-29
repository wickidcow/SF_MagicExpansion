package io.Yomicer.magicExpansion;

import java.util.Arrays;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** The original center recipes keep priority. The second lure uses the top middle slot. */
enum WaterCloudLureRecipe {
    REED_LUXUE(Material.SNOWBALL, 4),
    HANJIANG_NINGSHUANG(Material.SNOWBALL, 1),
    HANJIANG_LUOXU(Material.FEATHER, 4),
    XIYU_XIAOFENG(Material.FEATHER, 1);

    private final Material ingredient;
    private final int slot;

    WaterCloudLureRecipe(Material ingredient, int slot) {
        this.ingredient = ingredient;
        this.slot = slot;
    }

    ItemStack[] grid(ItemStack magicSugar) {
        ItemStack[] grid = new ItemStack[9];
        Arrays.fill(grid, magicSugar);
        grid[slot] = new ItemStack(ingredient);
        return grid;
    }
}

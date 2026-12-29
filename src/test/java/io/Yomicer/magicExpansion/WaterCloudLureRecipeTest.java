package io.Yomicer.magicExpansion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class WaterCloudLureRecipeTest {
    @Test
    void allFourShapesRetainEightMagicSugarsAndTheirOriginalIngredient() {
        MockBukkit.mock();
        try {
            ItemStack sugar = new ItemStack(Material.SUGAR);
            var shapes = new HashSet<List<Material>>();
            for (var lure : WaterCloudLureRecipe.values()) {
                var grid = lure.grid(sugar);
                int slot = switch (lure) {
                    case REED_LUXUE, HANJIANG_LUOXU -> 4;
                    default -> 1;
                };
                Material expected = switch (lure) {
                    case REED_LUXUE, HANJIANG_NINGSHUANG -> Material.SNOWBALL;
                    default -> Material.FEATHER;
                };
                assertEquals(9, grid.length);
                for (int i = 0; i < grid.length; i++) {
                    if (i == slot) assertEquals(new ItemStack(expected), grid[i]);
                    else assertSame(sugar, grid[i]);
                }
                shapes.add(Arrays.stream(grid).map(ItemStack::getType).toList());
            }
            assertEquals(4, shapes.size());
        } finally {
            MockBukkit.unmock();
        }
    }
}

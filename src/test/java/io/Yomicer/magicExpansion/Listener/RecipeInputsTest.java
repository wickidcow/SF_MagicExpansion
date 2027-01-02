package io.Yomicer.magicExpansion.Listener;

import static org.junit.jupiter.api.Assertions.*;

import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class RecipeInputsTest {
    private final RecipeInputs counter = new RecipeInputs();
    @BeforeEach void start() { MockBukkit.mock(); }
    @AfterEach void stop() { MockBukkit.unmock(); }

    @Test void equalMaterialAndDamageDoNotMergeDifferentTypedStock() {
        ItemStack a = new ItemStack(Material.PAPER, 2);
        ItemStack b = a.clone();
        var key = new NamespacedKey("fixture", "stock");
        a.editMeta(m -> m.getPersistentDataContainer().set(key, PersistentDataType.LONG, 91L));
        b.editMeta(m -> m.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, 91));
        ItemStack c = a.clone();
        c.setAmount(3);
        Map<ItemStack, Integer> result = counter.snapshot(new ItemStack[]{a, null, b, c});
        assertEquals(List.of(5, 2), List.copyOf(result.values()));
        assertNotSame(a, result.keySet().iterator().next());
        a.setAmount(17);
        assertEquals(2, result.keySet().iterator().next().getAmount());
        assertThrows(UnsupportedOperationException.class, result::clear);
    }

    @Test void readOnlySlimefunViewsKeepTheirOwnComponents() {
        var key = new NamespacedKey("fixture", "stock");
        ItemStack stock = new ItemStack(Material.PAPER, 3);
        stock.editMeta(m -> m.getPersistentDataContainer().set(key, PersistentDataType.LONG, 91L));
        var view = ItemStackWrapper.wrap(stock);
        var inputs = counter.snapshot(new ItemStack[]{view, new ItemStack(Material.PAPER), stock});
        assertEquals(List.of(6, 1), List.copyOf(inputs.values()));
        assertEquals(3, view.getAmount());
        assertEquals(91L, view.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.LONG));
    }

    @Test void compactGridAndLargeRecipePreserveMapSemantics() {
        for (int size : new int[] {2, 9, 10}) {
            var materials = List.of(Material.STONE, Material.SAND, Material.GLASS, Material.PAPER,
                    Material.GRAVEL, Material.CHEST, Material.ARROW, Material.APPLE, Material.GOLD_INGOT,
                    Material.DIAMOND);
            var expected = new java.util.LinkedHashMap<ItemStack, Integer>();
            for (int i = 0; i < size; i++) expected.put(new ItemStack(materials.get(i), i + 1), i + 1);
            var result = counter.snapshot(expected.keySet().toArray(ItemStack[]::new));
            assertEquals(expected, result);
            assertEquals(result, expected);
            assertEquals(expected.hashCode(), result.hashCode());
            assertEquals(List.copyOf(expected.entrySet()), List.copyOf(result.entrySet()));
            assertEquals(1, result.get(new ItemStack(Material.STONE)));
            assertNull(result.get(new ItemStack(Material.STONE, 2)));
            assertThrows(UnsupportedOperationException.class, () -> result.entrySet().iterator().next().setValue(3));
            assertThrows(UnsupportedOperationException.class, () -> result.values().remove(1));
        }
    }

    @Test void consecutiveRecipesDoNotShareKeysOrCarryQuantities() {
        var source = new ItemStack(Material.GOLD_INGOT, 3);
        var view = ItemStackWrapper.wrap(source);
        var second = new ItemStack(Material.IRON_INGOT);
        var firstGrid = counter.snapshot(new ItemStack[]{view, second, source});
        var small = counter.snapshot(new ItemStack[]{view});
        assertTrue(counter.snapshot(new ItemStack[9]).isEmpty());
        var reversed = counter.snapshot(new ItemStack[]{second, view});
        assertEquals(List.of(6, 1), List.copyOf(firstGrid.values()));
        assertEquals(Map.of(source, 3), small);
        assertEquals(List.of(1, 3), List.copyOf(reversed.values()));
        firstGrid.keySet().iterator().next().setAmount(12);
        assertEquals(3, source.getAmount());
        assertEquals(3, small.keySet().iterator().next().getAmount());
        assertEquals(3, reversed.get(source));
    }

    @Test void repeatedSlotsDoNotChangeSourceAndEmptySlotsAreIgnored() {
        ItemStack a = new ItemStack(Material.GOLD_INGOT, 3);
        assertEquals(Map.of(a, 6), counter.snapshot(new ItemStack[]{null, a, a}));
        assertEquals(3, a.getAmount());
        assertTrue(counter.snapshot(new ItemStack[]{null, new ItemStack(Material.AIR)}).isEmpty());
        assertTrue(counter.snapshot(null).isEmpty());
    }
}

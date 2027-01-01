package io.Yomicer.magicExpansion.Listener;

import io.github.thebusybiscuit.slimefun4.utils.itemstack.ItemStackWrapper;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** Detached, amount-aware ingredient snapshots for the public recipe catalogue. */
final class RecipeInputs {
    // One counter per registry event. The returned maps never reference either array.
    private final ItemStack[] gridKeys = new ItemStack[9];
    private final int[] gridAmounts = new int[9];

    Map<ItemStack, Integer> snapshot(ItemStack[] recipe) {
        if (recipe == null || recipe.length == 0) return Collections.emptyMap();
        // Small crafting grids have few distinct keys. Compare native components without
        // repeatedly hashing every lore line, profile and nested stack for each slot.
        ItemStack[] keys = recipe.length <= gridKeys.length ? gridKeys : new ItemStack[recipe.length];
        int[] amounts = recipe.length <= gridAmounts.length ? gridAmounts : new int[recipe.length];
        int size = 0;
        for (ItemStack input : recipe) {
            if (input == null || input.getType() == Material.AIR) continue;
            // A Slimefun read-only view exposes its components through its cached
            // metadata and rejects clone(). Materialize only that kind of view.
            ItemStack source = input;
            if (input instanceof ItemStackWrapper view) {
                input = new ItemStack(view.getType(), view.getAmount());
                if (view.hasItemMeta() && !input.setItemMeta(view.getItemMeta())) {
                    throw new IllegalArgumentException("Unable to copy read-only recipe metadata");
                }
            }
            int i = 0;
            // A Bukkit copy can wrap a Slimefun definition. Paper unwraps only
            // one level of the argument, so pass the detached key on the right.
            while (i < size && !input.isSimilar(keys[i])) i++;
            if (i == size) {
                // A materialized read-only view is already detached. Always clone ordinary definitions.
                keys[size++] = input == source ? input.clone() : input;
                amounts[i] = input.getAmount();
            } else {
                amounts[i] = Math.addExact(amounts[i], input.getAmount());
            }
        }
        if (size == 0) return Collections.emptyMap();
        if (size == 1) return Collections.singletonMap(keys[0], amounts[0]);
        if (size <= 9) {
            List<Map.Entry<ItemStack, Integer>> entries = new ArrayList<>(size);
            for (int i = 0; i < size; i++) entries.add(Map.entry(keys[i], amounts[i]));
            return Collections.unmodifiableMap(new GridInputs(entries));
        }
        Map<ItemStack, Integer> result = LinkedHashMap.newLinkedHashMap(size);
        for (int i = 0; i < size; i++) result.put(keys[i], amounts[i]);
        return Collections.unmodifiableMap(result);
    }

    // These small read-only maps are exposed to integrations. AbstractMap uses
    // equals for lookup, so creating the catalogue never hashes stack metadata.
    // Larger custom recipes keep the indexed representation above.
    private static final class GridInputs extends AbstractMap<ItemStack, Integer> {
        private final Set<Entry<ItemStack, Integer>> entries;

        private GridInputs(List<Entry<ItemStack, Integer>> slots) {
            entries = new AbstractSet<>() {
                @Override public int size() { return slots.size(); }
                @Override public Iterator<Entry<ItemStack, Integer>> iterator() { return slots.iterator(); }
            };
        }

        @Override public Set<Entry<ItemStack, Integer>> entrySet() { return entries; }
    }
}

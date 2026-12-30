package io.Yomicer.magicExpansion.items.misc.magicAlter;

import io.Yomicer.magicExpansion.MagicExpansion;
import io.Yomicer.magicExpansion.utils.ColorGradient;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.attributes.NotPlaceable;
import io.github.thebusybiscuit.slimefun4.core.handlers.ItemUseHandler;
import io.github.thebusybiscuit.slimefun4.implementation.items.SimpleSlimefunItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.event.Event;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public class MagicWand extends SimpleSlimefunItem<ItemUseHandler> implements NotPlaceable {

    public MagicWand(ItemGroup itemGroup, SlimefunItemStack item, RecipeType recipeType, ItemStack[] recipe) {
        super(itemGroup, item, recipeType, recipe);
    }

    @Override
    public void preRegister() {
        NamespacedKey key = MagicExpansion.getInstance().getPluginInitializer().getAltarWandKey();
        getItem().editMeta(meta -> prepareWand(meta, key));
    }

    static void prepareWand(ItemMeta meta, NamespacedKey altarWandKey) {
        // Random gradients made the registered template change on every restart.
        meta.displayName(wandText("MagicWand"));
        meta.lore(List.of(wandText("Right-click the dispenser"), wandText("View the required item recipe")));
        meta.getPersistentDataContainer().set(altarWandKey, PersistentDataType.BYTE, (byte) 1);
    }

    private static Component wandText(String text) {
        return LegacyComponentSerializer.legacySection()
                .deserialize(ColorGradient.getGradientNameVer2(text))
                .decoration(TextDecoration.ITALIC, false);
    }

    @Override
    public @NotNull ItemUseHandler getItemHandler() {
        return e -> {
            // 阻止默认行为(放置方块或使用物品)
            e.setUseItem(Event.Result.DENY);
            e.setUseBlock(Event.Result.DENY);
        };
    }
}

package io.Yomicer.magicExpansion.items.misc.magicAlter;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class MagicWandTest {
    private static final NamespacedKey WAND = new NamespacedKey("magicexpansion", "altar_wand");
    private static final NamespacedKey ID = new NamespacedKey("slimefun", "slimefun_item");

    @BeforeEach
    void start() {
        MockBukkit.mock();
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    @Test
    void independentlyRegisteredWandsCanStackWithoutChangingTheBinding() {
        ItemStack first = register();
        ItemStack second = register();
        assertTrue(first.isSimilar(second));
        var meta = first.getItemMeta();
        var plain = PlainTextComponentSerializer.plainText();
        assertEquals("MagicWand", plain.serialize(meta.displayName()));
        assertEquals(List.of("Right-click the dispenser", "View the required item recipe"),
                meta.lore().stream().map(plain::serialize).toList());
        assertEquals("MAGIC_EXPANSION_MAGIC_WAND", meta.getPersistentDataContainer().get(ID, PersistentDataType.STRING));
        assertEquals(Byte.valueOf((byte) 1), meta.getPersistentDataContainer().get(WAND, PersistentDataType.BYTE));

        second.editMeta(changed -> changed.getPersistentDataContainer().remove(WAND));
        assertFalse(first.isSimilar(second));
    }

    private static ItemStack register() {
        ItemStack wand = new ItemStack(Material.BLAZE_ROD);
        var meta = wand.getItemMeta();
        meta.getPersistentDataContainer().set(ID, PersistentDataType.STRING, "MAGIC_EXPANSION_MAGIC_WAND");
        MagicWand.prepareWand(meta, WAND);
        assertTrue(wand.setItemMeta(meta));
        return wand;
    }
}

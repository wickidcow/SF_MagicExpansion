package io.Yomicer.magicExpansion.utils;

import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class PortableQuantumAmountTest {
    private static final NamespacedKey SENTINEL = new NamespacedKey("historical", "extra_field");

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static PersistentDataContainer raw() {
        PersistentDataContainer holder = new ItemStack(Material.STONE).getItemMeta().getPersistentDataContainer();
        PersistentDataContainer raw = holder.getAdapterContext().newPersistentDataContainer();
        raw.set(SENTINEL, PersistentDataType.STRING, "preserve");
        return raw;
    }

    private static NetworkStorage.QuantumCache cache(long amount, long limit, boolean voidExcess) {
        return new NetworkStorage.QuantumCache(new ItemStack(Material.STONE), amount, limit, voidExcess, false);
    }

    @Test
    void changesOnlyOriginalWideAmountAlias() {
        var raw = raw();
        raw.set(NetworkStorage.AMOUNT3, PersistentDataType.LONG, 10L);
        raw.set(NetworkStorage.MAX_AMOUNT3, PersistentDataType.LONG, 100L);
        var cache = cache(10, 100, false);
        assertTrue(PortableQuantumAmount.apply(raw, cache, 20));
        assertEquals(30L, cache.getAmountLong());
        assertEquals(30L, raw.get(NetworkStorage.AMOUNT3, PersistentDataType.LONG));
        assertEquals(100L, raw.get(NetworkStorage.MAX_AMOUNT3, PersistentDataType.LONG));
        assertEquals("preserve", raw.get(SENTINEL, PersistentDataType.STRING));
        assertFalse(raw.has(NetworkStorage.AMOUNT));
    }

    @Test
    void historicalIntegerRemainsIntegerAndCannotWrapOrBeSilentlyPromoted() {
        var raw = raw();
        raw.set(NetworkStorage.AMOUNT, PersistentDataType.INTEGER, Integer.MAX_VALUE - 1);
        var cache = cache(Integer.MAX_VALUE - 1L, Long.MAX_VALUE, false);
        assertTrue(PortableQuantumAmount.apply(raw, cache, 1));
        assertFalse(PortableQuantumAmount.apply(raw, cache, 1));
        assertEquals(Integer.MAX_VALUE, raw.get(NetworkStorage.AMOUNT, PersistentDataType.INTEGER));
        assertFalse(raw.has(NetworkStorage.AMOUNT, PersistentDataType.LONG));
        assertEquals(Integer.MAX_VALUE, cache.getAmountLong());
        assertEquals("preserve", raw.get(SENTINEL, PersistentDataType.STRING));
    }

    @Test
    void rejectsMissingWrongTypeAmbiguousAndNegativeCountsWithoutMutation() {
        var raw = raw();
        var cache = cache(10, 100, false);
        assertFalse(PortableQuantumAmount.apply(raw, cache, 20));
        raw.set(NetworkStorage.AMOUNT, PersistentDataType.STRING, "10");
        assertFalse(PortableQuantumAmount.apply(raw, cache, 20));
        assertEquals("10", raw.get(NetworkStorage.AMOUNT, PersistentDataType.STRING));
        raw.set(NetworkStorage.AMOUNT, PersistentDataType.LONG, 10L);
        raw.set(NetworkStorage.AMOUNT3, PersistentDataType.LONG, 10L);
        assertFalse(PortableQuantumAmount.apply(raw, cache, 20));
        raw.remove(NetworkStorage.AMOUNT3);
        raw.set(NetworkStorage.AMOUNT, PersistentDataType.LONG, -10L);
        assertFalse(PortableQuantumAmount.apply(raw, cache(-10, 100, false), 20));
        assertEquals(-10L, raw.get(NetworkStorage.AMOUNT, PersistentDataType.LONG));
        assertEquals(10L, cache.getAmountLong());
        assertEquals("preserve", raw.get(SENTINEL, PersistentDataType.STRING));
    }

    @Test
    void exactCapacityAndVoidExcessDoNotOverflowLong() {
        var raw = raw();
        raw.set(NetworkStorage.AMOUNT, PersistentDataType.LONG, Long.MAX_VALUE - 2);
        var nonVoid = cache(Long.MAX_VALUE - 2, Long.MAX_VALUE, false);
        assertFalse(PortableQuantumAmount.apply(raw, nonVoid, 3));
        assertEquals(Long.MAX_VALUE - 2, raw.get(NetworkStorage.AMOUNT, PersistentDataType.LONG));
        var voidCache = cache(Long.MAX_VALUE - 2, Long.MAX_VALUE, true);
        assertTrue(PortableQuantumAmount.apply(raw, voidCache, Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, raw.get(NetworkStorage.AMOUNT, PersistentDataType.LONG));
        assertTrue(PortableQuantumAmount.apply(raw, voidCache, Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, voidCache.getAmountLong());
        assertEquals("preserve", raw.get(SENTINEL, PersistentDataType.STRING));
    }

    @Test
    void partialDepositPreservesAliasAndReturnsExcessEvenWithVoidEnabled() {
        var raw = raw();
        raw.set(NetworkStorage.AMOUNT3, PersistentDataType.LONG, 10L);
        var cache = cache(10L, 25L, true);
        assertEquals(5L, PortableQuantumAmount.applyPartial(raw, cache, 20L));
        assertEquals(25L, raw.get(NetworkStorage.AMOUNT3, PersistentDataType.LONG));
        assertEquals(25L, cache.getAmountLong());
        assertEquals(7L, PortableQuantumAmount.applyPartial(raw, cache, 7L));
        assertEquals("preserve", raw.get(SENTINEL, PersistentDataType.STRING));
        assertFalse(raw.has(NetworkStorage.AMOUNT));
    }

    @Test
    void partialDepositRefusesMalformedAndUnrepresentableBalances() {
        var raw = raw();
        raw.set(NetworkStorage.AMOUNT, PersistentDataType.INTEGER, Integer.MAX_VALUE - 1);
        var cache = cache(Integer.MAX_VALUE - 1L, Long.MAX_VALUE, false);
        assertEquals(2L, PortableQuantumAmount.applyPartial(raw, cache, 2L));
        assertEquals(Integer.MAX_VALUE - 1, raw.get(NetworkStorage.AMOUNT, PersistentDataType.INTEGER));
        assertEquals(0L, PortableQuantumAmount.applyPartial(raw, cache, 1L));
        assertEquals(Integer.MAX_VALUE, raw.get(NetworkStorage.AMOUNT, PersistentDataType.INTEGER));
        raw.set(NetworkStorage.AMOUNT3, PersistentDataType.LONG, 4L);
        assertEquals(8L, PortableQuantumAmount.applyPartial(raw, cache, 8L));
        raw.remove(NetworkStorage.AMOUNT3);
        raw.set(NetworkStorage.AMOUNT, PersistentDataType.INTEGER, -7);
        assertEquals(8L, PortableQuantumAmount.applyPartial(raw, cache(-7, 100, false), 8L));
        assertEquals(-7, raw.get(NetworkStorage.AMOUNT, PersistentDataType.INTEGER));
        assertEquals("preserve", raw.get(SENTINEL, PersistentDataType.STRING));
    }
}

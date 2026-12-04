package io.Yomicer.magicExpansion.items.misc.baitbag;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BaitBagAmountMathTest {

    @Test
    void externalTransferConservesBothLongBalancesAtCapacity() {
        var plan = BaitBagAmountMath.planExternal(Long.MAX_VALUE - 1, Long.MAX_VALUE, true);
        assertNotNull(plan);
        assertEquals(Long.MAX_VALUE, plan.stored());
        assertEquals(1L, plan.accepted());
        assertEquals(Long.MAX_VALUE - 1, plan.remaining());
    }

    @Test
    void externalIntSetterRejectsUnrepresentableOriginalBalanceEvenIfRemainderFits() {
        assertNull(BaitBagAmountMath.planExternal(0, (long) Integer.MAX_VALUE + 1, false));
        assertNull(BaitBagAmountMath.planExternal(Long.MAX_VALUE - 1, (long) Integer.MAX_VALUE + 3, false));
        var plan = BaitBagAmountMath.planExternal(Long.MAX_VALUE - 1, Integer.MAX_VALUE, false);
        assertNotNull(plan);
        assertEquals(Integer.MAX_VALUE - 1L, plan.remaining());
        assertEquals(1L, plan.accepted());
    }

    @Test
    void externalTransferRejectsMalformedOrFullBalances() {
        assertNull(BaitBagAmountMath.planExternal(-1, 1, true));
        assertNull(BaitBagAmountMath.planExternal(0, -1, true));
        assertNull(BaitBagAmountMath.planExternal(0, 0, true));
        assertNull(BaitBagAmountMath.planExternal(Long.MAX_VALUE, 1, true));
    }

    @Test
    void ordinaryDepositIsAcceptedExactly() {
        var result = BaitBagAmountMath.deposit(100L, 64);
        assertEquals(164L, result.stored());
        assertEquals(64, result.accepted());
        assertEquals(0, result.remainder());
    }

    @Test
    void nearLongMaximumReturnsTheUnacceptedRemainder() {
        var result = BaitBagAmountMath.deposit(Long.MAX_VALUE - 3L, 10);
        assertEquals(Long.MAX_VALUE, result.stored());
        assertEquals(3, result.accepted());
        assertEquals(7, result.remainder());
    }

    @Test
    void fullBagDoesNotConsumeTheOfferedStack() {
        var result = BaitBagAmountMath.deposit(Long.MAX_VALUE, 64);
        assertEquals(Long.MAX_VALUE, result.stored());
        assertEquals(0, result.accepted());
        assertEquals(64, result.remainder());
    }

    @Test
    void legacyNegativeStoredCountsAreTreatedAsZeroForNewDeposits() {
        var result = BaitBagAmountMath.deposit(-50L, 8);
        assertEquals(8L, result.stored());
        assertEquals(8, result.accepted());
        assertEquals(0, result.remainder());
    }

    @Test
    void nonpositiveOffersDoNothing() {
        assertEquals(0, BaitBagAmountMath.deposit(10L, 0).accepted());
        assertEquals(0, BaitBagAmountMath.deposit(10L, -1).accepted());
    }
}

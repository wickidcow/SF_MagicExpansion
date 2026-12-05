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
    void malformedNegativeCountsRefuseDepositsWithoutChangingTheBalance() {
        for (long stored : new long[]{-1, -2, Integer.MIN_VALUE, Long.MIN_VALUE}) {
            for (int offered : new int[]{1, 64, Integer.MAX_VALUE}) {
                var result = BaitBagAmountMath.deposit(stored, offered);
                assertEquals(stored, result.stored());
                assertEquals(0, result.accepted());
                assertEquals(offered, result.remainder());
            }
        }
    }

    @Test
    void typedBalancesDistinguishAbsentLegacyWideAndMalformedValues() {
        assertEquals(0L, BaitBagAmountMath.readStored(false, null, null));
        assertEquals(0L, BaitBagAmountMath.readStored(true, 0L, null));
        assertEquals(Integer.MAX_VALUE, BaitBagAmountMath.readStored(true, null, Integer.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, BaitBagAmountMath.readStored(true, Long.MAX_VALUE, null));
        assertEquals(Long.MIN_VALUE, BaitBagAmountMath.readStored(true, Long.MIN_VALUE, null));
        assertEquals(Integer.MIN_VALUE, BaitBagAmountMath.readStored(true, null, Integer.MIN_VALUE));
        assertEquals(-1L, BaitBagAmountMath.readStored(true, null, null));
        assertEquals(-1L, BaitBagAmountMath.readStored(true, 0L, 0));
        assertEquals(-1L, BaitBagAmountMath.readStored(false, 1L, null));
    }

    @Test
    void portableWithdrawalPreservesHistoricalIntegerDestinationAndLongSource() {
        var plan = BaitBagAmountMath.planPortable(Integer.MAX_VALUE - 2L, true,
                Long.MAX_VALUE, Long.MAX_VALUE, false);
        assertNotNull(plan);
        assertEquals(Integer.MAX_VALUE, plan.stored());
        assertEquals(2L, plan.accepted());
        assertEquals(Long.MAX_VALUE - 2L, plan.remaining());
    }

    @Test
    void portableWithdrawalPreservesIntegerSourceAndRejectsMalformedBalances() {
        var plan = BaitBagAmountMath.planPortable(Long.MAX_VALUE - 3L, false,
                Integer.MAX_VALUE, Long.MAX_VALUE, true);
        assertNotNull(plan);
        assertEquals(Long.MAX_VALUE, plan.stored());
        assertEquals(3L, plan.accepted());
        assertEquals(Integer.MAX_VALUE - 3L, plan.remaining());
        assertNull(BaitBagAmountMath.planPortable(0, false, Integer.MAX_VALUE + 1L, Long.MAX_VALUE, true));
        assertNull(BaitBagAmountMath.planPortable(0, false, 10L, 9L, false));
        assertNull(BaitBagAmountMath.planPortable(-1, false, 10L, 10L, false));
        assertNull(BaitBagAmountMath.planPortable(Integer.MAX_VALUE, true, 1L, 1L, true));
        assertNull(BaitBagAmountMath.planPortable(0, false, 0L, 1L, false));
    }

    @Test
    void nonpositiveOffersDoNothing() {
        assertEquals(0, BaitBagAmountMath.deposit(10L, 0).accepted());
        assertEquals(0, BaitBagAmountMath.deposit(10L, -1).accepted());
    }
}

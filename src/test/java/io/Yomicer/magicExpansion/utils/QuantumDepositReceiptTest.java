package io.Yomicer.magicExpansion.utils;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class QuantumDepositReceiptTest {
    private static final class Fake implements QuantumDepositReceipt.Port {
        long amount;
        final long limit;
        final boolean voidExcess;
        int calls;
        int syncs;
        int mode;

        Fake(long amount, long limit, boolean voidExcess) {
            this.amount = amount;
            this.limit = limit;
            this.voidExcess = voidExcess;
        }

        @Override public int insert(int batch) throws ReflectiveOperationException {
            calls++;
            if (mode == 1) throw new ReflectiveOperationException("before mutation");
            int stored = (int) Math.min((long) batch, limit - amount);
            if (mode == 3) stored = Math.max(0, stored - 1);
            if (mode == 7) return batch;
            amount += stored;
            if (mode == 2) throw new ReflectiveOperationException("after mutation");
            if (mode == 8) throw new LinkageError("after mutation");
            if (mode == 4) return -1;
            if (mode == 5) return batch;
            return voidExcess ? 0 : batch - stored;
        }

        @Override public long amount() { return amount; }

        @Override public void sync() throws ReflectiveOperationException {
            syncs++;
            if (mode == 6) throw new ReflectiveOperationException("sync failed");
        }
    }

    private static final class BulkFake implements QuantumDepositReceipt.BulkPort {
        long amount;
        final long limit;
        final boolean voidExcess;
        int calls;
        int verifies;
        int fault;
        BulkFake(long amount, long limit, boolean voidExcess) {
            this.amount = amount;
            this.limit = limit;
            this.voidExcess = voidExcess;
        }
        @Override public long insert(long offered) throws ReflectiveOperationException {
            calls++;
            if (fault == 1) throw new ReflectiveOperationException("before write");
            if (fault == 2) return offered;
            long stored = Math.min(offered, limit - amount);
            if (fault == 3) stored--;
            amount += stored;
            if (fault == 4) throw new ReflectiveOperationException("after write");
            if (fault == 5) return -1L;
            if (fault == 6) return offered;
            return voidExcess ? 0L : offered - stored;
        }
        @Override public long amount() { return amount; }
        @Override public void verifySync() throws ReflectiveOperationException {
            verifies++;
            if (fault == 7) throw new ReflectiveOperationException("missing sync receipt");
        }
    }

    @Test void bulkLongOfferIsOneCallAndPreservesExactPartialAndVoid() {
        long huge = 1_374_252_095_126_592L;
        var full = new BulkFake(90L, Long.MAX_VALUE, false);
        assertEquals(0L, QuantumDepositReceipt.depositBulk(huge, 90L, Long.MAX_VALUE, false, true, full));
        assertEquals(90L + huge, full.amount);
        assertEquals(1, full.calls);
        assertEquals(1, full.verifies);
        var partial = new BulkFake(90L, 100L, false);
        assertEquals(huge - 10L, QuantumDepositReceipt.depositBulk(huge, 90L, 100L, false, false, partial));
        assertEquals(100L, partial.amount);
        assertEquals(1, partial.calls);
        var reject = new BulkFake(90L, 100L, false);
        assertEquals(huge, QuantumDepositReceipt.depositBulk(huge, 90L, 100L, false, true, reject));
        assertEquals(0, reject.calls);
        var voided = new BulkFake(Long.MAX_VALUE - 2L, Long.MAX_VALUE, true);
        assertEquals(0L, QuantumDepositReceipt.depositBulk(huge, Long.MAX_VALUE - 2L,
                Long.MAX_VALUE, true, true, voided));
        assertEquals(Long.MAX_VALUE, voided.amount);
        assertEquals(1, voided.calls);
    }

    @Test void bulkFaultNeverRetriesOrTreatsMutationAsRefusal() {
        for (int fault : new int[]{1, 3, 4, 5, 6, 7}) {
            var p = new BulkFake(10L, 100L, false);
            p.fault = fault;
            assertThrows(QuantumDepositReceipt.Uncertain.class,
                    () -> QuantumDepositReceipt.depositBulk(20L, 10L, 100L, false, true, p));
            assertEquals(1, p.calls);
        }
        var p = new BulkFake(10L, 100L, false);
        p.fault = 2;
        assertEquals(20L, QuantumDepositReceipt.depositBulk(20L, 10L, 100L, false, true, p));
        assertEquals(10L, p.amount);
        assertEquals(1, p.calls);
        assertEquals(0, p.verifies);
    }

    @Test void exactCapacityRejectsWithoutInvocation() {
        var p = new Fake(95, 100, false);
        assertEquals(20, QuantumDepositReceipt.deposit(20, 95, 100, false, true, p));
        assertEquals(95, p.amount);
        assertEquals(0, p.calls);
        assertEquals(0, p.syncs);
    }

    @Test void ordinaryPartialReceiptAndConfiguredVoid() {
        var p = new Fake(95, 100, false);
        assertEquals(15, QuantumDepositReceipt.deposit(20, 95, 100, false, false, p));
        assertEquals(100, p.amount);
        assertEquals(1, p.syncs);
        var v = new Fake(95, 100, true);
        assertEquals(0, QuantumDepositReceipt.deposit(20, 95, 100, true, true, v));
        assertEquals(100, v.amount);
    }

    @Test void longBatchAndTrueUnchangedRefusal() {
        var p = new Fake(1, Long.MAX_VALUE, false);
        long offer = (long) Integer.MAX_VALUE + 5L;
        assertEquals(0, QuantumDepositReceipt.deposit(offer, 1, Long.MAX_VALUE, false, true, p));
        assertEquals(offer + 1, p.amount);
        assertEquals(2, p.calls);
        assertEquals(1, p.syncs);
        var refused = new Fake(10, 100, false);
        refused.mode = 7;
        assertEquals(20, QuantumDepositReceipt.deposit(20, 10, 100, false, true, refused));
        assertEquals(10, refused.amount);
        assertEquals(0, refused.syncs);
    }

    @Test void allUncertainPathsThrowInsteadOfReportingAnUnchangedSource() {
        for (int mode = 1; mode <= 6; mode++) {
            var p = new Fake(10, 100, false);
            p.mode = mode;
            var failure = assertThrows(QuantumDepositReceipt.Uncertain.class,
                    () -> QuantumDepositReceipt.deposit(20, 10, 100, false, true, p));
            assertTrue(failure.getMessage().contains("initial=10"));
            assertEquals(mode == 1 ? 10L : mode == 3 ? 29L : 30L, p.amount);
            assertEquals(1, p.calls);
            assertEquals(mode == 6 ? 1 : 0, p.syncs);
        }
        var linked = new Fake(10, 100, false);
        linked.mode = 8;
        assertThrows(QuantumDepositReceipt.Uncertain.class,
                () -> QuantumDepositReceipt.deposit(20, 10, 100, false, true, linked));
        assertEquals(30L, linked.amount);
        assertEquals(1, linked.calls);
    }
}

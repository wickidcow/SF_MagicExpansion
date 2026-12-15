package io.Yomicer.magicExpansion.utils;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class InterruptedQuantumWriteTest {
    private static final class Owner implements QuantumDepositReceipt.InterruptedWrite {
        long current;
        String saved;
        boolean stale, ignore, drift, fail;
        int syncs;

        Owner(long current, String saved) {
            this.current = current;
            this.saved = saved;
        }

        @Override public long currentAmount() {
            if (stale) throw new IllegalStateException("lost owner");
            return current;
        }

        @Override public String storedAmount() {
            return saved;
        }

        @Override public void syncExisting() throws ReflectiveOperationException {
            syncs++;
            if (fail) throw new ReflectiveOperationException("sync failed");
            if (!ignore) saved = Long.toString(current);
            if (drift) current++;
        }
    }

    @Test void missingReturnAfterMutationOrMetadataSubmissionReassertsOneAbsoluteState() throws Exception {
        for (String record : new String[]{"10", "30"}) {
            Owner owner = new Owner(30, record);
            assertEquals(0, QuantumDepositReceipt.reconcile(20, 10, 100, false, true, "10", owner));
            assertEquals("30", owner.saved);
            assertEquals(30, owner.current);
            assertEquals(1, owner.syncs);
        }
        Owner full = new Owner(Long.MAX_VALUE, "10");
        assertEquals(10, QuantumDepositReceipt.reconcile(
                Long.MAX_VALUE, 10, Long.MAX_VALUE, false, false, "10", full));
        assertEquals(Long.toString(Long.MAX_VALUE), full.saved);
        assertEquals(1, full.syncs);
    }

    @Test void neverInfersVoidDisposalOrPartialExactOutput() {
        for (boolean exact : new boolean[]{true, false}) {
            Owner owner = new Owner(15, "10");
            assertThrows(IllegalStateException.class, () ->
                    QuantumDepositReceipt.reconcile(20, 10, 15, true, exact, "10", owner));
            assertEquals(0, owner.syncs);
        }
        for (long observed : new long[]{9, 10, 29, 31, 100, Long.MAX_VALUE}) {
            Owner owner = new Owner(observed, "10");
            assertThrows(IllegalStateException.class, () ->
                    QuantumDepositReceipt.reconcile(20, 10, 100, false, true, "10", owner));
            assertEquals(0, owner.syncs);
        }
    }

    @Test void neverRepairsConflictingOrUnreadableMetadata() {
        for (String record : new String[]{null, "", "1e1", "010", "20", "31"}) {
            Owner owner = new Owner(30, record);
            assertThrows(IllegalStateException.class, () ->
                    QuantumDepositReceipt.reconcile(20, 10, 100, false, false, "10", owner));
            owner.saved = "30";
            assertThrows(IllegalStateException.class, () ->
                    QuantumDepositReceipt.reconcile(20, 10, 100, false, false, record, owner));
            assertEquals(0, owner.syncs);
        }
    }

    @Test void noRetryAfterOwnershipLossOrFailedReadback() {
        for (int fault = 0; fault < 4; fault++) {
            Owner owner = new Owner(30, "10");
            owner.stale = fault == 0;
            owner.ignore = fault == 1;
            owner.drift = fault == 2;
            owner.fail = fault == 3;
            assertThrows(Exception.class, () ->
                    QuantumDepositReceipt.reconcile(20, 10, 100, false, false, "10", owner));
            assertEquals(owner.stale ? 0 : 1, owner.syncs);
        }
    }

    @Test void intOnlyStorageNeverStartsAnUnboundedOffer() {
        QuantumDepositReceipt.Port legacy = new QuantumDepositReceipt.Port() {
            @Override public int insert(int batch) { throw new AssertionError("oversized batch"); }
            @Override public long amount() { throw new AssertionError("unexpected lookup"); }
            @Override public void sync() { throw new AssertionError("unexpected write"); }
        };
        assertEquals(Long.MAX_VALUE, QuantumDepositReceipt.deposit(
                Long.MAX_VALUE, 0, Long.MAX_VALUE, false, true, legacy));
    }
}

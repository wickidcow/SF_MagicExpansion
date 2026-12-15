package io.Yomicer.magicExpansion.utils;

/** Validates cache-level insertion receipts; it never guesses a rollback after a write. */
final class QuantumDepositReceipt {
    private QuantumDepositReceipt() {}

    interface Port {
        int insert(int batch) throws ReflectiveOperationException;
        long amount() throws ReflectiveOperationException;
        void sync() throws ReflectiveOperationException;
    }

    /** The long API performs its own sync; verification must not write again. */
    interface BulkPort {
        long insert(long offered) throws ReflectiveOperationException;
        long amount() throws ReflectiveOperationException;
        void verifySync() throws ReflectiveOperationException;
    }

    /**
     * Available only while the original cache monitor is held. There is deliberately
     * no insert, balance setter or rollback operation on this interface.
     */
    interface InterruptedWrite {
        long currentAmount() throws ReflectiveOperationException;
        String storedAmount();
        void syncExisting() throws ReflectiveOperationException;
    }

    /**
     * A lost return from Networks can be settled only for the one physically provable
     * transition. No conclusion can be drawn from an unchanged, voided or unexpected
     * balance. This is never called with a new cache or after a restart.
     */
    static long reconcile(long offered, long initial, long limit, boolean voidExcess, boolean exact,
                          String baseline, InterruptedWrite owner) throws ReflectiveOperationException {
        if (offered <= 0 || initial < 0 || limit <= initial || !Long.toString(initial).equals(baseline)
                || ((exact || voidExcess) && offered > limit - initial)) {
            throw new IllegalStateException("No unambiguous Quantum admission");
        }
        long stored = Math.min(offered, limit - initial);
        long expected = initial + stored;
        String after = Long.toString(expected);
        long observed = owner.currentAmount();
        String recorded = owner.storedAmount();
        if (observed != expected || !(baseline.equals(recorded) || after.equals(recorded))) {
            throw new IllegalStateException("Unconfirmed Quantum balance " + observed + " with record " + recorded);
        }
        // setData can fail between its cache update and submitting the storage write.
        // Re-submit the same absolute state once, even if the in-memory key matches.
        owner.syncExisting();
        if (owner.currentAmount() != expected || !after.equals(owner.storedAmount())) {
            throw new IllegalStateException("Quantum recovery readback failed");
        }
        return offered - stored;
    }

    static final class Uncertain extends IllegalStateException {
        Uncertain(long offered, long initial, long lastConfirmed, long confirmedAccepted, Throwable cause) {
            super("offered=" + offered + ", initial=" + initial + ", lastConfirmed=" + lastConfirmed
                    + ", confirmedAccepted=" + confirmedAccepted, cause);
        }
    }

    /** A long offer is invoked at most once; an uncertain result is never replayed via the int API. */
    static long depositBulk(long offered, long initial, long limit, boolean voidExcess,
                            boolean exact, BulkPort port) {
        if (offered <= 0L) return 0L;
        if (initial < 0L || limit < initial || (exact && !voidExcess && offered > limit - initial)) {
            return offered;
        }
        long confirmed = initial;
        long accepted = 0L;
        try {
            long remaining = port.insert(offered);
            long observed = port.amount();
            if (remaining < 0L || remaining > offered) {
                throw new IllegalStateException("Invalid bulk insertion remainder: " + remaining);
            }
            long admitted = offered - remaining;
            long free = limit - initial;
            if ((!voidExcess && admitted > free) || observed != initial + Math.min(admitted, free)) {
                throw new IllegalStateException("Bulk receipt disagrees with live cache amount: " + observed);
            }
            confirmed = observed;
            accepted = admitted;
            if ((exact || voidExcess) && remaining != 0L && remaining != offered) {
                throw new IllegalStateException("Partial receipt for exact or void bulk admission");
            }
            if (accepted != 0L) port.verifySync();
            return remaining;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            throw new Uncertain(offered, initial, confirmed, accepted, failure);
        }
    }

    /** Returns a proven remainder, or throws once a mutating call has an uncertain outcome. */
    static long deposit(long offered, long initial, long limit, boolean voidExcess, boolean exact, Port port) {
        if (offered <= 0L) return 0L;
        if (initial < 0L || limit < initial || (exact && !voidExcess && offered > limit - initial)) {
            return offered;
        }
        // Bound synchronous work on older int-only integrations. Modern Networks
        // handles the entire long range in one call. Never begin an oversized split.
        if (offered > 64L * Integer.MAX_VALUE) return offered;
        long remaining = offered;
        long confirmed = initial;
        try {
            while (remaining > 0L) {
                int batch = (int) Math.min(remaining, Integer.MAX_VALUE);
                int leftover = port.insert(batch);
                long observed = port.amount();
                if (leftover < 0 || leftover > batch) {
                    throw new IllegalStateException("Invalid insertion remainder: " + leftover);
                }
                long accepted = (long) batch - leftover;
                long free = limit - confirmed;
                if ((!voidExcess && accepted > free) || observed != confirmed + Math.min(accepted, free)) {
                    throw new IllegalStateException("Insertion receipt disagrees with live cache amount: " + observed);
                }
                confirmed = observed;
                remaining -= accepted;
                if (exact && leftover != 0) {
                    if (remaining == offered) return offered;
                    throw new IllegalStateException("Partial acceptance during exact production");
                }
                if (leftover != 0) break;
            }
            if (remaining != offered) port.sync();
            return remaining;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            throw new Uncertain(offered, initial, confirmed, offered - remaining, failure);
        }
    }
}

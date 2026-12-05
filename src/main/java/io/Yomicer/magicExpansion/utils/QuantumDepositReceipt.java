package io.Yomicer.magicExpansion.utils;

/** Validates cache-level insertion receipts; it never guesses a rollback after a write. */
final class QuantumDepositReceipt {
    private QuantumDepositReceipt() {}

    interface Port {
        int insert(int batch) throws ReflectiveOperationException;
        long amount() throws ReflectiveOperationException;
        void sync() throws ReflectiveOperationException;
    }

    static final class Uncertain extends IllegalStateException {
        Uncertain(long offered, long initial, long lastConfirmed, long confirmedAccepted, Throwable cause) {
            super("offered=" + offered + ", initial=" + initial + ", lastConfirmed=" + lastConfirmed
                    + ", confirmedAccepted=" + confirmedAccepted, cause);
        }
    }

    /** Returns a proven remainder, or throws once a mutating call has an uncertain outcome. */
    static long deposit(long offered, long initial, long limit, boolean voidExcess, boolean exact, Port port) {
        if (offered <= 0L) return 0L;
        if (initial < 0L || limit < initial || (exact && !voidExcess && offered > limit - initial)) {
            return offered;
        }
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

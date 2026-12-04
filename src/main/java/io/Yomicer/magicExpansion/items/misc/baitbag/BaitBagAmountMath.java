package io.Yomicer.magicExpansion.items.misc.baitbag;

/** Overflow-safe accounting for ordinary lure deposits into a Lure Bag. */
final class BaitBagAmountMath {
    private BaitBagAmountMath() {}

    static Transfer deposit(long current, int offered) {
        long safeCurrent = Math.max(0L, current);
        if (offered <= 0 || safeCurrent >= Long.MAX_VALUE) {
            return new Transfer(safeCurrent, 0, Math.max(0, offered));
        }

        long free = Long.MAX_VALUE - safeCurrent;
        int accepted = (int) Math.min((long) offered, free);
        return new Transfer(safeCurrent + accepted, accepted, offered - accepted);
    }

    /** Plan an external debit without narrowing a historical long balance through an int-only API. */
    static ExternalTransfer planExternal(long stored, long available, boolean longSetter) {
        if (stored < 0 || available <= 0) return null;
        long accepted = Math.min(available, Long.MAX_VALUE - stored);
        if (accepted <= 0) return null;
        long remaining = available - accepted;
        if (!longSetter && (available > Integer.MAX_VALUE || remaining > Integer.MAX_VALUE)) return null;
        return new ExternalTransfer(stored + accepted, accepted, remaining);
    }

    record ExternalTransfer(long stored, long accepted, long remaining) {}

    record Transfer(long stored, int accepted, int remainder) {}
}

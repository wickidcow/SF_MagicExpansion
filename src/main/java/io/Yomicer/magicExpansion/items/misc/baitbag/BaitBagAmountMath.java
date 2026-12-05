package io.Yomicer.magicExpansion.items.misc.baitbag;

/** Overflow-safe accounting for ordinary lure deposits into a Lure Bag. */
final class BaitBagAmountMath {
    private BaitBagAmountMath() {}

    static Transfer deposit(long current, int offered) {
        if (current < 0 || offered <= 0 || current == Long.MAX_VALUE) {
            return new Transfer(current, 0, Math.max(0, offered));
        }

        long free = Long.MAX_VALUE - current;
        int accepted = (int) Math.min((long) offered, free);
        return new Transfer(current + accepted, accepted, offered - accepted);
    }

    /** Missing is zero; an unreadable, contradictory or negative typed value is not empty. */
    static long readStored(boolean present, Long wide, Integer legacy) {
        if (!present) return wide == null && legacy == null ? 0L : -1L;
        if ((wide == null) == (legacy == null)) return -1L;
        return wide != null ? wide : legacy.longValue();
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

    /** Plan a portable debit without changing either stored primitive type. */
    static ExternalTransfer planPortable(long stored, boolean legacyDestination,
                                         long available, long limit, boolean legacySource) {
        long capacity = legacyDestination ? Integer.MAX_VALUE : Long.MAX_VALUE;
        if (stored < 0 || stored >= capacity || available <= 0 || limit < available
                || (legacySource && available > Integer.MAX_VALUE)) return null;
        long accepted = Math.min(available, capacity - stored);
        return new ExternalTransfer(stored + accepted, accepted, available - accepted);
    }

    record ExternalTransfer(long stored, long accepted, long remaining) {}

    record Transfer(long stored, int accepted, int remainder) {}
}

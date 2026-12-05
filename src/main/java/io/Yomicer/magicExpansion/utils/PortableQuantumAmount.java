package io.Yomicer.magicExpansion.utils;

import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Changes only the existing typed amount field in a detached portable storage compound. */
final class PortableQuantumAmount {
    private PortableQuantumAmount() {
    }

    static boolean apply(PersistentDataContainer raw, NetworkStorage.QuantumCache cache, long offered) {
        return offered > 0L && deposit(raw, cache, offered, true) == 0L;
    }

    /** Returns the unaccepted quantity. Partial deposits never void excess. */
    static long applyPartial(PersistentDataContainer raw, NetworkStorage.QuantumCache cache, long offered) {
        return offered <= 0L ? 0L : deposit(raw, cache, offered, false);
    }

    private static long deposit(PersistentDataContainer raw, NetworkStorage.QuantumCache cache,
                                long offered, boolean exact) {
        boolean primary = raw.has(NetworkStorage.AMOUNT);
        boolean alternate = raw.has(NetworkStorage.AMOUNT3);
        if (primary == alternate) {
            return offered;
        }
        NamespacedKey key = primary ? NetworkStorage.AMOUNT : NetworkStorage.AMOUNT3;
        boolean legacy = raw.has(key, PersistentDataType.INTEGER);
        long current;
        if (legacy) {
            Integer value = raw.get(key, PersistentDataType.INTEGER);
            if (value == null) {
                return offered;
            }
            current = value.longValue();
        } else if (raw.has(key, PersistentDataType.LONG)) {
            Long value = raw.get(key, PersistentDataType.LONG);
            if (value == null) {
                return offered;
            }
            current = value;
        } else {
            return offered;
        }
        long limit = cache.getLimitLong();
        if (current != cache.getAmountLong() || current < 0L || limit < current || offered <= 0L) {
            return offered;
        }
        long free = limit - current;
        if (exact && !cache.isVoidExcess() && offered > free) {
            return offered;
        }
        long after = current + Math.min(offered, free);
        if (legacy && after > Integer.MAX_VALUE) {
            // Do not silently upgrade or wrap a historical integer field.
            return offered;
        }
        if (after != current) {
            if (legacy) {
                raw.set(key, PersistentDataType.INTEGER, (int) after);
            } else {
                raw.set(key, PersistentDataType.LONG, after);
            }
            cache.setAmount(after);
        }
        return exact && cache.isVoidExcess() ? 0L : offered - (after - current);
    }
}

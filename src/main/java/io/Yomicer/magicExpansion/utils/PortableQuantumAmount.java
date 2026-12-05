package io.Yomicer.magicExpansion.utils;

import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Changes only the existing typed amount field in a detached portable storage compound. */
final class PortableQuantumAmount {
    private PortableQuantumAmount() {
    }

    static boolean apply(PersistentDataContainer raw, NetworkStorage.QuantumCache cache, long offered) {
        boolean primary = raw.has(NetworkStorage.AMOUNT);
        boolean alternate = raw.has(NetworkStorage.AMOUNT3);
        if (primary == alternate) {
            return false;
        }
        NamespacedKey key = primary ? NetworkStorage.AMOUNT : NetworkStorage.AMOUNT3;
        boolean legacy = raw.has(key, PersistentDataType.INTEGER);
        long current;
        if (legacy) {
            Integer value = raw.get(key, PersistentDataType.INTEGER);
            if (value == null) {
                return false;
            }
            current = value.longValue();
        } else if (raw.has(key, PersistentDataType.LONG)) {
            Long value = raw.get(key, PersistentDataType.LONG);
            if (value == null) {
                return false;
            }
            current = value;
        } else {
            return false;
        }
        long limit = cache.getLimitLong();
        if (current != cache.getAmountLong() || current < 0L || limit < current || offered <= 0L) {
            return false;
        }
        long free = limit - current;
        if (!cache.isVoidExcess() && offered > free) {
            return false;
        }
        long after = current + Math.min(offered, free);
        if (legacy && after > Integer.MAX_VALUE) {
            // Do not silently upgrade or wrap a historical integer field.
            return false;
        }
        if (after != current) {
            if (legacy) {
                raw.set(key, PersistentDataType.INTEGER, (int) after);
            } else {
                raw.set(key, PersistentDataType.LONG, after);
            }
            cache.setAmount(after);
        }
        return true;
    }
}

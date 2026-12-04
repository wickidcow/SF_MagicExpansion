package io.Yomicer.magicExpansion.items.misc.baitbag;

import java.util.function.IntPredicate;

/** Admission rules only; never rewrite an ambiguous identity or unreadable payload. */
final class BaitBagAdmission {
    private BaitBagAdmission() {}

    static int uniqueSlot(int size, IntPredicate matches) {
        int found = -1;
        for (int slot = 0; slot < size; slot++) {
            if (!matches.test(slot)) continue;
            if (found >= 0) return -1;
            found = slot;
        }
        return found;
    }

    static boolean canShift(int bagSlot, int sourceSlot, int size) {
        return bagSlot >= 0 && bagSlot < size && sourceSlot >= 0
                && sourceSlot < size && bagSlot != sourceSlot;
    }

    static boolean canInsert(boolean inputKeyPresent, boolean nestedBag) {
        return !inputKeyPresent && !nestedBag;
    }
}

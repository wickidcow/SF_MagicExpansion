package io.Yomicer.magicExpansion.items.misc.baitbag;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BaitBagAdmissionTest {
    @Test
    void uniqueIdentityResolvesPhysicalHandAndOffhand() {
        assertEquals(4, BaitBagAdmission.uniqueSlot(41, slot -> slot == 4));
        assertEquals(40, BaitBagAdmission.uniqueSlot(41, slot -> slot == 40));
    }

    @Test
    void missingAndDuplicateIdentitiesRefuseResolution() {
        assertEquals(-1, BaitBagAdmission.uniqueSlot(41, slot -> false));
        assertEquals(-1, BaitBagAdmission.uniqueSlot(41, slot -> slot == 4 || slot == 40));
    }

    @Test
    void refusesSelfShiftAndOutOfRangeSource() {
        assertFalse(BaitBagAdmission.canShift(4, 4, 41));
        assertFalse(BaitBagAdmission.canShift(40, 40, 41));
        assertFalse(BaitBagAdmission.canShift(4, -1, 41));
        assertFalse(BaitBagAdmission.canShift(4, 41, 41));
        assertFalse(BaitBagAdmission.canShift(-1, 4, 41));
        assertTrue(BaitBagAdmission.canShift(40, 4, 41));
        assertTrue(BaitBagAdmission.canShift(4, 40, 41));
    }

    @Test
    void rawKeyPresenceAndNestedBagsRefuseInsertion() {
        assertFalse(BaitBagAdmission.canInsert(true, false));
        assertFalse(BaitBagAdmission.canInsert(false, true));
        assertFalse(BaitBagAdmission.canInsert(true, true));
        assertTrue(BaitBagAdmission.canInsert(false, false));
    }
}

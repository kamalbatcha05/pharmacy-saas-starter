package com.pharmacysaas.medicine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MedicineUnitsTest {
    @Test
    void extractsTabletCountFromPackSize() {
        assertEquals(30, MedicineUnits.unitsPerPack("Tablet", "Strip of 30 tablets"));
        assertEquals(10, MedicineUnits.unitsPerPack("Tablets", "10 tablets"));
        assertEquals(10, MedicineUnits.unitsPerPack("Tablet", "Strip of 10's"));
    }

    @Test
    void defaultsToOneForNonTabletProductsAndUnspecifiedPackSize() {
        assertEquals(1, MedicineUnits.unitsPerPack("Syrup", "100 ml"));
        assertEquals(1, MedicineUnits.unitsPerPack("Tablet", null));
    }
}

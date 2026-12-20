package com.pharmacysaas.pos;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PosPricingTest {
    @Test
    void stripUsesFullPackPriceAndTabletUsesDividedPrice() {
        BigDecimal stripPrice = new BigDecimal("30.00");

        assertEquals(new BigDecimal("30.00"),
                PosService.pricePerSaleUnit(stripPrice, "STRIP", 10));
        assertEquals(new BigDecimal("3.0000"),
                PosService.pricePerSaleUnit(stripPrice, "TABLET", 10));
    }
}

package com.pharmacysaas.inventory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class InventoryImportHeadersTest {
    @Test
    void mapsSupplierSpreadsheetLabelsToInventoryFields() {
        assertEquals("serial_no", InventoryImportService.canonicalHeader("S No"));
        assertEquals("product_name", InventoryImportService.canonicalHeader("Medicine Name"));
        assertEquals("expiry_date", InventoryImportService.canonicalHeader("Expiry Date"));
        assertEquals("purchase_price", InventoryImportService.canonicalHeader("Buying Price"));
        assertEquals("selling_price", InventoryImportService.canonicalHeader("Sell Price"));
        assertEquals("selling_price", InventoryImportService.canonicalHeader("Price after GST"));
        assertEquals("gst_percent", InventoryImportService.canonicalHeader("GST%"));
        assertEquals("pack_size", InventoryImportService.canonicalHeader("Pack Size"));
        assertEquals("batch_number", InventoryImportService.canonicalHeader("Batch Number"));
        assertEquals("quantity", InventoryImportService.canonicalHeader("Quantity"));
    }

    @Test
    void ignoresUnrecognizedColumns() {
        assertNull(InventoryImportService.canonicalHeader("Supplier Notes"));
    }
}

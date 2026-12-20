ALTER TABLE medicines
    ADD COLUMN units_per_pack INTEGER NOT NULL DEFAULT 1
        CHECK (units_per_pack BETWEEN 1 AND 100000);

UPDATE medicines
SET units_per_pack = CASE
    WHEN lower(COALESCE(dosage_form, '')) LIKE '%tablet%' THEN COALESCE(
        (regexp_match(pack_size, '([0-9]+)\s*(tablets?|tabs?)', 'i'))[1]::INTEGER,
        (regexp_match(pack_size, '([0-9]+)\s*(?:[''’]s)?\s*$', 'i'))[1]::INTEGER,
        1
    )
    ELSE 1
END;

ALTER TABLE sale_items
    ADD COLUMN sale_unit VARCHAR(12) NOT NULL DEFAULT 'PACK'
        CHECK (sale_unit IN ('PACK', 'STRIP', 'TABLET')),
    ADD COLUMN units_per_sale INTEGER NOT NULL DEFAULT 1
        CHECK (units_per_sale BETWEEN 1 AND 100000);

UPDATE sale_items si
SET sale_unit = CASE WHEN m.units_per_pack > 1 THEN 'STRIP' ELSE 'PACK' END,
    units_per_sale = m.units_per_pack
FROM medicines m
WHERE m.id = si.medicine_id AND m.tenant_id = si.tenant_id;

ALTER TABLE sale_items
    ALTER COLUMN unit_price TYPE NUMERIC(12,4);

UPDATE stock_movements sm
SET quantity_delta = sm.quantity_delta * m.units_per_pack
FROM inventory_batches ib
JOIN medicines m ON m.id = ib.medicine_id AND m.tenant_id = ib.tenant_id
WHERE sm.batch_id = ib.id
  AND m.units_per_pack > 1;

UPDATE inventory_batches ib
SET quantity_received = ib.quantity_received * m.units_per_pack,
    available_quantity = ib.available_quantity * m.units_per_pack
FROM medicines m
WHERE m.id = ib.medicine_id AND m.tenant_id = ib.tenant_id
  AND m.units_per_pack > 1;

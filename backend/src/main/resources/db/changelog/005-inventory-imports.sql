CREATE TABLE inventory_imports (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    shop_id UUID NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    row_count INTEGER NOT NULL CHECK (row_count > 0),
    products_created INTEGER NOT NULL CHECK (products_created >= 0),
    batches_created INTEGER NOT NULL CHECK (batches_created > 0),
    units_received BIGINT NOT NULL CHECK (units_received > 0),
    imported_by UUID NOT NULL,
    imported_by_name VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (id, tenant_id),
    FOREIGN KEY (shop_id, tenant_id) REFERENCES shops(id, tenant_id)
);

CREATE INDEX idx_inventory_imports_tenant_created
    ON inventory_imports (tenant_id, created_at DESC);

CREATE TABLE inventory_import_items (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    import_id UUID NOT NULL,
    batch_id UUID NOT NULL,
    medicine_id UUID NOT NULL,
    spreadsheet_row INTEGER NOT NULL CHECK (spreadsheet_row > 1),
    product_name VARCHAR(220) NOT NULL,
    barcode VARCHAR(100) NOT NULL,
    batch_number VARCHAR(100) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    UNIQUE (import_id, spreadsheet_row),
    FOREIGN KEY (import_id, tenant_id) REFERENCES inventory_imports(id, tenant_id),
    FOREIGN KEY (batch_id) REFERENCES inventory_batches(id),
    FOREIGN KEY (medicine_id, tenant_id) REFERENCES medicines(id, tenant_id)
);

CREATE INDEX idx_inventory_import_items_import
    ON inventory_import_items (import_id, spreadsheet_row);

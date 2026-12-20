ALTER TABLE shops ADD COLUMN upi_vpa VARCHAR(100);

ALTER TABLE inventory_batches
    ADD CONSTRAINT uq_inventory_batch_sale_scope UNIQUE (id, tenant_id, shop_id, medicine_id);

CREATE TABLE sales (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    shop_id UUID NOT NULL,
    invoice_number VARCHAR(50) NOT NULL,
    customer_name VARCHAR(160),
    customer_phone VARCHAR(30),
    subtotal NUMERIC(12,2) NOT NULL CHECK (subtotal >= 0),
    tax_amount NUMERIC(12,2) NOT NULL CHECK (tax_amount >= 0),
    total_amount NUMERIC(12,2) NOT NULL CHECK (total_amount >= 0),
    payment_method VARCHAR(10) NOT NULL CHECK (payment_method IN ('CASH', 'UPI')),
    payment_status VARCHAR(10) NOT NULL CHECK (payment_status IN ('PAID', 'PENDING', 'CANCELLED')),
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (shop_id, invoice_number),
    UNIQUE (id, tenant_id, shop_id),
    FOREIGN KEY (shop_id, tenant_id) REFERENCES shops(id, tenant_id)
);

CREATE INDEX idx_sales_shop_created ON sales(tenant_id, shop_id, created_at DESC);

CREATE TABLE sale_items (
    id UUID PRIMARY KEY,
    sale_id UUID NOT NULL,
    tenant_id UUID NOT NULL,
    shop_id UUID NOT NULL,
    medicine_id UUID NOT NULL,
    batch_id UUID NOT NULL,
    product_name VARCHAR(220) NOT NULL,
    batch_number VARCHAR(100) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12,2) NOT NULL CHECK (unit_price > 0),
    gst_percent NUMERIC(5,2) NOT NULL CHECK (gst_percent >= 0),
    subtotal NUMERIC(12,2) NOT NULL CHECK (subtotal >= 0),
    tax_amount NUMERIC(12,2) NOT NULL CHECK (tax_amount >= 0),
    line_total NUMERIC(12,2) NOT NULL CHECK (line_total >= 0),
    FOREIGN KEY (sale_id, tenant_id, shop_id) REFERENCES sales(id, tenant_id, shop_id),
    FOREIGN KEY (medicine_id, tenant_id) REFERENCES medicines(id, tenant_id),
    FOREIGN KEY (batch_id, tenant_id, shop_id, medicine_id)
        REFERENCES inventory_batches(id, tenant_id, shop_id, medicine_id)
);

CREATE INDEX idx_sale_items_sale ON sale_items(sale_id);

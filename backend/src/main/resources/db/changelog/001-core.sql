CREATE TABLE tenants (
 id UUID PRIMARY KEY, name VARCHAR(160) NOT NULL, legal_name VARCHAR(200), gstin VARCHAR(15),
 status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE', created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE shops (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), name VARCHAR(160) NOT NULL,
 code VARCHAR(40) NOT NULL, address TEXT, phone VARCHAR(20), email VARCHAR(160),
 UNIQUE(tenant_id, code), UNIQUE(id, tenant_id)
);
CREATE TABLE app_users (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), email VARCHAR(190) NOT NULL,
 password_hash VARCHAR(100) NOT NULL, full_name VARCHAR(160) NOT NULL, active BOOLEAN NOT NULL DEFAULT true,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), UNIQUE(tenant_id,email), UNIQUE(id,tenant_id)
);
CREATE TABLE roles (id BIGSERIAL PRIMARY KEY, code VARCHAR(40) UNIQUE NOT NULL);
INSERT INTO roles(code) VALUES ('ADMIN'),('MANAGER'),('PHARMACIST'),('CASHIER');
CREATE TABLE user_roles (
 user_id UUID NOT NULL REFERENCES app_users(id), role_id BIGINT NOT NULL REFERENCES roles(id),
 PRIMARY KEY(user_id, role_id)
);
CREATE TABLE user_shop_access (
 user_id UUID NOT NULL REFERENCES app_users(id), shop_id UUID NOT NULL REFERENCES shops(id),
 PRIMARY KEY(user_id, shop_id)
);
CREATE TABLE manufacturers (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), name VARCHAR(180) NOT NULL,
 UNIQUE(tenant_id,name), UNIQUE(id,tenant_id)
);
CREATE TABLE medicines (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), manufacturer_id UUID,
 name VARCHAR(220) NOT NULL, generic_name VARCHAR(220), strength VARCHAR(80), dosage_form VARCHAR(80),
 pack_size VARCHAR(80), hsn_code VARCHAR(20), gst_percent NUMERIC(5,2) NOT NULL DEFAULT 0,
 prescription_required BOOLEAN NOT NULL DEFAULT false, active BOOLEAN NOT NULL DEFAULT true,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), UNIQUE(id,tenant_id),
 FOREIGN KEY(manufacturer_id,tenant_id) REFERENCES manufacturers(id,tenant_id)
);
CREATE INDEX idx_medicines_tenant_name ON medicines(tenant_id, lower(name));
CREATE TABLE medicine_barcodes (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), medicine_id UUID NOT NULL,
 barcode VARCHAR(100) NOT NULL, barcode_type VARCHAR(30) NOT NULL DEFAULT 'EAN13',
 UNIQUE(tenant_id,barcode), FOREIGN KEY(medicine_id,tenant_id) REFERENCES medicines(id,tenant_id)
);
CREATE TABLE suppliers (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), name VARCHAR(180) NOT NULL,
 gstin VARCHAR(15), phone VARCHAR(20), email VARCHAR(160), address TEXT, active BOOLEAN NOT NULL DEFAULT true,
 UNIQUE(id,tenant_id)
);
CREATE TABLE inventory_batches (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), shop_id UUID NOT NULL,
 medicine_id UUID NOT NULL, supplier_id UUID, batch_number VARCHAR(100) NOT NULL,
 manufacturing_date DATE, expiry_date DATE NOT NULL, purchase_price NUMERIC(12,2) NOT NULL,
 selling_price NUMERIC(12,2) NOT NULL, mrp NUMERIC(12,2) NOT NULL, gst_percent NUMERIC(5,2) NOT NULL,
 quantity_received INTEGER NOT NULL CHECK(quantity_received >= 0),
 available_quantity INTEGER NOT NULL CHECK(available_quantity >= 0),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 FOREIGN KEY(shop_id,tenant_id) REFERENCES shops(id,tenant_id),
 FOREIGN KEY(medicine_id,tenant_id) REFERENCES medicines(id,tenant_id),
 FOREIGN KEY(supplier_id,tenant_id) REFERENCES suppliers(id,tenant_id)
);
CREATE INDEX idx_batches_shop_medicine_expiry ON inventory_batches(tenant_id,shop_id,medicine_id,expiry_date);
CREATE TABLE stock_movements (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), shop_id UUID NOT NULL,
 batch_id UUID NOT NULL, movement_type VARCHAR(30) NOT NULL, quantity_delta INTEGER NOT NULL,
 reference_type VARCHAR(40), reference_id UUID, note TEXT, created_by UUID, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 FOREIGN KEY(batch_id) REFERENCES inventory_batches(id)
);
CREATE TABLE audit_logs (
 id UUID PRIMARY KEY, tenant_id UUID NOT NULL REFERENCES tenants(id), actor_user_id UUID,
 action VARCHAR(100) NOT NULL, entity_type VARCHAR(80), entity_id UUID, details JSONB,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

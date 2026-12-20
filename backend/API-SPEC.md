# API specification (v1)

Authenticated endpoints require a bearer access token. Tenant-user scope is derived from the authenticated identity. A Super Admin can select a tenant on explicitly supported read endpoints. This is a summary; Swagger UI at `/swagger-ui.html` is the generated API reference.

## Authentication
- `POST /api/v1/auth/login` — email/password; returns an access token and user.

## Tenant, workspace, and subscriptions
- `GET /api/v1/tenants` — Super Admin tenant list.
- `POST /api/v1/tenants` — Super Admin creates a tenant and its initial administrator.
- `GET /api/v1/workspace` — tenant workspace dashboard, shop subscription status, and inventory expiry insights.
- `GET /api/v1/workspace?tenantId={tenantId}` — Super Admin views a selected tenant workspace.
- `POST /api/v1/shops` — tenant admin creates a shop. A new shop has no subscription and remains locked until provisioned.
- `PUT /api/v1/shops/{shopId}/subscription` — Super Admin assigns/renews a single shop's plan and dates, or manually locks it. Expired and future-start subscriptions are locked automatically.
- `PUT /api/v1/shops/{shopId}/payment-settings` — Tenant Admin sets or clears the shop UPI VPA used for QR checkout.
- `GET /api/v1/users`, `POST /api/v1/users` — Tenant Admin lists and creates tenant users. Creation accepts `roles` as an array and optional `shopIds`; a single legacy `role` field is also accepted.
- `PUT /api/v1/users/{userId}` — update a tenant user's name, email, complete role list, and shop assignments.
- `DELETE /api/v1/users/{userId}` — permanently remove the user and their role/shop assignments. Self-deletion and removing/deleting the final tenant ADMIN are blocked.

Tenant users may have one or more of these roles: `ADMIN` (Tenant Admin), `SHOP_ADMIN` (Shop Admin), and `PHARMACIST`. `SUPERADMIN` is a separate platform account role. Role and account changes take effect for existing JWTs on their next request. Shop Admin and Pharmacist accounts must have one or more shop assignments; workspace, inventory, and POS operations are limited to those shops. Tenant Admin has tenant-wide shop access and is the only role that can create shops.

Each shop has its own subscription. Subscription status is `ACTIVE`, `LOCKED`, `EXPIRED`, `PENDING`, or `UNSUBSCRIBED`. The current inventory API rejects writes to locked shops and excludes their stock from shop-scoped inventory lists.

## Product and inventory endpoints
- `GET /api/v1/medicines?tenantId={tenantId}` — list products for the caller's tenant; Super Admin may provide a selected tenant.
- `POST /api/v1/medicines`, `GET /api/v1/medicines/{id}` — create or retrieve a tenant product. Creation requires tenant ADMIN; a barcode is generated when omitted.
- `GET /api/v1/medicines/barcode/{barcode}?shopId={shopId}` — look up a tenant barcode and eligible stock/FEFO price for an active shop.
- `POST /api/v1/inventory/batches` — receive a batch and record its stock movement; requires tenant ADMIN and an active subscribed shop.
- `GET /api/v1/inventory/batches?shopId={shopId}&tenantId={tenantId}` — list persistent batches for active shop(s) the caller can access; Super Admin may select a tenant.
- `GET /api/v1/inventory/batches/expiry?shopId={shopId}&tenantId={tenantId}&withinDays=90` — list eligible batches expiring in the requested period.
- `GET /api/v1/inventory/batches/imports/template` — download the `.xlsx` inventory template.
- `POST /api/v1/inventory/batches/imports` — multipart upload (`shopId`, `file`) for Tenant Admin. Creates missing products, receives one batch per row, records stock movements, and persists the successful upload history. The import is all-or-nothing; invalid rows reject the entire workbook.
- `GET /api/v1/inventory/batches/imports?tenantId={tenantId}&shopId={shopId}` — list successful uploads in the caller's tenant or a selected Super Admin tenant.
- `GET /api/v1/inventory/batches/imports/{importId}?tenantId={tenantId}` — view products/batches from one upload.

## Point of sale
- `POST /api/v1/pos/checkout` — Tenant Admin, assigned Shop Admin, or assigned Pharmacist checks out a cart. Accepts `shopId`, `items` (`medicineId`, `quantity`, `saleUnit`=`PACK`, `STRIP`, or `TABLET`, optional `batchId`), optional `customerName`/`customerPhone`, and `paymentMethod` (`CASH` or `UPI`). Tablet medicines with `unitsPerPack > 1` can be sold as a whole strip or individual tablets; tablet price is the strip selling price divided by `unitsPerPack`. `PACK` is used for products without tablet-level units. If a batch ID is provided, the API validates and deducts from that batch; otherwise it allocates eligible batches FEFO. Sale lines/prices/tax, stock deduction, and stock movements are committed in one transaction. Batch selling prices are treated as GST-inclusive.
- `GET /api/v1/pos/sales?shopId={shopId}` — list the latest 30 sales for an accessible active shop.
- `GET /api/v1/pos/sales/{saleId}?shopId={shopId}` — retrieve the sale receipt.
- `POST /api/v1/pos/sales/{saleId}/confirm-payment?shopId={shopId}` — manually mark a pending UPI payment paid after staff verify receipt in their payment app.
- `POST /api/v1/pos/sales/{saleId}/cancel?shopId={shopId}` — cancel a pending UPI sale and restore allocated stock with compensating movements.

UPI checkout creates a `upi://pay` payment intent and displays it as a QR code using the shop's configured VPA. It does not integrate with a payment gateway or verify UPI settlement; the payment remains pending until staff confirms it. Cash sales are recorded as paid immediately.

Product, barcode, batch, stock-receipt, and POS sale data are persisted in PostgreSQL. Shop-scoped access is enforced for workspace, inventory, and checkout operations. Sales reporting, payment-gateway confirmation, returns, and customer reminders are not implemented. See [`../docs/SDD.md`](../docs/SDD.md) for role scope, architecture, flows, and planned capabilities.

The template's required columns are `product_name`, `batch_number`, `expiry_date`, `purchase_price`, `selling_price`, `mrp`, `gst_percent`, and `quantity`. The importer also recognizes supplier labels such as `Medicine Name`, `Buying Price`, `Sell Price`, `Price after GST`, `GST%`, and `Pack Size`. When both `Sell Price` and `Price after GST` are present, the latter is used as the GST-inclusive checkout price. Batch number and quantity are still required for traceable stock. Dates may be Excel date cells, ISO `YYYY-MM-DD`, or `DD-MM-YYYY`. For tablet medicines, `quantity` is strips received and prices are per strip; inventory is stored as individual tablets. Optional columns are `barcode`, `generic_name`, `strength`, `dosage_form`, `pack_size`, `hsn_code`, `prescription_required`, and `manufacturing_date`.

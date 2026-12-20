# Software Design Document (SDD)

**Product:** MedStock Pharmacy SaaS  
**Document status:** Baseline design; existing behavior and planned behavior are distinguished below.  
**Date:** 2026-12-16

## 1. Purpose and scope

MedStock is a multi-tenant pharmacy-management application intended to support a pharmacy organization with one or more shops. The system needs to manage subscriptions, users, product catalog, batch-level inventory, billing, payments, and operational reporting while keeping each tenant's records isolated.

The current implementation supports authentication, tenant/shop administration, subscriptions, tenant-scoped products and barcodes, stock receiving/import, shop-scoped user assignments, and POS checkout with sales, cash/UPI payment intents, stock deduction, and printable receipts. Payment-gateway verification, returns, customer reminders, and sales analytics remain planned capabilities.

## 2. System context

```mermaid
flowchart LR
    SA[Super Admin] --> UI[React web application]
    TA[Tenant Admin] --> UI
    SHA[Shop Admin] --> UI
    PH[Pharmacist] --> UI
    UI -->|HTTPS / JSON / JWT| API[Spring Boot REST API]
    API --> AUTH[Authentication and authorization]
    API --> DOMAIN[Tenant, shop, catalog, inventory, POS domains]
    DOMAIN --> DB[(PostgreSQL)]
    API --> EXT[Future payment and messaging providers]
```

The web client presents role-appropriate screens, but authorization and tenant/shop scoping must be enforced by the API on every request. External providers must be called server-side; provider credentials must never be shipped to the browser.

## 3. Application structure

```text
frontend/
  src/
    app/                         # Application composition and authenticated workspace shell
      App.tsx
    shared/
      api/client.ts              # Shared HTTP client and bearer-token handling
      components/BarcodeSymbol.tsx
      lib/date.ts
      types.ts                   # Shared API/domain view types
    main.tsx                     # React entry point
    style.css                    # Global design system and application styles

backend/
  src/main/java/com/pharmacysaas/
    auth/                        # Login and identity
    common/api/                  # API error handling, health/root endpoint, OpenAPI
    inventory/                   # Stock receipt, batch and stock movement logic
    pos/                          # POS checkout, sale snapshots, payment state, FEFO deduction
    medicine/                    # Product catalog and barcode logic
    security/                    # JWT, request authentication and security policy
    tenant/                      # Tenant, shop, subscription, user and workspace APIs
  src/main/resources/
    db/changelog/                # Ordered Liquibase schema migrations
    application*.yml             # Environment-specific configuration
```

Frontend modules are grouped around app composition and shared infrastructure. `app/App.tsx` still contains several screens and workflows and should be split into `features/auth`, `features/tenants`, `features/shops`, `features/catalog`, `features/inventory`, and `features/reports` as each screen is changed. Backend code is grouped by business domain; common HTTP concerns live outside those domains. Keep controllers thin, put business rules in services, and keep SQL access within the relevant service/repository boundary.

## 4. Roles, hierarchy, and scope

```mermaid
flowchart TD
    SA["Super Admin<br/>platform-wide scope"] --> T["Tenant"]
    T --> TA["Tenant Admin<br/>all shops in one tenant"]
    T --> S1["Shop A"]
    T --> S2["Shop B"]
    S1 --> SHA["Shop Admin<br/>one or assigned shops"]
    S1 --> PH["Pharmacist<br/>one or assigned shops"]
    S2 --> OP["Other shop staff"]
```

Tenant data belongs to exactly one tenant. Shops belong to one tenant. Inventory batches and operational transactions belong to a specific shop. A user's effective scope is the intersection of their tenant membership, assigned role(s), and shop assignment(s). Super Admin is a platform role, not a tenant membership role.

### Permission matrix

| Capability | Super Admin (overall) | Tenant Admin (tenant) | Shop Admin (shop) | Pharmacist (shop) |
|---|---|---|---|---|
| Select/view tenant workspaces | All tenants | Own tenant only | No | No |
| Create tenant and initial Tenant Admin | Yes | No | No | No |
| Manage shop subscription / lock | Yes, per shop | No | No | No |
| Create/manage shops | Platform oversight | Yes, within own tenant | No (planned default) | No |
| Manage tenant users and roles | Platform provisioning only | Yes, tenant staff | Shop-scoped staff only (planned) | No |
| Create/edit shared product catalog | View as needed | Yes | No by default | No |
| Receive and adjust inventory | No routine stock operations | Yes, for active tenant shops | Yes, assigned shop (planned) | No; request/record receipt only if specifically authorized |
| View stock and expiry | Tenant/platform aggregate | All tenant shops | Assigned shop(s) | Assigned shop(s) |
| POS checkout / dispensing | No routine checkout | Oversight/report access | Yes | Yes |
| Void, refund, price override | Platform audit only | Policy/oversight | Shop policy permissions | Restricted; require authorization |
| View reports | Cross-tenant platform metrics | Tenant-wide | Assigned shop(s) | Operational/self-service only |
| Change tenant/platform configuration | Platform settings | Tenant settings | Shop settings only | No |

**Role set:** the only tenant roles are Tenant Admin (`ADMIN`), Shop Admin (`SHOP_ADMIN`), and Pharmacist (`PHARMACIST`). Super Admin (`SUPERADMIN`) is a separate platform-level role. Users may hold multiple tenant roles. No Manager or Cashier role is required.

**Current implementation:** `SUPERADMIN` can select and inspect one tenant workspace at a time and manage shop subscriptions; a consolidated all-tenant operational dashboard is not implemented. Only `ADMIN` can create shops, manage tenant users, add products, and receive/import stock. `SHOP_ADMIN` and `PHARMACIST` must be assigned one or more shops; workspace, inventory, and POS operations enforce that assignment. All three tenant roles can use POS at their permitted shops. Product editing is not implemented. Current reports are workspace and inventory-expiry summaries, not sales reports.

Shop-scoped access is checked by the API and must remain covered by cross-tenant and cross-shop tests. Tenant Admin retains full tenant visibility and control.

## 5. Main flows

### 5.1 Platform onboarding and subscription

1. Super Admin creates a tenant and its initial Tenant Admin.
2. Tenant Admin creates one or more shops.
3. Newly created shops are unsubscribed and operational inventory access is denied.
4. Super Admin assigns a plan and start/end dates to each shop, or manually locks it.
5. Access is active only when the subscription is not manually locked, the start date has arrived, and the expiry date has not passed.
6. Super Admin can inspect the selected tenant's workspace; tenant users cannot select another tenant.

### 5.2 Product and stock receiving (implemented)

1. Tenant Admin creates a tenant-wide product; the API assigns a barcode if one was not supplied.
2. Authorized staff select an active subscribed shop, product, batch, expiry, pricing, and quantity.
3. API validates tenant ownership and dates/prices, writes the batch, and records a stock receipt movement transactionally.
4. Barcode lookup for a shop returns the product and eligible quantity / earliest-expiry selling price.
5. Inventory lists exclude shops without an active subscription.

Tenant Admins can also download the Excel template and upload a workbook with one stock batch per row. Required headers are `product_name`, `batch_number`, `expiry_date`, `purchase_price`, `selling_price`, `mrp`, `gst_percent`, and `quantity`; optional fields carry product identifiers/details and manufacturing date. Existing products match by barcode when supplied, otherwise by normalized product name, strength, dosage form, and pack size. Missing products are created. The import is transactional and all-or-nothing. Successful import metadata and row-level product/batch snapshots are stored so the upload history can reopen the exact products loaded by each file.

Tablet products define the tablet count in their pack size (for example, `Strip of 10 tablets`). Receiving quantities and batch prices are expressed in strips; the system converts received stock to individual tablets and stores inventory movements in that smallest unit. For non-tablet products, received quantities remain in packs.

### 5.3 POS checkout and payment (implemented baseline)

1. Assigned Shop Admins and Pharmacists, or Tenant Admins, scan a barcode or search in-stock products and add packs/strips or individual tablets to the cart. Tablet unit price is the strip price divided by the product's tablet count.
2. Server validates role, shop assignment, active subscription, product availability, expiry, and payment configuration.
3. Server locks eligible batches, allocates stock FEFO in the smallest inventory unit, snapshots the sale unit and conversion factor with GST-inclusive selling prices, deducts stock, and records sale movements in one transaction.
4. Cash sales are recorded as paid. UPI sales include a shop-VPA payment intent and QR and remain pending until a staff member verifies payment in the UPI app and confirms it in MedStock.
5. Pending UPI sales can be cancelled; cancellation converts the sale-line quantities back to inventory units, restores the exact batch quantities, and records compensating stock movements.
6. Receipts can be printed from the checkout or recent-sales list. There is no live gateway integration or automated settlement verification yet.

### 5.4 Target customer reminders (not implemented)

Reminder recipients must have a valid phone number and a recorded opt-in. Store consent source/time and opt-out state. Use an approved provider, queue delivery, retry safely, avoid duplicate sends, record status, and honor opt-outs. Do not send sensitive medical or prescription details in a reminder.

## 6. Logical architecture and boundaries

| Layer | Responsibility |
|---|---|
| React app | Authenticated shell, role-aware navigation, forms and view state; no authority to grant access |
| REST controllers | Request validation, API DTOs, status codes, OpenAPI contract |
| Domain services | Tenant/shop rules, subscription access, catalog, stock transactions, role decisions |
| Persistence | PostgreSQL, parameterized SQL/JDBC, Liquibase migrations and transactional writes |
| Integrations (future) | Payment gateway, WhatsApp/SMS/email provider behind server-side adapters |

Persistence currently uses `JdbcTemplate` and Liquibase. Spring Data JPA is declared as a dependency, but the application has no active JPA entities or repositories; avoid mixing persistence approaches without an explicit migration decision. Keep controllers thin, put business rules in services, and keep SQL access within the relevant service/repository boundary.

Use DTOs rather than exposing persistence records. Every tenant-owned query must include tenant scope; shop operations must additionally verify the shop belongs to that tenant and is assigned to the caller. Use database constraints as a second line of defense. Multi-row business operations (stock movement, sale, payment state transition) must be transactional and idempotent where clients/providers can retry.

## 7. Data model

**Existing core records:** `tenants`, `shops` (including per-shop UPI VPA), `shop_subscriptions`, `app_users`, `roles`, `user_roles`, `user_shop_access`, `medicines`, `medicine_barcodes`, `suppliers`, `inventory_batches`, `stock_movements`, `sales`, `sale_items`, and `audit_logs`.

**Target records to add through forward-only Liquibase migrations:** customers and reminder consent/preferences; gateway payment attempts and provider references; refunds/returns/credit notes; integration delivery/outbox events. Existing sale lines snapshot product name, batch, quantity, unit price, tax rate, and tax amount so historic invoices do not change when catalog data changes. Database row locks and a single transaction currently provide stock allocation concurrency control.

```mermaid
erDiagram
    TENANT ||--o{ SHOP : owns
    SHOP ||--o| SHOP_SUBSCRIPTION : subscribed_by
    TENANT ||--o{ USER : contains
    USER }o--o{ ROLE : granted
    USER }o--o{ SHOP : assigned_to
    TENANT ||--o{ MEDICINE : catalogs
    MEDICINE ||--o{ MEDICINE_BARCODE : identified_by
    SHOP ||--o{ INVENTORY_BATCH : stocks
    MEDICINE ||--o{ INVENTORY_BATCH : batched_as
    INVENTORY_BATCH ||--o{ STOCK_MOVEMENT : audited_by
    SHOP ||--o{ SALE : records
    SALE ||--|{ SALE_LINE : contains
    SALE ||--o{ PAYMENT : settled_by
```

The entities under `SALE` and `PAYMENT` are target design, not present in the current schema.

## 8. API and security requirements

- API prefix is `/api/v1`; authenticated calls use the JWT bearer token from login.
- Derive tenant identity from the authenticated principal for tenant users. Never accept a client-selected tenant ID as proof of access.
- Permit Super Admin tenant selection only on explicitly authorized cross-tenant read/management routes; always verify the requested tenant/shop exists.
- Require role and shop-scope checks server-side for every read and write. Return non-disclosing `404` for inaccessible tenant/shop resources where appropriate.
- For Pharmacist workflows, enforce active subscription at the time of each transaction, not only when the session starts.
- Keep authorization changes effective for existing tokens; do not rely solely on token role claims if accounts/roles may change before token expiry.
- Validate all monetary inputs and use decimal types. Never use floating-point arithmetic for persisted money/tax calculations.
- Record security-sensitive changes (role assignments, subscription locks, inventory adjustment, sale void/refund) in an audit trail.
- API contract and implemented endpoints are summarized in [`../backend/API-SPEC.md`](../backend/API-SPEC.md); Swagger UI and OpenAPI JSON are served by the API.

## 9. Non-functional requirements

| Area | Requirement |
|---|---|
| Tenant isolation | No cross-tenant reads/writes; automated negative tests for each tenant-owned endpoint |
| Shop isolation | Shop staff see only assigned shops; enforced in query/service layer and verified by tests |
| Transaction integrity | Checkout and stock deduction commit together or roll back together |
| Traceability | Append-only stock/payment/audit events with actor, timestamp, reason and reference |
| Availability/recovery | Automated database backups, restore drills, health checks and monitored migrations |
| Privacy | Minimize customer data; explicit consent/opt-out for messaging; protect secrets and PII |
| Usability | Barcode keyboard-wedge scanner support; clear subscription/permission errors; responsive screens |
| Compliance | Apply jurisdiction-specific pharmacy, prescription, tax, invoice, retention and privacy rules before launch |

No throughput or availability SLO has been approved yet; define those from expected shop count and traffic before production deployment.

## 10. Current gaps and recommended delivery order

1. Enforce Shop Admin and Pharmacist permissions against explicit shop assignments, then test tenant and shop isolation.
2. Add suppliers and inventory adjustment workflows, audit views, and concurrency-safe stock primitives.
3. Implement POS sales, FEFO allocation, atomic stock deduction, invoice snapshots, returns and sales reports.
4. Select a UPI/payment provider and define cash/UPI confirmation, refunds, reconciliation, and failure handling.
5. Add receipt printing (browser print/thermal-printer contract to be selected).
6. Select a messaging provider and define reminder events, consent capture, opt-out, retention, retries, and templates.
7. Add integration tests for subscriptions, user scopes, inventory concurrency, checkout rollback, payment idempotency, and audit history.

The payment provider, tax/rounding policy, prescription workflow, printer model, and reminder provider/consent process are unresolved design inputs. Keep their adapters/configuration isolated until those choices are approved.

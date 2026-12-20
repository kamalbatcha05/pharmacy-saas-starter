# MedStock Workflow Diagrams

**Status:** Review draft  
**Purpose:** Editable flow diagrams for validating the pharmacy SaaS workflows. Update the diagrams and notes where a flow does not match the intended business process.

These diagrams describe the current application behavior unless marked **Future / not implemented**. They are written in Mermaid and render in GitHub Markdown previews.

## 1. Roles and access scope

```mermaid
flowchart TD
    SA["Super Admin<br/>platform scope"] -->|Creates organization and first admin| T["Tenant"]
    SA -->|Assigns, renews or locks plans| SUB["Shop subscriptions"]
    SA -->|Selects tenant to inspect| WS["Tenant workspace"]

    T --> TA["Tenant Admin<br/>all shops in tenant"]
    TA -->|Creates and configures| S1["Shop 1"]
    TA -->|Creates and configures| S2["Shop 2"]
    TA -->|Creates users and assigns roles / shops| U["Tenant users"]

    U --> SHA["Shop Admin<br/>assigned shops"]
    U --> PH["Pharmacist<br/>assigned shops"]
    SHA -->|POS, assigned shops only| POS["Point of sale"]
    PH -->|POS, assigned shops only| POS
    TA -->|Tenant-wide POS access| POS

    S1 -->|Has its own subscription| SUB
    S2 -->|Has its own subscription| SUB
    S1 -->|Owns stock and sales| DATA["Shop inventory and transactions"]
    S2 -->|Owns stock and sales| DATA
```

### Scope rules represented

- A Super Admin is a platform-level user, not a member of a tenant.
- A Tenant Admin can manage all shops within their tenant. Only a Tenant Admin can create a shop.
- Shop Admin and Pharmacist users need an explicit assignment to at least one shop.
- Shop-level inventory and POS access requires both an active subscription and an assignment to that shop.
- The Tenant Admin can configure a shop's UPI ID. The Super Admin manages the shop subscription.

## 2. Tenant onboarding and subscription lifecycle

```mermaid
flowchart TD
    START([Start]) --> SA_LOGIN["Super Admin signs in"]
    SA_LOGIN --> CREATE_TENANT["Create tenant and initial Tenant Admin"]
    CREATE_TENANT --> ADMIN_LOGIN["Tenant Admin signs in"]
    ADMIN_LOGIN --> CREATE_SHOP["Create one or more shops"]
    CREATE_SHOP --> UNSUB["Shop status: UNSUBSCRIBED<br/>Operations are locked"]
    UNSUB --> PLAN["Super Admin assigns plan,<br/>start date and expiry date"]
    PLAN --> LOCK{"Manually locked?"}
    LOCK -->|Yes| LOCKED["Shop status: LOCKED"]
    LOCK -->|No| START_DATE{"Has the start date arrived?"}
    START_DATE -->|No| PENDING["Shop status: PENDING"]
    START_DATE -->|Yes| EXPIRED{"Has the expiry date passed?"}
    EXPIRED -->|Yes| EXPIRED_STATUS["Shop status: EXPIRED"]
    EXPIRED -->|No| ACTIVE["Shop status: ACTIVE"]
    ACTIVE --> USE["Assigned tenant users can use<br/>the shop's operational features"]
    PENDING --> PLAN
    LOCKED --> PLAN
    EXPIRED_STATUS --> PLAN
```

The subscription belongs to a shop, so shops in one tenant can have different plans and dates. A shop is usable only when it has a subscription, is not manually locked, its start date has arrived, and its expiry date has not passed.

## 3. User creation and shop assignment

```mermaid
flowchart TD
    ADMIN["Tenant Admin opens user management"] --> USER_FORM["Enter name, email and temporary password"]
    USER_FORM --> ROLES["Select one or more roles"]
    ROLES --> ROLE_CHECK{"Includes Tenant Admin role?"}
    ROLE_CHECK -->|Yes| TENANT_SCOPE["Tenant-wide administrative access<br/>No shop assignment required"]
    ROLE_CHECK -->|No| PICK_SHOPS["Select one or more shops"]
    PICK_SHOPS --> VALIDATE["API verifies every shop belongs<br/>to the Tenant Admin's tenant"]
    TENANT_SCOPE --> SAVE["Save user, role grants and shop assignments"]
    VALIDATE --> SAVE
    SAVE --> SIGN_IN["User signs in"]
    SIGN_IN --> POS_ACCESS["POS and shop data are limited<br/>to assigned, active shops"]
```

Tenant Admins can also edit users' roles and shop assignments or delete a user. The tenant must retain at least one active Tenant Admin; a user cannot delete their own account.

## 4. Inventory receiving by Excel

```mermaid
flowchart TD
    ADMIN["Tenant Admin downloads template"] --> FILL["Fill product and batch rows"]
    FILL --> UPLOAD["Select active shop and upload .xlsx"]
    UPLOAD --> CHECK["API checks file, headers and every row"]
    CHECK --> VALID{"All rows valid?"}
    VALID -->|No| ERR["Return row validation errors<br/>No inventory changes are committed"]
    VALID -->|Yes| TX["Begin database transaction"]
    TX --> MATCH["Match each product by barcode;<br/>otherwise name, strength, form and pack size"]
    MATCH --> CREATE{"Product already exists?"}
    CREATE -->|No| NEW_PRODUCT["Create product and barcode"]
    CREATE -->|Yes| EXISTING["Use existing product"]
    NEW_PRODUCT --> RECEIVE["Create batch, update stock and record movement"]
    EXISTING --> RECEIVE
    RECEIVE --> HISTORY["Save upload history and row snapshots"]
    HISTORY --> COMMIT["Commit transaction"]
    COMMIT --> RESULT["Show successful upload and its products"]
    ERR --> END([End])
    RESULT --> END
```

All rows in a workbook succeed together or fail together. Each row represents one received batch. Successful uploads can be reopened from inventory history.

## 5. POS checkout and stock allocation

```mermaid
flowchart TD
    STAFF["Tenant Admin or assigned shop user opens POS"] --> SHOP["Select an active, accessible shop"]
    SHOP --> ADD["Scan barcode or search in-stock product"]
    ADD --> CART["Add products and quantities to cart"]
    CART --> SUBMIT["Choose Cash or UPI and submit checkout"]
    SUBMIT --> AUTH["API checks tenant role, shop assignment<br/>and active subscription"]
    AUTH --> AUTHORIZED{"Authorized?"}
    AUTHORIZED -->|No| DENY["Reject checkout"]
    AUTHORIZED -->|Yes| STOCK["Lock eligible, unexpired batches<br/>for requested products"]
    STOCK --> ENOUGH{"Enough eligible stock?"}
    ENOUGH -->|No| ROLLBACK["Reject and roll back; no stock is deducted"]
    ENOUGH -->|Yes| ALLOCATE["Allocate quantities FEFO<br/>(earliest expiry first)"]
    ALLOCATE --> SAVE["In one transaction: snapshot invoice lines,<br/>deduct stock and record sale movements"]
    SAVE --> PAYMENT{"Payment method"}
    PAYMENT -->|Cash| CASH["Record payment as PAID"]
    PAYMENT -->|UPI| VPA{"Shop UPI ID configured?"}
    VPA -->|No| ROLLBACK
    VPA -->|Yes| UPI["Create UPI payment intent and QR<br/>Record payment as PENDING"]
    CASH --> RECEIPT["Show receipt; allow print"]
    UPI --> CUSTOMER["Customer scans QR and pays in their UPI app"]
    CUSTOMER --> VERIFY["Staff independently verifies payment<br/>in the UPI app"]
    VERIFY --> RECEIVED{"Payment received?"}
    RECEIVED -->|Yes| CONFIRM["Staff marks payment PAID"]
    RECEIVED -->|No, payment cancelled| CANCEL["Staff cancels pending sale"]
    CANCEL --> RESTORE["Restore the original batches and<br/>record compensating stock movements"]
    CONFIRM --> RECEIPT
    RESTORE --> RECEIPT
```

**UPI limitation:** the current UPI QR is a payment intent, not a gateway integration. MedStock does not receive automatic payment confirmation. Staff must verify payment externally before marking it paid. Cancelling a pending UPI sale restores its stock; a paid sale cannot use this cancellation action.

## 6. Diagram review notes

Use this space to record corrections before updating the diagrams:

| Diagram / step | Current wording or behavior | Correction / expected behavior |
|---|---|---|
| Roles and access scope |  |  |
| Tenant onboarding / subscription |  |  |
| User assignment |  |  |
| Excel inventory receiving |  |  |
| POS checkout / payment |  |  |

## 7. Related documents

- [Software Design Document](SDD.md)
- [Backend API specification](../backend/API-SPEC.md)

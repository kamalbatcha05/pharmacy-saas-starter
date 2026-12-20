# Implementation status and next steps

The application has working JWT login, tenant onboarding, tenant user administration, per-shop subscriptions, PostgreSQL-backed product/barcode catalog, and PostgreSQL-backed inventory batches and receipt movements. These features are still a starter implementation and are not production-ready pharmacy software.

Persistence currently uses `JdbcTemplate` and Liquibase. Although Spring Data JPA is present as a dependency, the application does not currently define JPA entities or repositories; avoid mixing persistence styles without an explicit migration decision. The supported roles are `SUPERADMIN` (platform-only), `ADMIN` (Tenant Admin), `SHOP_ADMIN` (Shop Admin), and `PHARMACIST`. Shop-level role assignment is represented in the schema but is not yet enforced across controllers/services. POS, sales, payment processing, returns, customer reminders, receipt printing, and sales reports are not implemented.

## Recommended next coding increments
1. Implement explicitly scoped user-to-shop assignments and API-enforced Tenant Admin, Shop Admin, and Pharmacist authorization with negative integration tests.
2. Add inventory adjustment, supplier receiving workflows, audit views, and concurrency-safe stock primitives.
3. Implement POS sales, FEFO allocation, atomic stock deduction, invoice snapshots/numbering, returns, and sales reports.
4. Decide and integrate a payment provider; implement idempotent cash/UPI states, confirmation, refunds, and reconciliation.
5. Add receipt printing and reminder integrations only after printer, provider, consent, opt-out, and retry requirements are approved.
6. Add integration tests for subscriptions, tenant/shop isolation, inventory concurrency, checkout rollback, payment idempotency, and audit history.

See [`../docs/SDD.md`](../docs/SDD.md) for role scope, diagrams, target flows, architecture, and outstanding product decisions.

# Pharmacy SaaS Starter

Demo multi-tenant pharmacy workspace with JWT authentication, superadmin tenant provisioning, tenant admin accounts, and role-based user management.

## Run locally

1. Start PostgreSQL from the project root: `docker compose up -d`
2. Start the API: `cd backend && mvn spring-boot:run` (Java 21+ and Maven required)
3. Start the web app in another terminal: `cd frontend && npm install && npm run dev`
4. Open `http://localhost:5173`.

The default Spring profile is `dev`. The local demo superadmin credentials are:

- Email: `superadmin@medstock.local`
- Password: `SuperAdmin123!`

The dev profile creates this account on first startup. Sign in as Super Admin to create a tenant and its initial Tenant Admin; that Tenant Admin can add team members with Tenant Admin (`ADMIN`), Shop Admin (`SHOP_ADMIN`), and Pharmacist (`PHARMACIST`) roles. Users may hold multiple roles. User passwords must be at least 12 characters. The API is available at `http://localhost:8080`; set `VITE_API_BASE_URL` if the frontend should use a different API origin (`VITE_API_URL` remains supported for compatibility).

Alternatively, start the local PostgreSQL, API, and web app together with `./scripts/run-local.sh` (requires Docker Compose, Java 21, Maven, Node.js, and npm).

Interactive API documentation is available at `http://localhost:8080/swagger-ui.html` and the OpenAPI JSON at `http://localhost:8080/v3/api-docs`. Use **Authorize** in Swagger UI with the `accessToken` returned by `/api/v1/auth/login` (paste the token only).

See [`docs/SDD.md`](docs/SDD.md) for the system design, folder boundaries, role/scope matrix, current implementation status, and planned pharmacy workflows.
Review or correct the editable Mermaid workflows in [`docs/WORKFLOW-DIAGRAMS.md`](docs/WORKFLOW-DIAGRAMS.md).

The frontend is organized under `frontend/src/app` and `frontend/src/shared`; the backend is grouped by business domain under `backend/src/main/java/com/pharmacysaas`, with cross-cutting HTTP components in `common/api`.

## Production profile

Run the API with `SPRING_PROFILES_ACTIVE=prod`. Configure `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET` (at least 32 bytes), and `CORS_ALLOWED_ORIGIN` in the deployment environment. To bootstrap a first superadmin, set `SUPERADMIN_EMAIL`, `SUPERADMIN_NAME`, and `SUPERADMIN_PASSWORD` together; otherwise no production superadmin is created automatically. Never use the dev database credentials or demo password in production.

The tenant and user administration workflow is backed by PostgreSQL/Liquibase. Only Tenant Admins can create shops; they can also create products, receive stock manually, or upload `.xlsx` inventory files into active subscribed shops. The inventory page keeps successful upload history and opens each upload to show the products/batches added by that file; invalid workbooks are rejected without partial stock changes. Shop Admin and Pharmacist users are assigned to one or more shops, and their workspace, inventory, and POS operations are shop-scoped. Super Admins can inspect tenant data by switching tenants. Barcode labels can be printed from the product catalog.

Tenant Admins can add multiple shops and view organization-level inventory insights. Each shop has its own subscription; newly created shops stay locked until a Super Admin assigns a plan and dates. The Super Admin can switch tenants, review each tenant's dashboard/reports, and assign, renew, or manually lock shop subscriptions. Expired and not-yet-started subscriptions are locked automatically. Tenant Admins can assign multiple roles and shops to users, edit their details, or permanently delete them; the final tenant admin cannot be removed. POS checkout supports barcode scanning, FEFO stock deduction, immutable sale receipts, cash payment recording, and UPI QR payment intents from a per-shop UPI ID. UPI settlement is not integrated or verified automatically; staff must verify and confirm payments manually. Sales reporting, returns, and WhatsApp reminders are not yet implemented. This is not a production-ready pharmacy compliance system; add gateway verification, refresh-token rotation, rate limiting, secrets management, backups, monitoring, security testing, and jurisdiction-specific compliance before deployment.

## Deploy to Render

The root `render.yaml` Blueprint provisions a Docker-based Spring Boot API (`pharmacy-api`), a static Vite site (`pharmacy-web`), and a private PostgreSQL database (`pharmacy-db`) in Singapore. The frontend is built with `VITE_API_BASE_URL=https://pharmacy-api.onrender.com`; the API allows the corresponding `https://pharmacy-web.onrender.com` origin. If you change either Render service name or add a custom frontend domain, update those URLs in `render.yaml` and redeploy.

1. Push this project to a GitHub/GitLab repository connected to your Render account.
2. In Render, choose **New → Blueprint**, select that repository and branch, and review the resources and plan costs before applying. The API and database plans in the Blueprint are paid; Render's free database is temporary and should not hold production pharmacy data.
3. During Blueprint setup, provide `SUPERADMIN_EMAIL`, `SUPERADMIN_NAME`, and a strong `SUPERADMIN_PASSWORD`. These are used to create the first platform administrator; do not use the local demo credentials. Render generates `JWT_SECRET` and supplies the database credentials.
4. Wait for the database, API, and static site to deploy. Liquibase applies pending schema changes at API startup. Check `https://pharmacy-api.onrender.com/` returns `{"status":"ok",...}`, open `https://pharmacy-web.onrender.com`, and check Swagger at `https://pharmacy-api.onrender.com/swagger-ui.html`.
5. To deploy later changes, run `./scripts/deploy-render.sh` from a checked-out Git branch with the Render-connected remote (defaults to `origin`). It runs backend tests and the frontend production build, optionally validates `render.yaml` when the Render CLI is installed, and pushes the current branch; Render then builds and deploys the services.

Set deployment secrets only in Render's environment settings. Keep the database private, configure backups/retention, and test a restore before relying on it. This deployment configuration does not make the application a production-ready pharmacy compliance system; add monitoring, security testing, gateway verification, customer consent/opt-out handling, and jurisdiction-specific compliance before using live pharmacy/customer data.

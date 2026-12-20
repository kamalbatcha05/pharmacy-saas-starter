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

## Architecture

- **Frontend:** React + TypeScript + Vite, built as a Render Static Site from `frontend/`.
- **API:** Java 21 / Spring Boot 3.4.2 REST API, built with Maven and packaged in a multi-stage Docker image from `backend/`.
- **Persistence:** Render PostgreSQL in production; JDBC is used for domain queries and Liquibase owns schema migrations. Hibernate runs in `validate` mode and does not update the schema.
- **Authentication/security:** JWT bearer tokens, BCrypt password hashes, role-based authorization, shop assignments, and tenant-scoped service queries. SQL statements use parameter binding for values.

## Environment variables

| Variable | Required | Purpose |
|---|---:|---|
| `PORT` | Render supplies it | HTTP listen port; defaults to `10000` in the base configuration. |
| `SPRING_PROFILES_ACTIVE` | Render: `prod` | Selects production datasource and CORS configuration. |
| `DB_HOST` | Yes in prod | PostgreSQL hostname from Render. |
| `DB_PORT` | Yes in prod | PostgreSQL port; defaults to `5432`. |
| `DB_NAME` | Yes in prod | PostgreSQL database name. |
| `DB_USER` | Yes in prod | PostgreSQL username. |
| `DB_PASSWORD` | Yes in prod | PostgreSQL password. |
| `JWT_SECRET` | Yes in prod | At least 32 bytes; generate/store as a Render secret. |
| `FRONTEND_URL` | Yes in prod | Exact HTTPS origin allowed by API CORS. |
| `SUPERADMIN_EMAIL` | Optional as a group | Set all three Super Admin bootstrap values to create the initial platform admin. |
| `SUPERADMIN_NAME` | Optional as a group | Initial Super Admin display name. |
| `SUPERADMIN_PASSWORD` | Optional as a group | Initial password; minimum 12 characters. |
| `VITE_API_BASE_URL` | Yes for production frontend | API origin, e.g. `https://pharmacy-api-w2dk.onrender.com`. Vite embeds it at build time. |

Locally, `application-dev.yml` keeps the PostgreSQL defaults from `docker-compose.yml`, and the frontend falls back to `http://localhost:8080` only in Vite development mode. Never commit production credentials or use demo credentials in production.

For Render, set the API's `FRONTEND_URL` to the exact browser origin of the deployed static site (scheme and hostname only, no path); multiple origins may be comma-separated. Set the frontend's `VITE_API_BASE_URL` to the API's HTTPS origin and redeploy/rebuild the frontend after changing it. The two values are independent and must match the actual Render service domains or custom domains.

## Build commands

- Backend tests/package: `cd backend && mvn -B clean package`
- Frontend dependency install/build: `cd frontend && npm ci && npm run build`
- Backend container: `docker build -t pharmacy-api:local backend`

Liquibase runs automatically on API startup. Hibernate is configured to validate the migrated schema and will fail startup if the database structure is out of sync.

The tenant and user administration workflow is backed by PostgreSQL/Liquibase. Only Tenant Admins can create shops; they can also create products, receive stock manually, or upload `.xlsx` inventory files into active subscribed shops. The inventory page keeps successful upload history and opens each upload to show the products/batches added by that file; invalid workbooks are rejected without partial stock changes. Shop Admin and Pharmacist users are assigned to one or more shops, and their workspace, inventory, and POS operations are shop-scoped. Super Admins can inspect tenant data by switching tenants. Barcode labels can be printed from the product catalog.

Tenant Admins can add multiple shops and view organization-level inventory insights. Each shop has its own subscription; newly created shops stay locked until a Super Admin assigns a plan and dates. The Super Admin can switch tenants, review each tenant's dashboard/reports, and assign, renew, or manually lock shop subscriptions. Expired and not-yet-started subscriptions are locked automatically. Tenant Admins can assign multiple roles and shops to users, edit their details, or permanently delete them; the final tenant admin cannot be removed. POS checkout supports barcode scanning, FEFO stock deduction, immutable sale receipts, cash payment recording, and UPI QR payment intents from a per-shop UPI ID. UPI settlement is not integrated or verified automatically; staff must verify and confirm payments manually. Sales reporting, returns, and WhatsApp reminders are not yet implemented. This is not a production-ready pharmacy compliance system; add gateway verification, refresh-token rotation, rate limiting, secrets management, backups, monitoring, security testing, and jurisdiction-specific compliance before deployment.

## Deploy to Render

The root `render.yaml` Blueprint provisions a Docker-based Spring Boot API (`pharmacy-api`), a static Vite site (`pharmacy-frontend`), and PostgreSQL (`pharmacy-db`, database/user `pharmacy`) in Singapore. The API and database use the free plan for initial testing; free PostgreSQL is time-limited and is not suitable for production pharmacy data. Review current Render plan limits and configure a paid persistent database with backups before production use.

1. Push this repository to GitHub and connect `kamalbatcha05/pharmacy-saas-starter` to Render.
2. In Render, choose **New → Blueprint**, select the repository and deployment branch, and review the three resources before applying.
3. During setup, enter `SUPERADMIN_EMAIL`, `SUPERADMIN_NAME`, and a strong `SUPERADMIN_PASSWORD` as secret values. Render generates `JWT_SECRET` and injects `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, and `DB_PASSWORD` from the private database. `FRONTEND_URL` and `VITE_API_BASE_URL` are set to the deployed `pharmacy-frontend-mq9i.onrender.com` and `pharmacy-api-w2dk.onrender.com` origins. If you use custom domains or rename either service, update both URL values in `render.yaml` and redeploy.
4. Wait for PostgreSQL, API, and static site deployment. Liquibase applies pending migrations at API startup. Verify `https://pharmacy-api-w2dk.onrender.com/api/v1/health` returns `{"status":"healthy","service":"pharmacy-api"}`, then open the frontend at `https://pharmacy-frontend-mq9i.onrender.com`. Swagger is at `https://pharmacy-api-w2dk.onrender.com/swagger-ui.html`.
5. To deploy later changes, run `./scripts/deploy-render.sh` from a checked-out branch. It runs backend tests, installs frontend dependencies from the lock file and builds the site, validates the Blueprint if the Render CLI is installed, then pushes the current branch to `origin`.

## Health and operational checks

- `GET /api/v1/health` is public and returns the API liveness JSON used by Render's health check.
- API database credentials are not embedded in the JDBC URL; Spring's connection errors may identify the host/database but do not include the password.
- The database is private to Render services (`ipAllowList: []`); local tools cannot connect directly unless an intentional secure access path is configured.

## Known limitations before production

The application has JWT authentication, BCrypt password hashing, role/shop authorization, parameterized JDBC queries, and tenant-scoped service queries. It does not yet include refresh-token rotation, rate limiting, a full security audit suite, automated gateway confirmation, returns/refunds, sales analytics, customer reminders, or WhatsApp/email delivery. The health endpoint is a basic liveness endpoint, not a dependency readiness probe. Configure persistent paid PostgreSQL, automated backups and restore drills, monitoring/alerts, secrets rotation, and pharmacy/privacy compliance before storing live customer or prescription data.

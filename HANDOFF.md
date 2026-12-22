# deliveryMandate — handoff

Event-driven order processing: Spring Boot 3.3 / Java 21 microservices, Kafka (KRaft), Postgres (database per
service), JWT auth behind a gateway. **The backend is complete**: every service is implemented, `mvn clean install`
is green (61 tests), and the whole system was exercised end to end through the gateway.

## Services

| Module | Port | Role |
|---|---|---|
| `gateway-service` | 8090 | Only public entry. Validates JWTs, enforces role rules by path+method, strips client-supplied identity headers and sets `X-User-Id` / `X-User-Role` / `X-Request-Id`. 503/504 for dead/slow upstreams. |
| `auth-service` | 8081 | `POST /auth/register` (always role USER), `POST /auth/login` → HS256 JWT. Admin seeded from `ADMIN_EMAIL`/`ADMIN_PASSWORD`. bcrypt. |
| `product-service` | 8082 | Catalogue CRUD (soft delete) + `POST /products/lookup` batch price lookup. |
| `order-service` | 8083 | Places orders (**prices come from product-service, never the client; customer comes from the token**), reads/lists/cancels own orders, outbox → `order-events`, consumes `inventory-events`, sweeps stuck orders. |
| `inventory-service` | 8084 | Consumes `order-events` (`OrderPlaced`, `OrderCancelled`), reserves stock in parallel per line, outbox → `inventory-events`. Admin stock API at `/stock` (reached via gateway as `/admin/stock/**`). |
| `notification-service` | 8085 | Consumes `inventory-events`, one stored notification per event (idempotent), `GET /notifications`. Delivery goes through the `NotificationSender` seam (currently logs). |
| `common-events` / `common-web` / `common-jwt` | – | Event DTOs / gateway header names + request-id MDC filter / JWT issue+verify. |

Gateway access rules (`SecurityPolicy`): `/auth/**` and `GET /products/**` public; non-GET `/products/**` and
`/admin/**` ADMIN; everything else needs a valid token. Inventory's `/stock` and all `/actuator` are not routed.

## Event flow

```
POST /orders → order-service: price lookup (outside any tx) → ONE tx: order + outbox(OrderPlaced)
  outbox poller → order-events (key=orderId) → inventory: claim eventId, reserve lines in parallel,
  ledger row per reservation → ONE tx: (release on failure) + outbox(InventoryUpdated|OutOfStock) + DONE
  outbox poller → inventory-events → order-service (CONFIRMED / OUT_OF_STOCK) + notification-service
cancel / sweeper timeout → order CANCELLED + outbox(OrderCancelled) → inventory releases that order's reservations
```

Decisions worth knowing (don't "simplify" these away):
- **Outbox poller marks rows sent only after Kafka acks** (both services). Rows are keyed by orderId so one order's
  events stay on one partition, in order. Sent rows are deleted after `app.outbox.retention-days` (7).
- **Inventory crash-safety:** every reservation is written to `reservation_ledger` in the same tx as the stock
  decrement. An event left `IN_PROGRESS` by a crash is recovered on redelivery by releasing exactly what the ledger
  says it held, then reprocessing. `cancelled_orders` tombstones handle a cancel that overtakes its `OrderPlaced`.
- **Oversell protection** is a conditional `UPDATE … WHERE available >= qty` (no read-then-write race).
- **Failed messages** are retried 3x then published to `<topic>.DLT` (3 partitions) instead of being skipped.
- **Stuck orders:** `StuckOrderSweeper` cancels orders AWAITING_INVENTORY longer than
  `app.orders.awaiting-timeout-seconds` (600) via the normal cancel path, so late reservations get released too.
- **Resilience:** order-service -> product-service uses 1s connect / 2s read timeouts and a circuit breaker
  (`RestProductClient`); outage = fast 503, auto-recovers.
- Services trust the gateway's identity headers, so **only the gateway may be reachable from outside** (compose
  publishes only 8090).
- The VS Code Java extension compiles without `-parameters`; code uses explicit `@Param` /
  `@PathVariable("x")` names so it works either way.

## Running

**With Docker** (everything; images built from the one root `Dockerfile`, `--build-arg SERVICE=... PORT=...`):
```bash
docker compose up -d --build        # gateway on http://localhost:8090; Postgres on host 5433
```
> The production stack (`docker-compose.prod.yml`) is built and smoke-tested by CI on every push. The local `docker-compose.yml` uses the same images but has not been run on the author's laptop.

**Without Docker** (what was actually used for verification): `dev-infra/` starts embedded Postgres (port 5433 — a
local Postgres owned 5432) and a KRaft Kafka (random port, printed on start):
```bash
mvn clean install -DskipTests
cd dev-infra && mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp "target/classes;$(cat cp.txt)" com.deliverymandate.devinfra.DevInfra      # note the kafka port
# per service (example), from the service dir:
SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:<port> SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/order_db \
  java -jar target/order-service.jar
```
(auth_db / product_db / order_db / inventory_db / notification_db are created by DevInfra; ports 8081-8085, 8090.)

**Quick smoke test through the gateway:**
```bash
curl -XPOST :8090/auth/register -H 'Content-Type: application/json' -d '{"email":"a@x.com","password":"password-1"}'
TOKEN=$(curl -s -XPOST :8090/auth/login -H 'Content-Type: application/json' -d '{"email":"a@x.com","password":"password-1"}' | jq -r .accessToken)
ADMIN=$(curl -s -XPOST :8090/auth/login -H 'Content-Type: application/json' -d '{"email":"admin@deliverymandate.local","password":"change-me-admin"}' | jq -r .accessToken)
P=$(curl -s -XPOST :8090/products -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' -d '{"name":"Pizza","price":12.5}' | jq -r .id)
curl -XPUT :8090/admin/stock/$P -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' -d '{"available":5}'
curl -XPOST :8090/orders -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d "{\"items\":[{\"productId\":\"$P\",\"quantity\":2}]}"
curl :8090/notifications -H "Authorization: Bearer $TOKEN"
```

## Shops

Several shops share the platform. Each has one owner, its own menu, stock, orders and takings.

- An owner signs up at `/owner` ("New shop": shop name, email, password): `POST /auth/register-owner`, then `POST /shops`
  (product-service). One shop per owner account. The shop gets a link, `/s/<slug>`.
- A customer opens that link (put it on the table as a QR code; add `?seat=12` for a seat). The page shows only that
  shop's menu (`GET /products?shopId=`, never mixed), and the seat is stored on each order and shown to the owner.
- Product writes check that the product belongs to the caller's shop (another owner's product is a 404). Stock is set
  with `PUT /products/{id}/stock`, which checks ownership and then calls inventory-service (`INVENTORY_URL`).
  `/admin/stock/**` is admin only.
- An order can hold items from one shop only (400 otherwise). Each shop is paid into its own wallet account
  (`SHOP:<ownerId>`), and an owner only sees and serves their own orders.
- The admin (`/admin`) sees every shop with its orders, sales and fees, and can suspend or reopen it
  (`/admin/shops`). A suspended shop's menu still shows but it takes no orders (409).
- Owners download a PNG card (QR, shop name, table) or print one card per table from the "QR codes" tab.
- Products created before shops existed have no shop and cannot be ordered. Orders before shops have no owner.

## Ordering, wallet and pickup

There is no delivery: an order is `DIRECT` or `TAKEAWAY`.

1. The customer adds demo money (`POST /wallet/topup`; no payment provider) and places an order. The price plus a 1%
   platform fee leaves the wallet at once. Too little money is a 409 and nothing is written.
2. Statuses: `AWAITING_INVENTORY` -> `CONFIRMED`. The customer can cancel for 3 minutes
   (`app.orders.cancel-window-seconds`) and gets everything back, fee included. Out of stock also refunds.
3. After the window, `ReleaseScheduler` sets `ACCEPTED` (shown as "Confirmed"), pays the shop the price and the platform the fee, and creates a
   6-digit OTP that only that customer can read. Only now does the shop see the order.
4. The owner presses "Ready to collect" (`POST /owner/orders/{id}/ready`) -> `READY`.
5. The owner types the OTP (`POST /owner/orders/{id}/serve`) -> `SERVED`.

The UI shows `CONFIRMED` (stock held, still cancellable) as "Placed".

Cancel and release take the same row lock, so an order is refunded or paid out, never both. Orders placed before wallets
existed (`paid = false`) are never refunded or paid out.

Other endpoints: `GET /wallet`, `GET /owner/orders`, `GET /owner/wallet`, `GET /admin/earnings` (per-shop totals) (order-service),
`GET /stock-levels` (public). Products have an optional `category`. "Low stock" means 20% or less of the last quantity
the owner set.

| Who | Page | Local dev login |
|---|---|---|
| Customer | `http://localhost:4200/s/<shop>?seat=12` | signs up on the page |
| Shop owner | http://localhost:4200/owner | signs up on the page; dev seed: `owner@deliverymandate.local` / `change-me-owner` |
| Platform admin | http://localhost:4200/admin | `admin@deliverymandate.local` / `change-me-admin` |

## Frontend (Angular)

`frontend/` is the storefront: Angular (standalone components, signals, zoneless), built from the same design kit as the
old static page in `storefront/` (kept for reference, no longer the one to run). It talks only to the gateway.

- `frontend/src/app/shop/shop.service.ts` is the whole API client: `/products`, `/auth/register`, `/auth/login`,
  `/orders` (+ `/orders/{id}/cancel`), `/wallet`, `/stock-levels`. The base URL is `<meta name="api-base">` in `frontend/src/index.html`
  (default `http://localhost:8090`). The browser never sends prices or a customer id.
- **Notifications:** new ones pop up top right under the nav bar for signed-in customers (`GET /notifications`, polled every
  2.5 s, `frontend/src/app/shop/toasts.ts`). They close after 7 s or on click.
- **Product images:** `products.image_url` (product-service migration V2), edited as "Image link" on the owner dashboard. Any URL,
  or a file in `frontend/public/products/` as `/products/<file>`. The sample photos there are from Unsplash.
- **Pages:** `/` explains the service, `/s/<shop>` is a customer's menu (`frontend/src/app/shop/`), `/owner`
  (`frontend/src/app/owner/`) is sign-up, shop setup, incoming orders, products, categories, stock and low-stock alerts,
  and `/admin` (`frontend/src/app/admin/`) lists every shop and the platform's fee earnings. The UI reads the role from the token only to decide what to
  show; the gateway enforces it.
- **Run:** start the backend (below), then `cd frontend && npm install && npm start` -> http://localhost:4200 (Node 22+).
- **CORS:** the gateway allows `http://localhost:*` by default (`CORS_ORIGINS` overrides; compose sets the 4200 origin).
  Allowed methods are GET, POST, PUT, DELETE, OPTIONS (PUT and DELETE are for the owner dashboard). If the gateway jar predates `globalcors`
  in `application.yml`, preflights return 403: rebuild it (`mvn -pl gateway-service -am package -DskipTests`).
- **Docker:** `docker compose up -d --build` also builds `frontend/Dockerfile` (nginx) on http://localhost:4200.
  Not yet built, like the other images.
- **Empty catalogue:** a fresh database has no products, so the storefront shows "The catalogue is empty". Add some as
  the shop owner (or with the API: `POST /products`, then `PUT /admin/stock/{id}`).
- **Verified (2026-12-21):** a headless-Chrome run of the whole flow above (all three roles, refund, OTP, payout, 1% fee,
  low stock, no sideways scroll at 390/320) passed, with a 40 s cancel window to save time.
  The very first order after a cold start can take over 30 s while the Kafka consumers join their group.

## Config you must change outside local dev
`JWT_SECRET` (same value for auth-service and gateway, at least 32 bytes), `ADMIN_EMAIL` / `ADMIN_PASSWORD`, `OWNER_EMAIL` / `OWNER_PASSWORD`, DB
credentials (`dm`/`dm`). Defaults are dev-only.

## Deployment (prepared, see DEPLOY.md)
- `docker-compose.prod.yml` + `deploy/Caddyfile`: Caddy is the only public entry (80/443, automatic HTTPS). `/` goes to the Angular nginx container, `/api/*` goes to the gateway (prefix stripped). Postgres/Kafka/services are not published. Secrets come from `.env` (`.env.example`), none has a default.
- The frontend reads its API address from `<meta name="api-base">` in index.html; the nginx container rewrites it from the `API_BASE` env var at start (`frontend/docker-entrypoint.sh`; production sets `/api`, local compose keeps `http://localhost:8090`).
- `.github/workflows/ci.yml` (backend tests, Angular build, Docker stack + `deploy/smoke.sh`), `Jenkinsfile` (test, deploy by compose on the same server, smoke test).
- `deploy/smoke.sh <base-url>` was run against the local dev stack (`SKIP_FRONTEND=1 API_PREFIX="" bash deploy/smoke.sh http://localhost:8090`: PASSED). The compose files were validated with `docker compose config` and a YAML parser; nothing was built or started in Docker.
- Not done on purpose: creating the GitHub repo, the Oracle (or other) server, the DuckDNS name, the Jenkins install.

## Verified
- Automated tests (`mvn package`), including the money paths in `WalletFlowTest` (embedded Postgres, no Docker): outbox pollers, idempotency, oversell race, multi-item
  compensation, crash recovery, cancel/late-cancel, product client timeout + circuit breaker, JWT tamper/alg=none/expiry,
  gateway auth rules + header spoofing, ownership checks, notification dedupe.
- Live end to end through the gateway: auth + roles, server-side pricing, stock, confirm / out-of-stock,
  notifications, cancel releasing stock, ownership 404s, product-service outage (503 then recovery), dead-upstream 503,
  DLT delivery of a poison message, consumer-down resume, duplicate-event replay.

## Known gaps / ideas (none block use)
- Docker images (`docker-compose.yml`, `docker-compose.prod.yml`) have never been built on the author's machine (no Docker daemon); the `docker-stack` job in `.github/workflows/ci.yml` is their first real test. See *Deployment* below.
- Wallet money is demo money: there is no payment gateway, and no withdrawal for the shop or admin.
- A shop cannot be deleted, only suspended. One shop per owner. QR codes are made in the browser (`qrcode` npm package, no outside service) on the owner's "QR codes" tab; they point at `window.location.origin`, so they only work for phones once the site has a real address.
- An order the shop never serves stays `ACCEPTED` or `READY`; there is no expiry or refund after release.
- Kafka listeners and the DLT path are verified manually, not by automated tests (no embedded-Kafka tests).
- DLT topics are not consumed or replayed automatically.
- `reservation_ledger` rows for completed orders are kept (needed for later cancels) and never pruned.
- No login rate limiting / account lockout; no refresh tokens or token revocation (1h access tokens).
- Redis was dropped from compose (nothing used it). Tracing is request-id (HTTP) only, not propagated through Kafka.
- Single Kafka broker / replication factor 1, single Postgres instance (dev topology).

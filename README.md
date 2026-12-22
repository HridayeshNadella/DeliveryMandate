# Delivery Mandate

[![CI](https://github.com/HridayeshNadella/DeliveryMandate/actions/workflows/ci.yml/badge.svg)](https://github.com/HridayeshNadella/DeliveryMandate/actions/workflows/ci.yml)

Order from your seat. People scan a QR code on their table, see only that shop's menu, order for direct
pickup or takeaway, and collect with a one-time code. Many shops share one platform; the admin watches all of them.

## How it works

1. A **shop owner** signs up at `/owner`, creates a shop and its menu (categories, prices, stock) and prints QR cards for the tables.
2. A **customer** scans the QR (`/s/<shop>?seat=12`), tops up a demo wallet and orders.
3. For 3 minutes the customer can cancel. After that the order is **Confirmed**, the shop is paid and the customer sees a pickup code.
4. The owner presses **Ready to collect**, then types the customer's code to mark it **Served**.
5. The shop receives the price; **1% platform fee** goes to the admin account. Low stock (20% or less) alerts the owner.
6. The **admin** at `/admin` sees every shop's orders, sales and fees, and can suspend or reopen a shop.

> Wallet money is demo money: there is no payment provider behind the top-up button.

## Stack

| Part | Tech |
|---|---|
| Frontend | Angular (standalone components, signals), served by nginx |
| API gateway | Spring Cloud Gateway: JWT check, role rules per path |
| Services | `auth`, `product`, `order`, `inventory`, `notification` (Spring Boot 3.3, Java 21) |
| Data | PostgreSQL (one database per service, Flyway migrations) |
| Messaging | Apache Kafka with the outbox pattern between order and inventory |
| Deploy | Docker Compose, Caddy (automatic HTTPS), GitHub Actions, Jenkinsfile |

## Run it

**Locally without Docker** (embedded Postgres and Kafka, see [HANDOFF.md](HANDOFF.md) for the exact commands):
start `dev-infra`, the six services, then `cd frontend && npm ci && npm start` and open http://localhost:4200.

**With Docker:** `docker compose up -d --build`, then http://localhost:4200.

**Tests:** `mvn verify` runs the backend tests (embedded Postgres, no setup). `cd frontend && npx ng build` builds the app.

## Deploy

See [DEPLOY.md](DEPLOY.md): one Linux server, `docker-compose.prod.yml`, a free DuckDNS name, optional Jenkins.
Every push runs CI, which also builds the whole production stack and places a test order through it.

## Repository map

`gateway-service/` `auth-service/` `product-service/` `order-service/` `inventory-service/` `notification-service/`
(backend) · `common-*/` (shared event, web and JWT code) · `frontend/` (Angular) · `dev-infra/` (local embedded Postgres + Kafka) ·
`deploy/` (Caddyfile, smoke test) · `infra/` (database init) · [HANDOFF.md](HANDOFF.md) (detailed design notes)

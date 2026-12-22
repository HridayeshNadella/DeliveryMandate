#!/usr/bin/env bash
# End-to-end smoke test of a RUNNING stack, through the public address (frontend + /api + Kafka + Postgres).
#   deploy/smoke.sh https://localhost          (CI, or on the server before DNS is set up; self-signed OK)
#   deploy/smoke.sh https://myshop.duckdns.org (after deploy)
# Creates one throw-away owner, shop, product, customer and order. Exits non-zero on the first failure.
set -euo pipefail
BASE="${1:?usage: smoke.sh <base-url>}"; BASE="${BASE%/}"
API="${API_PREFIX-/api}"   # API_PREFIX="" to hit the gateway directly (local dev, port 8090)
CURL=(curl -sS --max-time 20 -k)
RUN="$(date +%s)$RANDOM"
fail() { echo "SMOKE FAIL: $*" >&2; exit 1; }
ok()   { echo "ok  - $*"; }
json() { sed -n "s/.*\"$1\":\"\\([^\"]*\\)\".*/\\1/p" | head -1; }   # first string value of key $1

# 1. the Angular app is served and points at the same-origin API (skipped with SKIP_FRONTEND=1)
if [ "${SKIP_FRONTEND:-}" != 1 ]; then
  home="$("${CURL[@]}" "$BASE/")"
  echo "$home" | grep -q 'name="api-base" content="/api"' || fail "frontend is not configured with API_BASE=/api"
  ok "frontend served, api-base=/api"
  "${CURL[@]}" -o /dev/null -w '%{http_code}' "$BASE/s/anything" | grep -q 200 || fail "SPA fallback for /s/<slug> missing"
  ok "SPA deep link works"
fi

# 2. an owner signs up, opens a shop, adds a product with stock
OWNER="owner$RUN@example.com"
"${CURL[@]}" -f -X POST "$BASE$API/auth/register-owner" -H 'Content-Type: application/json' -d "{\"email\":\"$OWNER\",\"password\":\"smoke-pass-123\"}" >/dev/null || fail "owner signup"
otoken="$("${CURL[@]}" -f -X POST "$BASE$API/auth/login" -H 'Content-Type: application/json' -d "{\"email\":\"$OWNER\",\"password\":\"smoke-pass-123\"}" | json accessToken)"
[ -n "$otoken" ] || fail "owner login returned no token"
A=(-H "Authorization: Bearer $otoken" -H 'Content-Type: application/json')
shop="$("${CURL[@]}" -f -X POST "$BASE$API/shops" "${A[@]}" -d "{\"name\":\"Smoke $RUN\"}")" || fail "create shop"
slug="$(echo "$shop" | json slug)"; [ -n "$slug" ] || fail "no shop slug"
prod="$("${CURL[@]}" -f -X POST "$BASE$API/products" "${A[@]}" -d '{"name":"Smoke tea","description":"test","price":2.50,"category":"Drinks"}')" || fail "create product"
pid="$(echo "$prod" | json id)"; [ -n "$pid" ] || fail "no product id"
"${CURL[@]}" -f -X PUT "$BASE$API/products/$pid/stock" "${A[@]}" -d '{"available":10}' >/dev/null || fail "set stock"
ok "owner signup, shop '$slug', product with stock"

# 3. the public shop page data is visible without signing in
"${CURL[@]}" -f "$BASE$API/shops/$slug" | grep -q "$slug" || fail "public shop lookup"
ok "public shop lookup"

# 4. a customer adds money and places an order -> Kafka -> inventory reserves -> order is confirmed
CUST="cust$RUN@example.com"
"${CURL[@]}" -f -X POST "$BASE$API/auth/register" -H 'Content-Type: application/json' -d "{\"email\":\"$CUST\",\"password\":\"smoke-pass-123\"}" >/dev/null || fail "customer signup"
ctoken="$("${CURL[@]}" -f -X POST "$BASE$API/auth/login" -H 'Content-Type: application/json' -d "{\"email\":\"$CUST\",\"password\":\"smoke-pass-123\"}" | json accessToken)"
C=(-H "Authorization: Bearer $ctoken" -H 'Content-Type: application/json')
"${CURL[@]}" -f -X POST "$BASE$API/wallet/topup" "${C[@]}" -d '{"amount":20}' >/dev/null || fail "wallet top-up"
"${CURL[@]}" -f -X POST "$BASE$API/orders" "${C[@]}" -d "{\"items\":[{\"productId\":\"$pid\",\"quantity\":2}],\"orderType\":\"TAKEAWAY\",\"seat\":\"7\"}" >/dev/null || fail "place order"
ok "order placed"
for i in $(seq 1 30); do
  "${CURL[@]}" -f "$BASE$API/orders" "${C[@]}" | grep -q '"status":"CONFIRMED"' && { ok "order confirmed through Kafka (inventory reserved the stock)"; confirmed=1; break; }
  sleep 2
done
[ "${confirmed:-}" = 1 ] || fail "order never reached CONFIRMED (Kafka / inventory-service problem?)"

# 5. the owner screen is reachable for the owner (orders appear there once the cancel window has passed), and refused for customers
ocode="$("${CURL[@]}" -o /dev/null -w '%{http_code}' "$BASE$API/owner/orders" "${A[@]}")"
[ "$ocode" = 200 ] || fail "owner cannot open the incoming-orders screen (HTTP $ocode)"
ok "owner incoming-orders endpoint answers"
code="$("${CURL[@]}" -o /dev/null -w '%{http_code}' "$BASE$API/owner/orders" "${C[@]}")"
[ "$code" = 403 ] || fail "customer reached an owner endpoint (HTTP $code)"
ok "customer is refused on owner endpoints"
echo "SMOKE PASSED"

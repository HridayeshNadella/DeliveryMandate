#!/bin/sh
# Runs when the frontend container starts: points the app at its API.
# API_BASE=/api   -> same-origin behind the Caddy reverse proxy (production)
# API_BASE unset  -> keeps the build's default (http://localhost:8090, local docker compose)
set -e
if [ -n "$API_BASE" ]; then
  sed -i "s|<meta name=\"api-base\" content=\"[^\"]*\">|<meta name=\"api-base\" content=\"$API_BASE\">|" /usr/share/nginx/html/index.html
fi
exec nginx -g 'daemon off;'

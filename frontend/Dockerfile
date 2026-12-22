# Angular storefront: build with Node, serve the static output with nginx (SPA fallback).
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npx ng build

FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY docker-entrypoint.sh /docker-entrypoint-dm.sh
RUN sed -i 's/\r$//' /docker-entrypoint-dm.sh && chmod +x /docker-entrypoint-dm.sh
COPY --from=build /app/dist/frontend/browser /usr/share/nginx/html
EXPOSE 80
HEALTHCHECK --interval=15s --timeout=3s --retries=5 CMD wget -qO- http://127.0.0.1/ >/dev/null || exit 1
CMD ["/docker-entrypoint-dm.sh"]

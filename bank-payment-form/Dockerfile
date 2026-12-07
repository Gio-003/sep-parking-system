# syntax=docker/dockerfile:1
#
# bank-payment-form: Angular build -> nginx-unprivileged (non-root, port 8080 u kontejneru).
# Adresa API-ja (acquirer-bank (HTTPS port za formu)) se zadaje pri pokretanju kroz API_URL;
# docker/05-config-json.sh je upiše u config.json, a nginx šablon u CSP (connect-src).

FROM node:22-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY angular.json tsconfig.json tsconfig.app.json ./
COPY public ./public
COPY src ./src
RUN npx ng build --configuration production

FROM nginxinc/nginx-unprivileged:1.29-alpine
ENV CONFIG_KEY=bankApiUrl
ENV API_URL=https://localhost:8082
COPY docker/default.conf.template /etc/nginx/templates/default.conf.template
COPY --chmod=755 docker/05-config-json.sh /docker-entrypoint.d/05-config-json.sh
COPY --from=build /src/dist/bank-payment-form/browser /usr/share/nginx/html
# config.json se piše pri startu (korisnik nginx, uid 101); ostali fajlovi su root-ovi, samo za čitanje
USER root
RUN find /usr/share/nginx/html -type f -exec chmod 644 {} + \
    && chown 101:101 /usr/share/nginx/html/config.json
USER 101
EXPOSE 8080

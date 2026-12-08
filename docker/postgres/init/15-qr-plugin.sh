#!/bin/sh
# Baza za qr-plugin sa svojim korisnikom (PCI DSS 7: servis vidi samo svoju bazu).
# Pokreće se samo pri prvom startu, nad praznim volume-om (docker-entrypoint-initdb.d).
# Bez QR_DB_PASSWORD se preskače (qr-plugin je opcioni profil u docker-compose.yml).
# Bez "exit": entrypoint skriptu bez execute bita (Windows checkout) učitava sa ".".
#
# Postojeći volume ne dobija bazu sam: jednom (posle "docker compose up -d postgres" sa
# QR_DB_PASSWORD u .env) pokreni
#   docker compose exec postgres sh /docker-entrypoint-initdb.d/15-qr-plugin.sh
set -eu

if [ -z "${QR_DB_PASSWORD:-}" ]; then
    echo "15-qr-plugin.sh: QR_DB_PASSWORD nije postavljen, qr_plugin_db se ne pravi"
else
    psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER:-postgres}" --dbname postgres \
         -v qr_pw="$QR_DB_PASSWORD" <<'SQL'
CREATE ROLE qr_app LOGIN PASSWORD :'qr_pw';
CREATE DATABASE qr_plugin_db OWNER qr_app;
REVOKE ALL ON DATABASE qr_plugin_db FROM PUBLIC;
SQL
fi

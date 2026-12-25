#!/bin/sh
# Baza za paypal-plugin sa svojim korisnikom (PCI DSS 7: servis vidi samo svoju bazu).
# Pokreće se samo pri prvom startu, nad praznim volume-om (docker-entrypoint-initdb.d).
# Bez PAYPAL_DB_PASSWORD se preskače (paypal-plugin je opcioni profil u docker-compose.yml).
# Bez "exit": entrypoint skriptu bez execute bita (Windows checkout) učitava sa ".".
#
# Postojeći volume ne dobija bazu sam: jednom (posle "docker compose up -d postgres" sa
# PAYPAL_DB_PASSWORD u .env) pokreni
#   docker compose exec postgres sh /docker-entrypoint-initdb.d/16-paypal-plugin.sh
set -eu

if [ -z "${PAYPAL_DB_PASSWORD:-}" ]; then
    echo "16-paypal-plugin.sh: PAYPAL_DB_PASSWORD nije postavljen, paypal_plugin_db se ne pravi"
else
    psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER:-postgres}" --dbname postgres \
         -v pp_pw="$PAYPAL_DB_PASSWORD" <<'SQL'
CREATE ROLE paypal_app LOGIN PASSWORD :'pp_pw';
CREATE DATABASE paypal_plugin_db OWNER paypal_app;
REVOKE ALL ON DATABASE paypal_plugin_db FROM PUBLIC;
SQL
fi

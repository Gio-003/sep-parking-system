#!/bin/sh
# Baze za acquirer-bank i card-plugin, svaka sa svojim korisnikom (PCI DSS 7: servis vidi samo
# svoju bazu). Pokreće se samo pri prvom startu, nad praznim volume-om (docker-entrypoint-initdb.d).
# Lozinke se predaju kao psql promenljive (:'...'), pa se ne ubacuju u SQL kao tekst.
#
# Kolege dodaju svoje baze u zasebnu skriptu u ovom direktorijumu (npr. 30-psp.sh za sep_db;
# parking_db pravi 20-parking.sh), po istom obrascu.
set -eu

: "${BANK_DB_PASSWORD:?BANK_DB_PASSWORD nije postavljen}"
: "${CARD_DB_PASSWORD:?CARD_DB_PASSWORD nije postavljen}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
     -v bank_pw="$BANK_DB_PASSWORD" -v card_pw="$CARD_DB_PASSWORD" <<'SQL'
CREATE ROLE bank_app LOGIN PASSWORD :'bank_pw';
CREATE DATABASE bank_db OWNER bank_app;
REVOKE ALL ON DATABASE bank_db FROM PUBLIC;

CREATE ROLE card_app LOGIN PASSWORD :'card_pw';
CREATE DATABASE card_plugin_db OWNER card_app;
REVOKE ALL ON DATABASE card_plugin_db FROM PUBLIC;
SQL

#!/bin/sh
# Baza za parking-backend sa svojim korisnikom (PCI DSS 7: servis vidi samo svoju bazu).
# Pokreće se samo pri prvom startu, nad praznim volume-om (docker-entrypoint-initdb.d), posle
# 10-card-payment.sh. Lozinka se predaje kao psql promenljiva (:'...'), ne kao SQL tekst.
# Bez PARKING_DB_PASSWORD se preskače (parking je opcioni profil u docker-compose.yml).
# Bez "exit": entrypoint skriptu bez execute bita (Windows checkout) učitava sa ".", pa bi exit
# prekinuo i sam entrypoint.
#
# Postojeći volume (napravljen pre ove skripte) ne dobija bazu sam: tada jednom
#   docker compose exec postgres sh /docker-entrypoint-initdb.d/20-parking.sh
# (posle "docker compose up -d postgres" sa PARKING_DB_PASSWORD u .env), ili docker compose down -v
# (briše i bazu banke, pa test kartice dobijaju nove CVV-ove).
set -eu

if [ -z "${PARKING_DB_PASSWORD:-}" ]; then
    echo "20-parking.sh: PARKING_DB_PASSWORD nije postavljen, parking_db se ne pravi"
else
    psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER:-postgres}" --dbname postgres \
         -v parking_pw="$PARKING_DB_PASSWORD" <<'SQL'
CREATE ROLE parking_app LOGIN PASSWORD :'parking_pw';
CREATE DATABASE parking_db OWNER parking_app;
REVOKE ALL ON DATABASE parking_db FROM PUBLIC;
SQL
fi

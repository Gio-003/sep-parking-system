#!/bin/sh
# Pri startu kontejnera upisuje config.json iz env varijable API_URL (ključ CONFIG_KEY iz image-a).
# Pokreće se pre envsubst-a nginx šablona (20-...), pa neispravan API_URL zaustavlja start pre
# nego što dospe u CSP. Dozvoljen je samo http(s) URL od bezbednih znakova (bez navodnika,
# razmaka, ;, ? i #), da ne može da se ubaci ni u JSON ni u CSP zaglavlje. Samo origin
# (šema, host, port), bez putanje: CSP izvor sa putanjom bez završne / bi pokrio samo tu putanju.
set -eu

: "${API_URL:?API_URL nije postavljen}"
: "${CONFIG_KEY:?CONFIG_KEY nije postavljen}"

case "$API_URL" in
  http://?*|https://?*) ;;
  *) echo "05-config-json: API_URL mora biti http(s) URL: $API_URL" >&2; exit 1 ;;
esac
case "$API_URL" in
  *[!A-Za-z0-9.:/_-]*) echo "05-config-json: API_URL sadrži nedozvoljene znakove: $API_URL" >&2; exit 1 ;;
esac

# bez završne kose crte (isto radi i aplikacija); šablon nginx-a (zaseban proces) dobija
# originalnu vrednost, što je u CSP-u isto za origin.
API_URL="${API_URL%/}"
case "${API_URL#*://}" in
  */*) echo "05-config-json: API_URL mora biti samo origin (bez putanje): $API_URL" >&2; exit 1 ;;
esac

printf '{ "%s": "%s" }\n' "$CONFIG_KEY" "$API_URL" > /usr/share/nginx/html/config.json
echo "05-config-json: $CONFIG_KEY=$API_URL"

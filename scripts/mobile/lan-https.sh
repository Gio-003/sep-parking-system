#!/usr/bin/env bash
#
# HTTPS za mobilnu aplikaciju banke na telefonu (iPhone/Android u istoj Wi-Fi mreži).
# Safari i Chrome dozvoljavaju kameru samo preko HTTPS-a, a telefon laptopu pristupa preko
# IP adrese. Interni CA (scripts/mtls) važi samo za localhost, pa se ovde pravi zaseban razvojni
# CA ("SEP Mobile Dev CA") ograničen na privatne IP adrese i sertifikat za IP adresu laptopa.
#
#   scripts/mobile/lan-https.sh [IP]        # bez IP-a: adresa laptopa na en0 (macOS)
#
# Izlaz u certs/mobile/ (gitignored): ca.crt (instalira se na telefon), ca.key, lan.crt, lan.key.
# U korenski .env upisuje MOBILE_LAN_ORIGIN=https://<IP>:4443 za servis mobile-lan u
# docker-compose.yml (profil mobile-lan). CA se pravi samo jednom; pri promeni IP-a se pravi
# samo novi sertifikat, pa telefon ne mora ponovo da instalira CA.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT="$ROOT/certs/mobile"
PORT=4443

IP="${1:-}"
if [ -z "$IP" ]; then
    IP="$(ipconfig getifaddr en0 2>/dev/null || true)"
fi
if ! [[ "$IP" =~ ^(10|172|192)\.[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}$ ]]; then
    echo "Navedi privatnu IP adresu laptopa: $0 192.168.x.y" >&2
    exit 2
fi

mkdir -p "$OUT"
umask 077
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

if [ ! -f "$OUT/ca.key" ]; then
    cat > "$WORK/ca.cnf" <<'CNF'
[req]
distinguished_name = dn
prompt = no
[dn]
CN = SEP Mobile Dev CA
O = SEP projekat
[v3_ca]
basicConstraints = critical, CA:true, pathlen:0
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash
nameConstraints = critical, @nc
[nc]
permitted;IP.0 = 10.0.0.0/255.0.0.0
permitted;IP.1 = 172.16.0.0/255.240.0.0
permitted;IP.2 = 192.168.0.0/255.255.0.0
CNF
    openssl ecparam -name prime256v1 -genkey -noout -out "$OUT/ca.key"
    openssl req -x509 -new -key "$OUT/ca.key" -sha256 -days 825 -config "$WORK/ca.cnf" \
        -extensions v3_ca -out "$OUT/ca.crt"
    echo "Napravljen novi CA: $OUT/ca.crt (instaliraj ga na telefon)"
fi

cat > "$WORK/lan.cnf" <<CNF
[req]
distinguished_name = dn
prompt = no
[dn]
CN = $IP
O = SEP projekat
[v3_leaf]
basicConstraints = critical, CA:false
keyUsage = critical, digitalSignature
extendedKeyUsage = serverAuth
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid
subjectAltName = IP:$IP
CNF
openssl ecparam -name prime256v1 -genkey -noout -out "$OUT/lan.key"
openssl req -new -key "$OUT/lan.key" -config "$WORK/lan.cnf" -out "$WORK/lan.csr"
# iOS prihvata serverski sertifikat od najviše 825 dana
openssl x509 -req -in "$WORK/lan.csr" -CA "$OUT/ca.crt" -CAkey "$OUT/ca.key" \
    -set_serial "0x$(openssl rand -hex 16)" -days 397 -sha256 \
    -extfile "$WORK/lan.cnf" -extensions v3_leaf -out "$OUT/lan.crt" 2>/dev/null
openssl verify -CAfile "$OUT/ca.crt" "$OUT/lan.crt" >/dev/null
# nginx u kontejneru (korisnik 101) čita ključ; certs/ nikad ne ulazi u image
chmod 644 "$OUT/ca.crt" "$OUT/lan.crt" "$OUT/lan.key"

ORIGIN="https://$IP:$PORT"
ENV_FILE="$ROOT/.env"
touch "$ENV_FILE"
grep -v '^MOBILE_LAN_ORIGIN=' "$ENV_FILE" > "$WORK/env" || true
echo "MOBILE_LAN_ORIGIN=$ORIGIN" >> "$WORK/env"
cat "$WORK/env" > "$ENV_FILE"

echo "Sertifikat za $IP je u $OUT; u .env je MOBILE_LAN_ORIGIN=$ORIGIN"
echo
echo "Dalje:"
echo "  1. docker compose --profile qr --profile mobile-lan up -d --wait"
echo "  2. Prebaci $OUT/ca.crt na telefon (AirDrop), instaliraj profil i uključi poverenje"
echo "  3. Na telefonu otvori $ORIGIN"

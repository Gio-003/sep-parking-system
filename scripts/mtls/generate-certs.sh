#!/usr/bin/env bash
#
# Pravi interni CA i sertifikate za mTLS između plugin-a (card-plugin, qr-plugin) i acquirer-bank-e.
#
#   scripts/mtls/generate-certs.sh [--force] [--out DIR]
#
# Izlaz (podrazumevano certs/ u korenu repoa, gitignored):
#   ca.crt                         CA sertifikat (za truststore i Windows trust store)
#   ca.key                         privatni ključ CA-a: čuvati, nikad ne deliti ni commitovati
#   acquirer-bank-keystore.p12     ključ + sertifikat banke + lanac (PKCS12)
#   acquirer-bank-truststore.p12   samo CA (PKCS12)
#   card-plugin-keystore.p12       ključ + sertifikat plugina + lanac (PKCS12)
#   card-plugin-truststore.p12     samo CA (PKCS12)
#   qr-plugin-keystore.p12         klijentski sertifikat qr-plugin-a (add-client-cert.sh)
#   qr-plugin-truststore.p12       samo CA (PKCS12)
#   passwords.env                  lozinke i putanje, u obliku za .env modula
#
# CA ima kritičan nameConstraints: važi samo za localhost, acquirer-bank, card-plugin i
# 127.0.0.1. Ako se doda u Windows trust store, ne može da potpiše važeći sertifikat ni za
# jedan drugi domen.
#
# Traži OpenSSL >= 3.2 (zbog -jdktrust: bez njega Java učita PKCS12 truststore kao prazan).

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT="$REPO_ROOT/certs"
FORCE=0

while [ $# -gt 0 ]; do
    case "$1" in
        --force) FORCE=1 ;;
        --out) shift; OUT="$1" ;;
        -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
        *) echo "Nepoznat argument: $1" >&2; exit 2 ;;
    esac
    shift
done

CA_DAYS=1095
LEAF_DAYS=825

command -v openssl >/dev/null || { echo "openssl nije pronađen" >&2; exit 1; }
if ! openssl pkcs12 -help 2>&1 | grep -q -- '-jdktrust'; then
    echo "Potreban je OpenSSL >= 3.2 (opcija pkcs12 -jdktrust). Trenutno: $(openssl version)" >&2
    exit 1
fi

if [ -e "$OUT/ca.key" ] && [ "$FORCE" -ne 1 ]; then
    echo "$OUT već sadrži CA. Ponovno generisanje poništava sve postojeće sertifikate;" >&2
    echo "pokreni sa --force ako je to namera." >&2
    exit 1
fi

umask 077
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
# Sve se pravi u $NEW i kopira u $OUT tek kad sve uspe, da prekid ne ostavi pola izlaza.
NEW="$WORK/out"
mkdir -p "$NEW"

# Apsolutna putanja u obliku koji razume Java (C:/... na Windows-u)
java_path() {
    if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi
}

# ---------- CA ----------
cat > "$WORK/ca.cnf" <<'EOF'
[req]
distinguished_name = dn
prompt = no
[dn]
CN = SEP Internal CA
O = SEP projekat
[v3_ca]
basicConstraints = critical, CA:true, pathlen:0
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash
nameConstraints = critical, @nc
[nc]
permitted;DNS.0 = localhost
permitted;DNS.1 = acquirer-bank
permitted;DNS.2 = card-plugin
permitted;IP.0 = 127.0.0.1/255.255.255.255
EOF

openssl ecparam -name prime256v1 -genkey -noout -out "$NEW/ca.key"
openssl req -x509 -new -key "$NEW/ca.key" -sha256 -days "$CA_DAYS" \
    -config "$WORK/ca.cnf" -extensions v3_ca -out "$NEW/ca.crt"

# ---------- sertifikati servisa ----------
# $1 = ime servisa (ujedno CN i DNS ime u docker mreži), $2 = prefiks promenljivih za lozinke
issue() {
    local name="$1"
    cat > "$WORK/$name.cnf" <<EOF
[req]
distinguished_name = dn
prompt = no
[dn]
CN = $name
O = SEP projekat
[v3_leaf]
basicConstraints = critical, CA:false
keyUsage = critical, digitalSignature
extendedKeyUsage = serverAuth, clientAuth
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid
subjectAltName = DNS:localhost, DNS:$name, IP:127.0.0.1
EOF
    openssl ecparam -name prime256v1 -genkey -noout -out "$WORK/$name.key"
    openssl req -new -key "$WORK/$name.key" -config "$WORK/$name.cnf" -out "$WORK/$name.csr"
    openssl x509 -req -in "$WORK/$name.csr" -CA "$NEW/ca.crt" -CAkey "$NEW/ca.key" \
        -set_serial "0x$(openssl rand -hex 16)" -days "$LEAF_DAYS" -sha256 \
        -extfile "$WORK/$name.cnf" -extensions v3_leaf -out "$WORK/$name.crt" 2>/dev/null
    openssl verify -CAfile "$NEW/ca.crt" "$WORK/$name.crt" >/dev/null

    local ks_pw ts_pw
    ks_pw="$(openssl rand -hex 24)"
    ts_pw="$(openssl rand -hex 24)"
    openssl pkcs12 -export -name "$name" -in "$WORK/$name.crt" -inkey "$WORK/$name.key" \
        -certfile "$NEW/ca.crt" -out "$NEW/$name-keystore.p12" -passout "pass:$ks_pw"
    openssl pkcs12 -export -nokeys -name sep-internal-ca -in "$NEW/ca.crt" \
        -jdktrust anyExtendedKeyUsage -out "$NEW/$name-truststore.p12" -passout "pass:$ts_pw"

    printf -v "${2}_KS_PW" '%s' "$ks_pw"
    printf -v "${2}_TS_PW" '%s' "$ts_pw"
}

issue acquirer-bank BANK
issue card-plugin CARD

cat > "$NEW/passwords.env" <<EOF
# --- acquirer-bank/.env ---
BANK_TLS_KEYSTORE=$(java_path "$OUT/acquirer-bank-keystore.p12")
BANK_TLS_KEYSTORE_PASSWORD=$BANK_KS_PW
BANK_TLS_TRUSTSTORE=$(java_path "$OUT/acquirer-bank-truststore.p12")
BANK_TLS_TRUSTSTORE_PASSWORD=$BANK_TS_PW

# --- card-plugin/.env ---
CARD_TLS_KEYSTORE=$(java_path "$OUT/card-plugin-keystore.p12")
CARD_TLS_KEYSTORE_PASSWORD=$CARD_KS_PW
CARD_TLS_TRUSTSTORE=$(java_path "$OUT/card-plugin-truststore.p12")
CARD_TLS_TRUSTSTORE_PASSWORD=$CARD_TS_PW
EOF

mkdir -p "$OUT"
rm -f "$OUT/ca.crt" "$OUT/ca.key" "$OUT/passwords.env" "$OUT"/*.p12
cp "$NEW"/* "$OUT"/

# qr-plugin samo zove banku: klijentski sertifikat istim CA-om (vidi add-client-cert.sh)
"$SCRIPT_DIR/add-client-cert.sh" qr-plugin QR --out "$OUT" >/dev/null

echo "Sertifikati su u $OUT"
echo
echo "Dodaj u .env fajlove (isti sadržaj je u $OUT/passwords.env):"
echo
cat "$OUT/passwords.env"
echo
echo "Da bi browser verovao formi na https://localhost:8082 (Windows, trenutni korisnik):"
echo "  certutil -user -addstore Root \"$(java_path "$OUT/ca.crt")\""

#!/usr/bin/env bash
#
# Klijentski sertifikat za servis koji samo ZOVE mTLS port banke (npr. qr-plugin), potpisan
# postojećim internim CA-om iz certs/. Ostali sertifikati i CA se ne menjaju, pa CA koji je već
# u trust store-u (browser, Keychain) i dalje važi.
#
#   scripts/mtls/add-client-cert.sh <ime> <PREFIKS> [--out DIR]
#   scripts/mtls/add-client-cert.sh qr-plugin QR
#
# CN je <ime> (banka ga proverava u bank.mtls.allowed-clients). SAN je samo localhost i
# 127.0.0.1, jer servis nema svoj mTLS server, a CA-ov nameConstraints ne dozvoljava druga imena.
# Pravi <ime>-keystore.p12 i <ime>-truststore.p12 i dopisuje lozinke u passwords.env
# (<PREFIKS>_TLS_KEYSTORE, <PREFIKS>_TLS_KEYSTORE_PASSWORD, ...).
# Traži OpenSSL >= 3.2 (zbog -jdktrust), kao generate-certs.sh.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT="$(cd "$SCRIPT_DIR/../.." && pwd)/certs"
NAME="${1:-}"
PREFIX="${2:-}"
shift 2 || true
while [ $# -gt 0 ]; do
    case "$1" in
        --out) shift; OUT="$1" ;;
        *) echo "Nepoznat argument: $1" >&2; exit 2 ;;
    esac
    shift
done

if ! [[ "$NAME" =~ ^[a-z][a-z0-9-]{1,40}$ ]] || ! [[ "$PREFIX" =~ ^[A-Z][A-Z0-9_]{0,20}$ ]]; then
    echo "Upotreba: $0 <ime> <PREFIKS>   (npr. $0 qr-plugin QR)" >&2
    exit 2
fi
if [ ! -f "$OUT/ca.key" ] || [ ! -f "$OUT/ca.crt" ]; then
    echo "$OUT nema CA; prvo pokreni scripts/mtls/generate-certs.sh" >&2
    exit 1
fi

java_path() {
    if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi
}

umask 077
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

cat > "$WORK/leaf.cnf" <<CNF
[req]
distinguished_name = dn
prompt = no
[dn]
CN = $NAME
O = SEP projekat
[v3_leaf]
basicConstraints = critical, CA:false
keyUsage = critical, digitalSignature
extendedKeyUsage = clientAuth
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid
subjectAltName = DNS:localhost, IP:127.0.0.1
CNF

openssl ecparam -name prime256v1 -genkey -noout -out "$WORK/leaf.key"
openssl req -new -key "$WORK/leaf.key" -config "$WORK/leaf.cnf" -out "$WORK/leaf.csr"
openssl x509 -req -in "$WORK/leaf.csr" -CA "$OUT/ca.crt" -CAkey "$OUT/ca.key" \
    -set_serial "0x$(openssl rand -hex 16)" -days 825 -sha256 \
    -extfile "$WORK/leaf.cnf" -extensions v3_leaf -out "$WORK/leaf.crt" 2>/dev/null
openssl verify -CAfile "$OUT/ca.crt" "$WORK/leaf.crt" >/dev/null

KS_PW="$(openssl rand -hex 24)"
TS_PW="$(openssl rand -hex 24)"
openssl pkcs12 -export -name "$NAME" -in "$WORK/leaf.crt" -inkey "$WORK/leaf.key" \
    -certfile "$OUT/ca.crt" -out "$OUT/$NAME-keystore.p12" -passout "pass:$KS_PW"
openssl pkcs12 -export -nokeys -name sep-internal-ca -in "$OUT/ca.crt" \
    -jdktrust anyExtendedKeyUsage -out "$OUT/$NAME-truststore.p12" -passout "pass:$TS_PW"

# stare vrednosti za isti prefiks se uklanjaju, pa se nove dopisuju
touch "$OUT/passwords.env"
grep -v "^${PREFIX}_TLS_" "$OUT/passwords.env" | sed "/^# --- $NAME\/.env ---$/d" > "$WORK/passwords.env" || true
cat >> "$WORK/passwords.env" <<ENV

# --- $NAME/.env ---
${PREFIX}_TLS_KEYSTORE=$(java_path "$OUT/$NAME-keystore.p12")
${PREFIX}_TLS_KEYSTORE_PASSWORD=$KS_PW
${PREFIX}_TLS_TRUSTSTORE=$(java_path "$OUT/$NAME-truststore.p12")
${PREFIX}_TLS_TRUSTSTORE_PASSWORD=$TS_PW
ENV
cp "$WORK/passwords.env" "$OUT/passwords.env"

echo "Klijentski sertifikat $NAME je u $OUT ($NAME-keystore.p12, $NAME-truststore.p12)."
echo "Lozinke (${PREFIX}_TLS_*) su dopisane u $OUT/passwords.env."

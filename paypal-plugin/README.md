# paypal-plugin (port 8086)

PSP plugin za PayPal (Orders v2, sandbox). Ugovor sa Core-om: ../docs/card-plugin-api.md, prefiks `/paypal`, `method: "PAYPAL"`.

## Pokretanje
1. developer.paypal.com: REST aplikacija i test nalozi (business i personal).
2. `scripts/mtls/generate-certs.sh --force` (pravi nove sertifikate za SVE servise, pa prepisati lozinke u sve .env fajlove).
3. Baza `paypal_plugin_db`, pa `cp .env.example .env` i popuniti.
4. U `psp-backend/.env` dodati `PSP_PAYPAL_PLUGIN_TOKEN`.
5. `./mvnw test`, zatim `./mvnw spring-boot:run`.
6. U dashboard-u pretplatiti klijenta na PayPal.

## Tok statusa
INITIATED → PENDING → CAPTURING → SUCCESS / FAILED / ERROR; iz PENDING i FAILED (otkazano) ili EXPIRED.

## Šta nije urađeno
- Refundacija (treba i nova funkcionalnost u Core-u i parkingu); capture ID se čuva.
- Kurs RSD/EUR je fiksan (`PAYPAL_RSD_PER_EUR`), kupac ga ne vidi pre odlaska na PayPal.
- Endpoint u Core-u za unos `paypalMerchantId` po klijentu (bez njega sve ide na nalog REST aplikacije).
- ShedLock za više instanci reconciler-a.

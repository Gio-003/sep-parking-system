# qr-plugin

PSP plugin za plaćanje IPS QR kodom (Spring Boot, port **8084**, baza `qr_plugin_db`). Implementira isti generički ugovor sa PSP Core-om kao `card-plugin` ([docs/card-plugin-api.md](../docs/card-plugin-api.md), prefiks `/qr`), pa ga Core nudi u checkout-u bez izmena u kodu Core-a, čim je podešen (`psp.plugins.qr.*`). Ceo tok QR plaćanja: [docs/qr-placanje.md](../docs/qr-placanje.md).

Razlika od kartice je samo u koraku 4 specifikacije:
- banka umesto forme za karticu prikazuje stranicu sa QR kodom (`bank-payment-form`, `/qr/:paymentId`);
- kupac plaća skeniranjem u mobilnoj aplikaciji banke (`bank-mobile`).

Banka za QR ne šalje callback. Plugin sam proverava konačan status (spec: "PSP mora imati mehanizam kojim proverava konačan status QR transakcije").

## Pokretanje

Potrebna je PostgreSQL baza `qr_plugin_db` i klijentski sertifikat plugina (`certs/qr-plugin-*.p12`).
- Na novom okruženju sertifikat pravi `scripts/mtls/generate-certs.sh`.
- Uz postojeći CA ga pravi `scripts/mtls/add-client-cert.sh qr-plugin QR`.

U Docker-u plugin radi u profilu `qr` (vidi [docker/README.md](../docker/README.md#plaćanje-qr-kodom-profil-qr)), jer je mTLS port banke (9082) dostupan samo u docker mreži.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # lokalno (banka mora biti dostupna na 9082)
./mvnw test
```

| Varijabla | Značenje |
| --- | --- |
| `QR_DB_PASSWORD` | lozinka baze (`QR_DB_URL` i `QR_DB_USERNAME` su opcioni) |
| `PSP_INTERNAL_TOKEN` | `X-Internal-Token` sa Core-om, najmanje 32 karaktera; isti kao `PSP_QR_PLUGIN_TOKEN` u `psp-backend/.env` |
| `QR_BANK_URL` | mTLS port banke (podrazumevano `https://localhost:9082`, u Docker-u `https://acquirer-bank:9082`) |
| `QR_CORE_URL`, `QR_CORE_PUBLIC_URL` | Core za pozive server-server i za browser kupca |
| `QR_TLS_KEYSTORE`, `QR_TLS_KEYSTORE_PASSWORD`, `QR_TLS_TRUSTSTORE`, `QR_TLS_TRUSTSTORE_PASSWORD` | klijentski sertifikat plugina (`CN=qr-plugin`) i interni CA |

## Putanje

| Putanja | Ko zove | Zaštita |
| --- | --- | --- |
| `POST /qr/api/payments` | PSP Core: init | `X-Internal-Token` |
| `GET /qr/api/payments/{pspTransactionId}` | PSP Core: status | `X-Internal-Token` |
| `GET /qr/return?paymentId=` | browser kupca, sa stranice sa QR kodom | nema; status iz URL-a se ignoriše |

## Kako radi

1. **Init**: upiše red sa novim STAN-om i `pspTimestamp`-om, pa zove banku `POST /bank/api/qr-payment-requests` (mTLS, sertifikat `qr-plugin`).
   - Banka utvrdi iznos u RSD (srednji kurs NBS) i poziv na broj (model 97), pa vrati PAYMENT_URL stranice sa QR kodom.
   - Ponovljen init šalje isti STAN i `pspTimestamp`, pa banka vraća isti QR.
2. **Provera statusa** (`Reconciler`, na 5 s): za sva plaćanja koja čekaju uplatu pita banku `GET /bank/api/transactions` (MERCHANT_ID + STAN + PSP_TIMESTAMP). Kad banka ima ishod (RESERVED, DECLINED, EXPIRED, ERROR), upisuje ga atomskim UPDATE-om i javlja Core-u sa `method: "QR"`. Isti prolaz ponovo šalje Core-u neisporučene statuse.
3. **Povratak kupca**: stranica sa QR kodom, kad vidi ishod, šalje kupca na `/qr/return`. Plugin proveri status kod banke, javi ga Core-u, pa kupca preusmeri na Core (`/checkout/{id}/return`).

Zajednički delovi sa `card-plugin`-om (init, upit banci, javljanje Core-u, `X-Internal-Token`, mTLS klijent) su namerno isti kod u zasebnom servisu: svaki način plaćanja je nezavisan plugin (spec: "svaki vid plaćanja predstavlja jedan plug-in").

## Testovi

| Klasa | Šta pokriva |
| --- | --- |
| `QrPaymentFlowTest` (WireMock banka i Core) | init traži QR zahtev od banke, ponovljen init; nepoznat prodavac; provera statusa javlja uplatu Core-u sa metodom QR; povratak kupca |
| `BankClientMtlsTest` | pozivi banci samo sa klijentskim sertifikatom, provera sertifikata banke |
| `InternalTokenRoutingTest` | `/qr/api/**` traži token, povratak kupca ne |

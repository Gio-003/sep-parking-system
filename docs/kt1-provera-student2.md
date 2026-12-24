# KT1: provera dela studenta 2 (plaćanje karticom i validacija forme)

Provereno 3. 12. 2026 prema specifikaciji "SEP - Specifikacija 2026/2027", poglavlje "Plaćanje platnom karticom" i tabela "Kontrolne tačke" (tročlani tim).

Stanje testova u trenutku provere: `bank-payment-form` 82/82, `acquirer-bank` 108/108 (sa Dockerom), `card-plugin` 67/67. Posle uvođenja mTLS-a (5. 12. 2026): 82, 127 i 86.

## Ispunjeno

| Specifikacija | Kako je urađeno |
| --- | --- |
| 2. PSP šalje banci MERCHANT_ID, AMOUNT, CURRENCY, STAN, PSP_TIMESTAMP | card-plugin init. STAN dolazi iz sekvence `card_stan_seq`, bankin MERCHANT_ID iz `configJson` (`acquirerMerchantId`) |
| 3. Banka proverava zahtev i MERCHANT_ID, vraća PAYMENT_URL i PAYMENT_ID | `POST /bank/api/payment-requests`. Nepoznat prodavac dobija 422 |
| 4. Forma traži PAN, SECURITY_CODE, CARD_HOLDER_NAME i datum važenja | Angular `bank-payment-form`, ruta `/pay/:paymentId` |
| 4a. Logo-i kartica | Visa, Mastercard, DinaCard. Logo se ističe po BIN-u dok korisnik kuca |
| 4b. Luhn | Proverava se na formi i na serveru banke |
| 4c. MM/YY sa validacijom | Proverava se na formi i na serveru banke. Istekla kartica se odbija |
| 4d. Jedna forma za jednu transakciju, vremenski ograničena, jedan pokušaj | PAYMENT_ID je UUID, `expiresAt` je 15 min, `claimAttempt` je atomski UPDATE. Rešava i dupli klik |
| 4e. Iznos se ne može menjati | Iznos je samo tekst na formi. Banka ga čita iz svoje baze, POST nosi samo podatke kartice |
| 5. Provera kartice, rezervacija sredstava, GLOBAL_TRANSACTION_ID, ACQUIRER_TIMESTAMP | Atomski `AccountRepository.reserve`. Odbijeno plaćanje dobija DECLINED |
| 6. Banka šalje PSP-u status, STAN, GTID, ACQUIRER_TIMESTAMP | Callback banke ide card-plugin-u, koji status potvrdi upitom banci, upiše ga i javi PSP Core-u |
| Status kad PSP ne dobije odgovor (MERCHANT_ID + STAN + PSP_TIMESTAMP) | `GET /bank/api/transactions` i reconciler u card-plugin-u |
| Različite valute | `ExchangeRateProvider` u banci (fiksna tabela kurseva u konfiguraciji) |
| PAN i CVV | Postoje samo u banci i ne loguju se. CVV se ne čuva. Iznosi su `BigDecimal` |

## Nedostaje ili treba popraviti

### 1. ~~Banka ne autentifikuje PSP (tačka 3a)~~: rešeno mTLS-om (5. 12. 2026)

Specifikacija kaže: "Ispravan zahtev podrazumeva validaciju PSP-a (npr. autentikacija pomoću sertifikata ili HMAC ključeva)".

Odluka: **mTLS odmah**, u oba smera (plugin → banka i callback banka → plugin).

- `scripts/mtls/generate-certs.sh` pravi interni CA sa kritičnim `nameConstraints` (localhost, acquirer-bank, card-plugin, 127.0.0.1), sertifikate oba servisa i PKCS12 keystore/truststore u `certs/` (gitignored).
- Banka: 8082 je HTTPS za formu, bez klijentskog sertifikata. 9082 je `client-auth=need`, samo za `/bank/api/**`. Plugin: 8083 ostaje za Core i browser, 9083 je `client-auth=need`, samo za callback.
- Na mTLS portu se pored lanca proveravaju CN (`card-plugin`, odnosno `acquirer-bank`) i `nameConstraints` CA-a. JDK ih za root CA ne primenjuje, pa ih proverava `CaNameConstraints` (BouncyCastle).
- Testovi: bez sertifikata, sa sertifikatom drugog CA-a, sa sertifikatom našeg CA-a za drugo ime i sa nedozvoljenim CN-om, sve je odbijeno (`BankMtlsTest`, `PluginMtlsTest`, `PspCallbackClientMtlsTest`, `BankClientMtlsTest`).

### 2. Tok od kraja do kraja (korak 5 plana)

Prema tački 6, PSP koristi API parking sistema da kupca prebaci na stranicu sa statusom. Banka, forma i plugin su spremni, ali:

- psp-backend (student 1) još nema transakcije ni `POST /api/internal/transactions/{id}/status`;
- parking sistem (student 3) ne postoji.

Za KT1 treba bar:

- `docker-compose.yml` za postgres, acquirer-bank, card-plugin i bank-payment-form;
- skripta koja prolazi ceo tok, sa curl-om ili WireMock-om umesto Core-a i parkinga;
- potvrda studenta 1 za [card-plugin-api.md](card-plugin-api.md) (lista "Kolega potvrđuje").

### 3. Zajednički dizajn dokument je zastareo

Dizajn, model podataka i dijagram sekvenci se ocenjuju zajedno, pa moraju da se poklapaju sa kodom. U [SEP KT1 – Dizajn sistema i plaćanje karticom.md](SEP%20KT1%20–%20Dizajn%20sistema%20i%20plaćanje%20karticom.md) treba ispraviti sledeće:

- **Model banke:**
  - `Card` ima `cvvHash` i tokenizovan PAN, a u kodu su `panHmac` + `panLast4` i CVV koji se izvodi ključem `BANK_CVK` i ne čuva se.
  - Kod `BankTransaction` nedostaju status `ERROR` i polja `originalAmount`, `originalCurrency`, `amountRsd`, `exchangeRate`.
- **API tabela:**
  - red 2 je `/plugins/card/init`, treba `/card/api/payments`;
  - red 5 je `/psp/callbacks/bank`, treba `/card/callbacks/bank`;
  - nedostaje `/card/return`.
- **Model podataka:** nedostaje tabela `CardPayment` iz card-plugin-a (baza `card_plugin_db`).
- **Dijagram sekvenci:** treba da prikazuje da je callback samo okidač, upit statusa banci, reconciler i povratak kupca preko plugina.
- **Otvorene stavke:** stavka o trajanju PAYMENT_URL-a je odlučena (15 min, poruka "Rok za plaćanje je istekao"), pa se može štiklirati.

### 4. Necommitovane izmene

- `/card/...` putanje u `acquirer-bank` (`application.properties`, test properties, `PaymentFormApiTest`, README) i `bank-payment-form/src/app/payment/payment-page.spec.ts`;
- `docs/card-plugin-api.md`.

### 5. Sitnice

- Logo-i kartica (`bank-payment-form/public/assets/cards/*.svg`) su reprodukcije. Pred odbranu ih treba zameniti zvaničnim SVG-ovima pod istim imenima.

## Nije deo KT1 (KO, zajedno)

PCI DSS, HTTPS, visoka dostupnost, skaliranje i specijalni slučajevi. Delom su već pokriveni: dupli klik, upit statusa kad callback kasni, zatvoren tab.

Specifikacija kaže da je HTTPS obavezan za ceo sistem. Forma već šalje PAN banci preko HTTPS-a (`https://localhost:8082`), a plugin i banka razgovaraju preko mTLS-a. Na HTTP-u su još ostali sama Angular forma (`ng serve` na 4201), plugin port 8083 (Core i povratak kupca) i Core. Plugin ↔ Core i dalje koristi `X-Internal-Token` i za KO prelazi na mTLS.

## Predlog redosleda

1. ~~Autentifikacija PSP-a u banci (mTLS ili HMAC).~~ Urađeno: mTLS.
2. Ispravka zajedničkog dizajn dokumenta.
3. docker-compose i skripta za ceo tok.
4. Commit preostalih izmena.

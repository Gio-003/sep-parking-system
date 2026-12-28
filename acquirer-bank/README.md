# acquirer-bank

Simulirana Acquirer banka (Spring Boot, baza `bank_db`). Vodi račune kupaca i prodavca, izdaje PAYMENT_URL, validira karticu i rezerviše sredstva. Sluša na dva HTTPS porta: **8082** za formu i **9082** (mTLS) za card-plugin; vidi [TLS i mTLS](#tls-i-mtls).

## Pokretanje

Potrebna je PostgreSQL baza `bank_db` na `localhost:5432` i sertifikati iz `scripts/mtls/generate-certs.sh` (vidi [TLS i mTLS](#tls-i-mtls)).

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # dev: lokalni ključevi i lozinka baze, CVV-ovi u logu
./mvnw test                                             # većina testova radi nad H2; vidi "Testovi"
```

Tajne se čitaju iz `acquirer-bank/.env`, koji se ne commituje. Šablon je [.env.example](.env.example): kopiraj ga u `.env` i popuni. Ključeve generiši sa `openssl rand -base64 48`. Spring učitava `.env` preko `spring.config.import`, relativno u odnosu na radni direktorijum, pa aplikaciju pokreći iz `acquirer-bank/`. Prave env varijable imaju prednost nad `.env`. Bez `.env` i bez `dev` profila aplikacija neće startovati.

| Varijabla | Značenje |
| --- | --- |
| `BANK_DB_PASSWORD` | lozinka za bazu (`BANK_DB_URL` i `BANK_DB_USERNAME` su opcioni) |
| `BANK_PAN_HMAC_KEY` | ključ za HMAC PAN-a, najmanje 32 karaktera |
| `BANK_CVK` | ključ iz kog se računa CVV, najmanje 32 karaktera, različit od `BANK_PAN_HMAC_KEY` |
| `BANK_TLS_KEYSTORE`, `BANK_TLS_KEYSTORE_PASSWORD` | PKCS12 sa ključem i sertifikatom banke (iz `certs/passwords.env`) |
| `BANK_TLS_TRUSTSTORE`, `BANK_TLS_TRUSTSTORE_PASSWORD` | PKCS12 sa internim CA-om (iz `certs/passwords.env`) |

## TLS i mTLS

| Port | TLS | Putanje | Ko zove |
| --- | --- | --- | --- |
| 8082 | HTTPS, bez klijentskog sertifikata | samo `/bank/pay/**` | browser kupca (Angular forma) |
| 9082 | HTTPS, klijentski sertifikat obavezan (`client-auth=need`) | samo `/bank/api/**` | card-plugin |

TLS traži klijentski sertifikat po portu, a ne po putanji, pa su API i forma na različitim portovima. `PortRoutingFilter` vraća 404 za putanju na pogrešnom portu; bez njega bi se API mogao pozvati na 8082, bez sertifikata. Na 9082 `ClientCertificateFilter` posle TLS-a za svaki zahtev traži još dve stvari, a inače vraća 403:

1. Imena u sertifikatu moraju biti u `nameConstraints` CA-a. JDK ograničenja iz root CA-a ne proverava (prihvatio bi sertifikat za `evil.example.com` potpisan našim CA-om), pa ih proverava `CaNameConstraints` (BouncyCastle, RFC 5280).
2. CN mora biti u `bank.mtls.allowed-clients` (`card-plugin`). Lanac do našeg CA-a nije dovoljan, jer isti CA potpisuje i sertifikat banke.

Callback ka pluginu (`bank.psp.callback-url`) ide na mTLS port plugina (9083). Banka šalje svoj sertifikat, a sertifikat plugina proverava i po imenu hosta i po `nameConstraints`.

### Sertifikati

Iz korena repoa:

```bash
scripts/mtls/generate-certs.sh          # pravi certs/ (gitignored); --force pravi sve ispočetka
```

Skripta pravi interni CA (`SEP Internal CA`) sa kritičnim `nameConstraints` (dozvoljeni su samo `localhost`, `acquirer-bank`, `card-plugin` i `127.0.0.1`), sertifikate banke i plugina i za svaki servis keystore i truststore (PKCS12). Na kraju ispiše redove za `.env` oba modula (isti sadržaj je u `certs/passwords.env`). `certs/ca.key` je privatni ključ CA-a: ne deli ga i ne commituj.

### CA u Windows trust store-u (za formu u browseru)

Forma u browseru zove `https://localhost:8082`. Da bi browser verovao sertifikatu banke, CA se dodaje u trust store trenutnog korisnika (Windows pita za potvrdu):

```powershell
certutil -user -addstore Root certs\ca.crt
```

Zbog `nameConstraints` ovaj CA ne može da izda važeći sertifikat ni za jedan drugi domen. Chrome i Edge koriste Windows trust store; Firefox ima svoj (Settings → Privacy & Security → Certificates → Import).

**Uklanjanje** (kad više ne treba, i obavezno pre ponovnog dodavanja posle `generate-certs.sh --force`):

```powershell
certutil -user -store Root "SEP Internal CA"      # prikaži ga i proveri otisak (Cert Hash(sha1))
certutil -user -delstore Root "SEP Internal CA"   # ukloni ga
```

Ako ima više CA-ova sa istim imenom, umesto imena navedi otisak (`Cert Hash(sha1)` iz prvog reda).

### Ručna provera

`curl` koji dolazi uz Git za Windows koristi Schannel. Za 8082 mu treba `--ssl-no-revoke`, jer naš CA nema CRL:

```bash
curl --ssl-no-revoke --cacert certs/ca.crt https://localhost:8082/bank/pay/<paymentId>
```

Schannel ne ume da pošalje klijentski sertifikat iz PKCS12 fajla (`SEC_E_UNKNOWN_CREDENTIALS`), pa se mTLS port proverava `curl`-om sa OpenSSL-om, npr. iz Dockera. `--connect-to` zadržava ime `localhost`, pa važi i provera imena hosta:

```bash
docker run --rm -v "$PWD/certs:/certs:ro" curlimages/curl:8.11.1 \
  --connect-to localhost:9082:host.docker.internal:9082 --cacert /certs/ca.crt \
  --cert-type P12 --cert "/certs/card-plugin-keystore.p12:<CARD_TLS_KEYSTORE_PASSWORD>" \
  "https://localhost:9082/bank/api/transactions?merchantId=BANK-MRC-PARKING-01&stan=1&pspTimestamp=2026-01-01T00:00:00Z"
```

Sa sertifikatom plugina odgovor je 404 "Transakcija nije pronađena" (prošao je mTLS). Sa sertifikatom banke (`acquirer-bank-keystore.p12`) je 403, a bez sertifikata veza pada već u handshake-u.

## Test podaci (seed)

Seed se pokreće samo nad praznom bazom. Svi računi su u RSD. Brojevi kartica su javni test brojevi.

| Vlasnik | Kartica | Važi do | Stanje |
| --- | --- | --- | --- |
| Parking servis d.o.o. (prodavac, `MERCHANT_ID` = `BANK-MRC-PARKING-01`) | — | — | 0 |
| Petar Petrović | Visa `4111 1111 1111 1111` | 12/29 | 100.000 |
| Petar Petrović | DinaCard `9891 0000 0000 0003` | 06/30 | 100.000 (isti račun) |
| Jelena Jovanović | Mastercard `5555 5555 5555 4444` | 12/29 | 50.000 |
| Marko Marković | Visa `4012 8888 8888 1881` | 12/29 | 100 (za test nedovoljnih sredstava) |

CVV se ne čuva. Izračunava se iz PAN-a i datuma isteka pomoću ključa `BANK_CVK`, pa zavisi od ključa. U dev profilu ga seed ispisuje u log pri prvom pokretanju.

**Promena ključeva:** kartice u bazi su upisane sa HMAC-om starog ključa. Ako promeniš `BANK_PAN_HMAC_KEY` ili `BANK_CVK`, isprazni tabele u `bank_db` (`TRUNCATE bank_transaction, payment_request, card, account RESTART IDENTITY CASCADE`) da bi seed ponovo upisao kartice sa novim ključevima.

## API

JSON polja su camelCase. Mapiranje na nazive iz specifikacije:

| JSON polje | Specifikacija |
| --- | --- |
| `merchantId` | `MERCHANT_ID` (bankin, npr. `BANK-MRC-PARKING-01`) |
| `amount` | `AMOUNT` |
| `currency` | `CURRENCY` (ISO 4217) |
| `stan` | `STAN` |
| `pspTimestamp` | `PSP_TIMESTAMP` (ISO-8601, npr. `2026-12-02T10:00:00Z`) |
| `paymentId` | `PAYMENT_ID` (UUID) |
| `paymentUrl` | `PAYMENT_URL` |
| `pan` | `PAN` |
| `securityCode` | `SECURITY_CODE` |
| `cardHolderName` | `CARD_HOLDER_NAME` |
| `expiry` | `EXPIRY` (`MM/YY`) |
| `globalTransactionId` | `GLOBAL_TRANSACTION_ID` (UUID) |
| `acquirerTimestamp` | `ACQUIRER_TIMESTAMP` |

Statusi (`status`): `PENDING`, `RESERVED` (uspeh), `DECLINED`, `ERROR`, `EXPIRED`, `REFUNDED`.

### 1. `POST /bank/api/payment-requests` (card-plugin → banka)

```json
{"merchantId":"BANK-MRC-PARKING-01","amount":250.00,"currency":"RSD","stan":"123456","pspTimestamp":"2026-12-02T10:00:00Z"}
```

| Odgovor | Kada |
| --- | --- |
| `201` `{paymentId, paymentUrl, expiresAt}` | nova forma; `expiresAt` = sada + `bank.payment.ttl` (15 min) |
| `200` (isto telo) | ponovljen isti zahtev (isti `merchantId` + `stan` + `pspTimestamp`, isti iznos i valuta) |
| `409` | isti ključ, a drugačiji iznos ili valuta |
| `404` | nepoznat `merchantId` |
| `400` | neispravna polja (iznos > 0 sa najviše 2 decimale, valuta podržana u kursnoj listi, `stan` 1–32 cifre) |

### 2. `GET /bank/pay/{paymentId}` (forma)

`200` `{paymentId, amount, currency, merchantName, expiresAt}`, `404` nepoznat ID. Za istekao ili iskorišćen zahtev vraća `410` sa `message` i `redirectUrl` za povratak na PSP. Istek se javlja PSP-u callback-om `EXPIRED`, jednom.

### 3. `POST /bank/pay/{paymentId}` (forma → banka)

```json
{"pan":"4111111111111111","securityCode":"123","cardHolderName":"Petar Petrović","expiry":"12/29"}
```

Iznos se ne šalje, banka ga čita iz svoje baze.

1. **Format**: ako bilo šta od ovoga ne prođe, vraća `400` sa `fieldErrors`, a pokušaj se **ne troši**. Odgovor nikad ne sadrži unete vrednosti.
   - PAN: 13–19 cifara i Luhn (greška "Broj kartice nije ispravan"), pa podržan BIN: Visa `4`, Mastercard `51–55` i `2221–2720`, DinaCard `9891`. Za ostale (Amex, Discover, JCB...) greška je "Kartica nije podržana".
   - `expiry`: `MM/YY`
   - CVV: 3 cifre
   - ime: 2–50 slova, razmak, crtica, apostrof

   Ista pravila proverava i forma (`bank-payment-form`).
2. **Jedan pokušaj**: atomski `UPDATE … WHERE attemptUsed = false AND expiresAt > now`. Drugi POST, dupli klik ili istekla forma dobijaju `410`.
3. **Obrada** (pokušaj je potrošen): kartica postoji i aktivna je, `expiry` se poklapa sa karticom, kartica nije istekla (važi do kraja meseca), CVV je ispravan, iznos se konvertuje u RSD i radi se rezervacija (`balance − reserved ≥ amountRsd`). Kupac dobija samo opštu poruku, a interni razlog ide u `bank_transaction.decline_reason`.
4. **Odgovor**: `200` `{paymentId, status, message, redirectUrl}` za `RESERVED`, `DECLINED` i `ERROR`.
5. **Callback** posle commit-a, asinhrono: `POST bank.psp.callback-url` sa `{merchantId, stan, pspTimestamp, paymentId, status, globalTransactionId, acquirerTimestamp}`. Ima 3 pokušaja (pauze 1 s, pa 2 s), posle kojih banka odustaje, a PSP tada pita za status.

**`redirectUrl` je samo za prikaz.** Kupac može da ga izmeni, pa card-plugin i PSP veruju isključivo callback-u ili upitu za status (4).

### 4. `GET /bank/api/transactions?merchantId=&stan=&pspTimestamp=` (card-plugin → banka)

`200` `{paymentId, merchantId, stan, pspTimestamp, amount, currency, status, globalTransactionId, acquirerTimestamp}`, ili `404` ako zahtev ne postoji. Pravila za `status`:

| Stanje u banci | `status` |
| --- | --- |
| postoji ishod (`bank_transaction`) | `RESERVED` / `DECLINED` / `ERROR` / `REFUNDED` |
| forma neiskorišćena, rok nije prošao | `PENDING` |
| forma neiskorišćena, rok prošao | `EXPIRED` |
| pokušaj iskorišćen, ishoda nema, prošlo je < `bank.payment.processing-timeout` (2 min) | `PENDING` |
| pokušaj iskorišćen, ishoda nema, prošlo je ≥ 2 min | `ERROR` (obrada je pukla) |

`pspTimestamp` se skraćuje na mikrosekunde (preciznost Postgres-a), i pri upisu i pri upitu.

### 5. `POST /bank/api/refunds` (card-plugin → banka, mTLS port 9082, CN `card-plugin`)

Otpušta rezervaciju uspešnog plaćanja. Telo: `globalTransactionId`, ili `merchantId` + `stan` + `pspTimestamp` (oba ključa moraju pokazivati na isti red). Samo status `RESERVED` se refundira: atomski `RESERVED → REFUNDED` i `reserved_amount -= amount_rsd`. `DECLINED` i `ERROR` dobijaju `409`. Ponovljen zahtev vraća isti `200` `{paymentId, merchantId, stan, pspTimestamp, globalTransactionId, amount, currency, status: REFUNDED}` i rezervaciju ne menja drugi put. Nepoznata transakcija: `404`. Na portu 8082 putanja ne postoji (`404`).

### Iznos u `bank_transaction`

Čuvaju se `original_amount` i `original_currency` (iz zahteva PSP-a), `amount_rsd` (koliko je rezervisano) i `exchange_rate` (1 za RSD, inače iz `bank.exchange.rates.*`). Konverzija se zaokružuje na 2 decimale, HALF_UP.

### Podešavanja

| Svojstvo | Podrazumevano | Env |
| --- | --- | --- |
| `bank.payment.form-base-url` | `https://localhost:4201/pay/` | `BANK_PAYMENT_FORM_URL` |
| `bank.payment.form-origins` (CORS za `/bank/pay/**`) | `https://localhost:4201` | `BANK_PAYMENT_FORM_ORIGINS` |
| `bank.payment.ttl` | `15m` | |
| `bank.payment.processing-timeout` | `2m` | |
| `bank.psp.callback-url` | `https://localhost:9083/card/callbacks/bank` (mTLS port plugina) | `BANK_PSP_CALLBACK_URL` |
| `bank.psp.return-url` | `https://localhost:8083/card/return` | `BANK_PSP_RETURN_URL` |
| `bank.mtls.port` | `9082` | |
| `bank.mtls.allowed-clients` | `card-plugin` | |
| `bank.mtls.enabled` | `true` (isključuje se samo u testovima; bez ispravnog SSL bundle-a aplikacija ne startuje) | |

Putanje card-plugin-a su opisane u [docs/card-plugin-api.md](../docs/card-plugin-api.md).

## Testovi

- **H2** (bez baze i Dockera): jedinični testovi (Luhn, `MM/YY`, kriptografija) i API testovi `PaymentRequestApiTest` i `PaymentFormApiTest` (MockMvc, pomerljiv sat, mock callback-a).
- **PostgreSQL preko Testcontainers-a** (potreban pokrenut Docker): `AccountReservationTest`, `CardPaymentPostgresTest` (paralelni POST-ovi na istu formu, nedovoljna sredstva, paralelna plaćanja sa istog računa) i `RefundPostgresTest` (dva paralelna refund zahteva smanjuju rezervaciju jednom). **Bez Dockera se ovi testovi preskaču, ne padaju.**
- **mTLS** (bez Dockera i bez fajlova sa diska): `TestPki` pravi sertifikate u memoriji (BouncyCastle). `BankMtlsTest` podiže pravi Tomcat sa oba porta. Proverava da prolazi samo sertifikat plugina, a da se odbijaju poziv bez sertifikata, sertifikat drugog CA-a, sertifikat našeg CA-a za ime van `nameConstraints`, nedozvoljen CN i putanje na pogrešnom portu (i sa `/../`). `PspCallbackClientMtlsTest` (WireMock sa HTTPS-om i obaveznim klijentskim sertifikatom) i `CaNameConstraintsTest` pokrivaju callback i proveru imena.

## Plaćanje IPS QR kodom i mobilna aplikacija

Ceo tok: [docs/qr-placanje.md](../docs/qr-placanje.md). QR koristi isti `PaymentRequest` kao kartica: isti MERCHANT_ID + STAN + PSP_TIMESTAMP, rok, jedan pokušaj i atomska rezervacija. Razlikuje se samo način plaćanja (`method = QR`).

| Putanja | Port | Ko zove | Opis |
| --- | --- | --- | --- |
| `POST /bank/api/qr-payment-requests` | 9082 (mTLS, CN `qr-plugin`) | qr-plugin | novi QR zahtev; iznos u RSD i poziv na broj se utvrđuju odmah |
| `GET /bank/qr/{paymentId}` | 8082 | stranica sa QR kodom | sadržaj i slika IPS QR koda, status, povratak na qr-plugin |
| `POST /bank/mobile/login` | 8082 | bank-mobile | prijava klijenta banke (BCrypt, JWT 30 min, 5 pokušaja u minuti) |
| `GET /bank/mobile/account` | 8082 | bank-mobile | račun prijavljenog klijenta |
| `POST /bank/mobile/qr/preview` | 8082 | bank-mobile | skenirani kod: IPS provera + poklapanje sa zahtevom (račun primaoca, iznos, rok) |
| `POST /bank/mobile/qr/pay` | 8082 | bank-mobile | plaćanje sa računa prijavljenog klijenta, jedan pokušaj |

- **IPS QR** (`common/ips/IpsQr`): generator i validator po NBS formatu.
  - Oznake K, V, C, R, N, I, P, SF, S, RO, u propisanom redosledu.
  - Račun ima 18 cifara (MOD 97), iznos je samo RSD sa decimalnim zarezom, a šifra plaćanja počinje sa 1 ili 2.
  - Poziv na broj je po modelu 97, sa kontrolnim brojem.
  - Kod koji banka generiše prolazi NBS validator (`https://nbs.rs/QRcode/api/qr/v1/validate`, odgovor `OK`).
- **Kurs:** srednji kurs NBS sa javnog API-ja (`bank.exchange.nbs.*`, keš 1 h). Ako API nije dostupan, koristi se tabela `bank.exchange.rates.*`. Isti kurs važi i za karticu.
- **Klijenti mobilne aplikacije** (`BankUser`) su vezani za račune kupaca. U profilu `dev` ih pravi `MobileUserSeeder` (`petar`, `jelena`, `marko`, lozinka `bank.mobile.seed-password`, podrazumevano `Banka123`). JWT tajna je `BANK_MOBILE_JWT_SECRET`; bez nje (i bez profila `dev`) prijava vraća 503.
- **Bez callback-a:** banka za QR ne šalje callback. qr-plugin ishod saznaje upitom `GET /bank/api/transactions`.

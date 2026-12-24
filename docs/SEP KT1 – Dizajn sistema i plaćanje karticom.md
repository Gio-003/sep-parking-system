# SEP KT1 – Dizajn sistema i plaćanje karticom

Dec 1, 2026 · @Gio

## Pregled

KT1 nosi 15 bodova: zajednički dizajn sistema plus jedan pojedinačni deo po studentu. Ovaj dokument pokriva zajednički deo i deo studenta 2 (plaćanje karticom i validacija forme).

| Ko | Zadatak na KT1 |
| --- | --- |
| Svi zajedno | Dizajn sistema, model podataka, dijagram sekvenci |
| Student 1 | PSP Dashboard: klijentski i administratorski portal |
| Student 2 | Plaćanje karticom i validacija forme za plaćanje |
| Student 3 | Parking sistem, aktiviranje parking sesije, plaćanje QR kodom |

Dizajn mora već sada da predvidi stvari koje dolaze na KO: plugin arhitekturu PSP-a, produženje sesije, specijalne slučajeve i PCI DSS. Inače će se model podataka menjati kasnije.

## Arhitektura

PSP je jezgro (klijenti, transakcije, webhook) plus po jedan plugin za svaki način plaćanja, tako da se novi metod dodaje kao novi servis, bez gašenja PSP-a.

&#91;embedded content: arhitektura · parking, PSP sa pluginovima, banka\]

Ispred PSP-a stoji nginx: završava TLS, raspoređuje zahteve round robinom na bar dve PSP instance i ograničava broj zahteva po klijentu (rate limit, potrebno za test performansi 2). PSP i banka se autentifikuju mTLS-om u oba smera: kartica plugin šalje klijentski sertifikat banci, a nginx na ruti za callback (\`ssl\_verify\_client\`) proverava sertifikat banke pre nego što zahtev prosledi dalje. Parking backend se PSP-u predstavlja API ključem. Sistem se deli na bar dva računara.

## Model podataka

Svaki servis ima svoju bazu; veze između servisa idu samo preko ID-jeva (MERCHANT\_ORDER\_ID, PSP transaction ID, STAN, PAYMENT\_ID, GLOBAL\_TRANSACTION\_ID). Iznosi se čuvaju kao `DECIMAL(19,4)` ili u najmanjoj jedinici (centi), nikad kao `float`.

**Parking sistem** (`parking-backend`, baza `parking_db`)

| Entitet | Ključna polja |
| --- | --- |
| AppUser | id, email (unique), fullName, passwordHash (BCrypt), notifyBeforeMinutes (default 5) |
| Vehicle | id, ownerId, registration (normalizovana, unique po vlasniku), label, active |
| ParkingZone | id, code, name, currency, minDurationMinutes, maxDurationMinutes, durationStepMinutes, billingDays, billingStart, billingEnd, extensionAllowed, maxExtensions |
| PriceRule | id, zoneId, fromTime, toTime (može preko ponoći), pricePerHour |
| ParkingOrder | id, merchantOrderId (unique, nasumičan), userId, vehicleId, zoneId, type (NEW / EXTENSION), parentSessionId, durationMinutes, amount, currency, status (CREATED, PENDING, PAID, FAILED, EXPIRED, REFUND\_PENDING, REFUNDED), statusReason, pspTransactionId, paymentPageUrl, paymentMethod, globalTransactionId, acquirerTimestamp, sessionId, statusCheckedAt, createdAt, version |
| OrderEvent | id, orderId, fromStatus, toStatus, source (USER, PSP\_INIT, PSP\_WEBHOOK, PSP\_STATUS, SYSTEM), detail, occurredAt |
| ParkingSession | id, userId, vehicleId, zoneId, initialOrderId, startAt, endAt, extensionCount, amountPaid, currency, pspTransactionId, globalTransactionId, status (ACTIVE, EXPIRED), version (optimističko zaključavanje) |
| SessionStatusHistory | id, sessionId, fromStatus, toStatus, endAt, reason, occurredAt |
| ReceivedWebhook | id, eventId (unique), merchantOrderId, status, result, receivedAt |

**PSP**

| Entitet | Ključna polja |
| --- | --- |
| Merchant (klijent) | id, merchantId, apiKeyHash, successUrl, failedUrl, errorUrl, webhookUrl, mustChangePassword |
| PaymentMethod | id, kod (CARD, QR, PAYPAL, CRYPTO), pluginUrl, aktivan |
| MerchantSubscription | merchantId, paymentMethodId, aktivan, konfiguracija (npr. acquirer MERCHANT\_ID) |
| PspTransaction | id, merchantId, merchantOrderId, amount, currency, metod, status (INITIATED, REDIRECTED, SUCCESS, FAILED, ERROR, EXPIRED), stan, pspTimestamp, paymentId, globalTransactionId, acquirerTimestamp, idempotencyKey (unique merchantId + merchantOrderId) |
| TransactionEvent | id, transactionId, stariStatus, noviStatus, izvor, at (audit trag, PCI DSS 10) |

**Acquirer banka**

| Entitet | Ključna polja |
| --- | --- |
| Account | id, brojRacuna, vlasnik, balance, reserved, currency |
| Card | id, accountId, panHash (+ tokenizovan PAN), last4, expiry, cvvHash, holderName |
| PaymentRequest | paymentId, merchantId (bankin), stan, pspTimestamp, amount, currency, expiresAt, attemptUsed (bool), status, method (CARD / QR), za QR: amountRsd, exchangeRate, qrReference (poziv na broj, model 97) |
| BankUser | id, username, passwordHash (BCrypt), accountId: klijent mobilne aplikacije banke (QR) |
| BankTransaction | globalTransactionId, paymentId, accountId, amount, status (RESERVED, DECLINED), acquirerTimestamp |

PSP i parking sistem nikad ne vide PAN ni CVV: kartice postoje samo u banci. To smanjuje opseg PCI DSS-a na banku i olakšava zahtev 3.

## Dijagram sekvenci: plaćanje karticom

Redirect korisnika (15) služi samo za prikaz poruke; sesiju aktivira isključivo webhook (13), pa zatvoren tab ne gubi plaćanje.

&#91;embedded content: dijagram sekvenci · plaćanje karticom, 15 koraka\]

Neuspešno, isteklo ili otkazano plaćanje vodi ParkingOrder u FAILED ili EXPIRED, a sesija se ne kreira. Ako plaćanje uspe a sesija ne može da se aktivira, order ide u REFUND\_PENDING (refundacija na KO).

## API ugovori

MERCHANT_ID i API_KEY idu u zaglavljima svakog zahteva, a SUCCESS/FAILED/ERROR URL-ove PSP čuva uz klijenta (unose se pri registraciji). Webhook URL i tajnu za potpis klijent podešava sam u PSP dashboard-u. Tako svaki zahtev nosi samo ono što se menja po kupovini (tačka 1a i 1b specifikacije). Detaljni ugovori: [parking-psp-api.md](parking-psp-api.md) (parking ↔ PSP) i [card-plugin-api.md](card-plugin-api.md) (PSP ↔ card plugin).

| # | Poziv | Smer | Telo (bitna polja) | Odgovor |
| --- | --- | --- | --- | --- |
| 1 | `POST /api/v1/transactions` | Parking → PSP | amount, currency, merchantOrderId, merchantTimestamp; zaglavlja X-Merchant-Id, X-Api-Key; idempotentno po merchantId + merchantOrderId | pspTransactionId, paymentPageUrl (stranica za izbor načina plaćanja, `psp-checkout`), expiresAt |
| 2 | `POST /card/api/payments` | PSP core → card plugin | pspTransactionId, amount, currency, config.acquirerMerchantId; X-Internal-Token | paymentUrl, paymentId, stan, pspTimestamp |
| 3 | `POST /bank/api/payment-requests` | Card plugin → Acquirer | MERCHANT\_ID (bankin), AMOUNT, CURRENCY, STAN, PSP\_TIMESTAMP; mTLS (sertifikat PSP-a) | PAYMENT\_ID, PAYMENT\_URL |
| 4 | `GET /bank/pay/{paymentId}` + `POST /bank/pay/{paymentId}` | Kupac → Acquirer | PAN, SECURITY\_CODE, CARD\_HOLDER\_NAME, EXPIRY | redirect na card plugin (`/card/return`), pa na PSP (`/checkout/{id}/return`) i URL prodavca |
| 5 | `POST /card/callbacks/bank` | Acquirer → card plugin | STAN, PAYMENT\_ID, status, GLOBAL\_TRANSACTION\_ID, ACQUIRER\_TIMESTAMP; mTLS (sertifikat banke) | 200 OK |
| 6 | `POST {webhookUrl}` | PSP → Parking | eventId, merchantOrderId, pspTransactionId, status, amount, currency, globalTransactionId; HMAC-SHA256 potpis (`X-PSP-Signature`) | 2xx (PSP ponavlja do 10 puta, oko 4 h) |
| 7 | `GET /api/v1/transactions?merchantOrderId=…` (ili `?globalTransactionId=…`) | Parking → PSP | — | trenutni status (za proveru kad webhook kasni) |
| 8 | `GET /bank/api/transactions?merchantId&stan&pspTimestamp` | PSP → Acquirer | — | status kod banke (kad PSP ne dobije callback) |

Pravila koja važe za sve pozive:

- Webhook (6) je izvor istine za aktivaciju sesije, ne redirect korisnika na SUCCESS\_URL.
- Svi callback-ovi su idempotentni: isti status dva puta ne menja ništa.
- Iznos se nikad ne uzima iz browsera; PSP ga dobija od parking servera, a banka od PSP-a.

## Forma za plaćanje i validacija (student 2)

Svaka provera se radi dvaput: na frontu radi UX-a, a na serveru banke kao jedina provera kojoj se veruje.

| Zahtev iz specifikacije | Kako |
| --- | --- |
| Logo-i prihvaćenih kartica | Visa, Mastercard, DinaCard prikazani na formi; tip se prepoznaje po BIN prefiksu (4 = Visa, 51–55 i 2221–2720 = Mastercard, 9891 = DinaCard) i isti logo se istakne dok korisnik kuca |
| PAN po Lunovoj formuli | 13–19 cifara, samo cifre posle uklanjanja razmaka, Luhn suma deljiva sa 10 |
| Datum MM/YY | regex `^(0[1-9]\|1[0-2])\/\d{2}$`; kartica važi do poslednjeg dana tog meseca; prošli mesec = odbijeno |
| SECURITY\_CODE | 3 cifre (Amex 4, ako ga podržavate); nikad se ne čuva posle autorizacije (PCI DSS 3.3.1) |
| CARD\_HOLDER\_NAME | obavezno, slova, razmak, crtica, apostrof; 2–50 karaktera |
| Forma vezana za jednu transakciju | PAYMENT\_ID je UUID, jedinstven; forma prikazuje podatke samo za njega |
| Vremensko ograničenje | `expiresAt` = kreiranje + npr. 15 min; posle toga forma vraća ERROR i PSP dobija EXPIRED |
| Samo jedan pokušaj | prvi POST atomski postavlja `attemptUsed = true` (UPDATE … WHERE attemptUsed = false); drugi POST se odbija, što rešava i dupli klik |
| Iznos se ne može menjati | iznos se prikazuje kao tekst, ne kao input; POST forme nosi samo podatke kartice, a iznos banka čita iz PaymentRequest u svojoj bazi |

Posle uspešne validacije banka proverava da li kartica postoji i ima dovoljno sredstava (balance − reserved ≥ amount), u jednoj transakciji povećava `reserved`, generiše GLOBAL\_TRANSACTION\_ID i ACQUIRER\_TIMESTAMP i javlja PSP-u. Rezervacijom se kupovina smatra završenom (bez clearing & settlement).

## Tehnologije i struktura repozitorijuma

Stek je određen po kodu studenta 1 u `sep-parking-system`: Java 17 + Spring Boot 4.2 (Maven) na backendu, Angular 20 + TypeScript na frontendu, PostgreSQL. Isti stek važi za sve nove servise da bi tim delio konfiguraciju, security i JWT.

| Modul | Stanje | Vlasnik | Sadržaj |
| --- | --- | --- | --- |
| `psp-backend` | postoji (grane `kiki_branch`, `development`) | student 1 + zajedno | PSP Core: login, super admin, klijenti; dodaje se `POST /api/v1/transactions`, webhook, audit |
| `psp-dashboard` | postoji | student 1 | Angular portal za klijente i admina |
| `card-plugin` | novo | student 2 | Spring Boot servis: init transakcije prema banci, prijem callback-a, STAN |
| `acquirer-bank` | novo | student 2 | Spring Boot: PaymentRequest, validacija, rezervacija, callback PSP-u; sopstvena baza `bank_db` |
| `bank-payment-form` | novo | student 2 | Angular stranica forme (`/pay/:paymentId`): logo-i, Luhn, MM/YY, CVV |
| `qr-plugin` / `bank-mobile` | postoji (grana `parking-and-qr-payment`) | student 3 | plaćanje IPS QR kodom: PSP plugin i mobilna aplikacija banke kupca; QR zahtevi i API mobilne aplikacije u `acquirer-bank`, stranica sa QR kodom u `bank-payment-form`; [opis i test](qr-placanje.md) |
| `parking-backend` / `parking-frontend` | postoji (grana `parking-and-qr-payment`) | student 3 | parking sistem, obračun cene, sesije, webhook i upit statusa; [README](../parking-backend/README.md), [test](kt1-parking-pokretanje-i-test.md) |

Svaki servis ima svoju bazu u istom PostgreSQL serveru (`sep_db`, `bank_db`, `parking_db`), jer specifikacija traži da PSP i banka budu odvojeni sistemi. Svoj rad otvaraj na posebnoj grani (npr. `card-payment`) granatoj od `development`, ne od `main`.

## Odluke i otvorena pitanja za tim

- [x] Tehnologije: određeno (Java/Spring Boot, Angular, PostgreSQL); proveriti sa timom da li i parking sistem ide istim stekom
- [ ] Odlučeno: svaki način plaćanja je zaseban servis (plugin) registrovan u PSP-u, pa se novi dodaje bez gašenja PSP-a
- [x] Odlučeno i urađeno: PSP ↔ banka preko mTLS-a. Interni CA sa `nameConstraints` pravi `scripts/mtls/generate-certs.sh` (openssl). Sertifikat proverava Spring/Tomcat, na posebnim portovima sa `client-auth=need` (banka 9082 za `/bank/api/**`, plugin 9083 za callback), uz proveru CN-a i `nameConstraints`
- [ ] Trajanje PAYMENT\_URL-a (predlog 15 min) i šta korisnik vidi kad istekne
- [ ] Pravilo za istek parkinga tokom plaćanja produženja (KO, specijalni slučaj 7): predlog je da se produženje računa od starog `endAt`, a ako je sesija u međuvremenu istekla, kreira se nova sesija od trenutka potvrde ili ide refundacija; treba ga ucrtati već u ovaj dijagram
- [ ] Pokretanje na 2 računara: koji servisi idu gde (npr. računar A: parking + banka, računar B: PSP + pluginovi) i Docker Compose po računaru

* [x] Odlučeno: forma banke je Angular aplikacija (`bank-payment-form`) na domenu banke; iznos, rok važenja i jedan pokušaj proverava isključivo `acquirer-bank` server, a Angular validacija služi samo korisniku

## Plan rada u Claude Code (student 2, KT1)

Šest koraka, jedna Claude Code sesija po koraku i commit posle svakog. Banka i forma su prvi jer ne zavise od kolega; integracija sa PSP Core-om dolazi kad student 1 izloži `POST /api/v1/transactions`.

**Pravila rada**

- Svaki prompt počinje sa „Prvo mi pokaži plan”; izmene kreću tek kad plan odobriš.
- Automatsko prihvatanje ostaje isključeno; svaki diff pregledaš i prihvatiš ili odbiješ.
- Posle koraka: pokreni testove, commit na grani `card-payment`, pa `/clear` pre sledećeg koraka (sve bitno je u `CLAUDE.md`, ne u istoriji razgovora).
- Ako Claude krene van koraka (npr. menja `psp-backend` kolege), odbij i vrati ga na zadatak.

### Korak 0: priprema

1. `git checkout development && git pull`, pa `git checkout -b card-payment`.
2. Otvori `sep-parking-system` u VS Code-u i pokreni Claude Code.
3. Kucaj `/init`: Claude pročita repo i napravi `CLAUDE.md`. Na kraj dodaj ovo:

```markdown
## Kontekst projekta
- SEP 2026/27, parking sistem + PSP + banka. Ja sam student 2: plaćanje karticom i validacija forme.
- Moji moduli: acquirer-bank (Spring Boot), bank-payment-form (Angular), card-plugin (Spring Boot).
- Ne menjaj psp-backend ni psp-dashboard bez pitanja; to je kod studenta 1.
- Stek: Java 17, Spring Boot, Maven, PostgreSQL (svaki servis svoja baza), Angular 20.
- PAN i CVV postoje samo u acquirer-bank; nikad ih ne loguj i ne čuvaj CVV.
- Iznosi su BigDecimal, nikad double.
```

### Korak 1: kostur `acquirer-bank`

```
Prvo mi pokaži plan. Napravi novi Maven modul acquirer-bank (Spring Boot, Java 17,
port 8082, baza bank_db) po uzoru na psp-backend. Entiteti: Account, Card,
PaymentRequest, BankTransaction (polja iz CLAUDE.md / dizajn dokumenta).
Dodaj seed sa 3 test računa i karticama čiji PAN prolazi Luhn proveru.
```

### Korak 2: API banke i rezervacija

```
Prvo mi pokaži plan. U acquirer-bank napravi:
1) POST /bank/api/payment-requests (MERCHANT_ID, AMOUNT, CURRENCY, STAN, PSP_TIMESTAMP)
   -> PAYMENT_ID (UUID), PAYMENT_URL, expiresAt = sada + 15 min
2) GET /bank/pay/{paymentId} -> iznos, valuta, naziv prodavca; greška ako je isteklo ili iskorišćeno
3) POST /bank/pay/{paymentId} sa PAN, SECURITY_CODE, CARD_HOLDER_NAME, EXPIRY:
   validacija (Luhn, MM/YY, CVV), atomski attemptUsed, rezervacija sredstava,
   GLOBAL_TRANSACTION_ID + ACQUIRER_TIMESTAMP, callback ka PSP-u
4) GET status po MERCHANT_ID + STAN + PSP_TIMESTAMP
Napiši JUnit testove za Luhn, datum, drugi pokušaj i nedovoljna sredstva.
```

### Korak 3: Angular `bank-payment-form`

```
Prvo mi pokaži plan. Napravi Angular 20 aplikaciju bank-payment-form sa rutom
/pay/:paymentId. Učitaj iznos sa GET /bank/pay/{id} i prikaži ga kao tekst.
Reactive form sa custom validatorima: Luhn, MM/YY (nije istekla), CVV 3 cifre, ime.
Logo-i Visa, Mastercard, DinaCard; istakni prepoznatu karticu po BIN-u dok se kuca.
Stanja: učitavanje, isteklo/iskorišćeno, slanje, rezultat. PAN i CVV ne smeju u
localStorage, URL ni console. Dodaj Jasmine testove za validatore.
```

### Korak 4: `card-plugin`

```
Prvo mi pokaži plan. Napravi Spring Boot servis card-plugin (port 8083):
- prima init od PSP Core-a (pspTransactionId, amount, currency), generiše STAN,
  zove banku i vraća PAYMENT_URL
- prima callback banke, čuva status i javlja PSP Core-u
- ako callback ne stigne, pita banku za status po MERCHANT_ID + STAN + PSP_TIMESTAMP
Ugovor sa PSP Core-om opiši u docs/card-plugin-api.md da ga pokažem studentu 1.
```

### Korak 5: integracija i demo

- Dogovor sa studentom 1 oko `docs/card-plugin-api.md` i registracije plugina u PSP-u.
- Dok parking (student 3) nije gotov, ceo tok se pokreće iz Postmana ili `curl`-a koji glumi parking.
- Prompt: „Napravi docker-compose.yml za postgres, acquirer-bank, card-plugin i bank-payment-form i skriptu koja prolazi ceo tok od init-a do statusa.”

### Posle KT1 (priprema za KO)

- mTLS: interni CA (openssl), keystore/truststore za card-plugin i banku, Spring SSL bundles, `ssl_verify_client` u nginx-u.
- nginx ispred PSP instanci, refundacija, produženje sesije i obaveštenja.

# card-plugin API (ugovor PSP Core ↔ card-plugin)

card-plugin (Spring Boot, port 8083) je PSP plugin za plaćanje karticom. Jedini on razgovara sa acquirer bankom. Core ne zna ništa o banci, a plugin ne zna ništa o prodavčevim success/failed/error URL-ovima.

Ugovor (a) i (b) je generički, pa ga na isti način implementiraju i QR, PayPal i crypto pluginovi. Razlikuje se samo prefiks putanje (`/card`, `/qr`, ...). `qr-plugin` (plaćanje IPS QR kodom) ga implementira sa prefiksom `/qr`, uz `method: "QR"` u (b); vidi [qr-placanje.md](qr-placanje.md).

Ovo je predlog studenta 2. Tačke koje student 1 treba da potvrdi su na kraju, u sekciji "Kolega potvrđuje".

## Opšta pravila

- JSON polja su camelCase (isto kao u psp-backend-u i u acquirer-bank-u).
- Iznos je JSON broj (`BigDecimal`, veći od 0, najviše 2 decimale). Nikad `double`.
- Valuta je ISO 4217. Banka trenutno prihvata `RSD`, `EUR`, `USD` i `CHF`.
- Vreme je ISO-8601 u UTC (`2026-12-02T10:00:00.123456Z`).
- Greške imaju isti oblik kao `ApiError` u acquirer-bank-u, koji je nadskup Springovog podrazumevanog tela greške:
  ```json
  {"timestamp":"…","status":400,"error":"Bad Request","message":"Iznos mora biti veći od 0","fieldErrors":[{"field":"amount","message":"…"}]}
  ```
- Svi pozivi su idempotentni: ponovljen isti zahtev ne menja stanje.

## Putanje

| Putanja | Ko zove | Opis |
| --- | --- | --- |
| `POST /card/api/payments` | PSP Core | (a) init plaćanja |
| `GET /card/api/payments/{pspTransactionId}` | PSP Core | status kod plugina (kad Core ne dobije (b)) |
| `POST /card/api/payments/{pspTransactionId}/refund` | PSP Core | refundacija `SUCCESS` plaćanja |
| `POST /card/callbacks/bank` | acquirer-bank | callback banke (`bank.psp.callback-url`); samo na mTLS portu 9083 |
| `GET /card/return` | browser kupca | (c) povratak posle forme banke (`bank.psp.return-url`) |
| `POST {coreUrl}/api/internal/transactions/{pspTransactionId}/status` | card-plugin | (b) javljanje statusa Core-u |
| `GET {coreUrl}/checkout/{pspTransactionId}/return` | browser kupca | (c) Core preusmerava kupca na URL prodavca |

## Autentifikacija servis ↔ servis

**KT1:** zaglavlje `X-Internal-Token: <tajna>` u oba smera između Core-a i plugina. Tajna dolazi iz env varijable `PSP_INTERNAL_TOKEN` i poredi se u konstantnom vremenu. Pošto je u Core-u `/api/**` `permitAll`, Core dodaje filter koji za ispravan token postavlja `ROLE_PLUGIN`, a kontroler za `/api/internal/**` ima `@PreAuthorize("hasRole('PLUGIN')")`.

**KO:** interni token se ukida. I veza plugin ↔ Core prelazi na **mTLS**, sa istim internim CA koji se koristi za plugin ↔ banka.

Plugin ↔ banka: **mTLS** (interni CA iz `scripts/mtls/generate-certs.sh`). TLS traži klijentski sertifikat po portu, a ne po putanji, pa obe strane imaju poseban port sa `client-auth=need`:

| Port | Putanje | Klijent | Dozvoljen CN |
| --- | --- | --- | --- |
| banka 9082 | `/bank/api/**` | card-plugin | `card-plugin` |
| plugin 9083 | `/card/callbacks/**` | acquirer-bank | `acquirer-bank` |

Plugin 8083 (Core i browser) i banka 8082 (forma, HTTPS bez klijentskog sertifikata) ne traže klijentski sertifikat. Putanja na pogrešnom portu dobija 404. Na mTLS portu se pored lanca proveravaju i CN i `nameConstraints` CA-a, jer ih JDK za root CA sam ne primenjuje. Callback je i sa mTLS-om samo okidač: status se uvek potvrđuje upitom banci. Detalji su u [acquirer-bank/README.md](../acquirer-bank/README.md#tls-i-mtls) i [card-plugin/README.md](../card-plugin/README.md#mtls-sa-bankom).

`GET /card/return` i `GET /checkout/{id}/return` (Core) su javni, jer ih otvara browser kupca. Zato iz njih ne izlazi ništa osim preusmerenja.

## Registracija u Core-u

- `PaymentMethod.pluginUrl` (novo polje). Za `CARD` je `https://localhost:8083/card`, a Core zove `{pluginUrl}/api/payments`.
- `ClientPaymentMethod.configJson` za `CARD` (vidi (d)).

## (a) Init: Core → plugin

`POST /card/api/payments`, zaglavlje `X-Internal-Token`

```json
{
  "pspTransactionId": "3f1c2b9e-6a0d-4c1e-9a43-5b2f0c7d8e11",
  "pspMerchantId": "MRC-8f3a1c92d4e7a1b2",
  "amount": 250.00,
  "currency": "RSD",
  "config": { "acquirerMerchantId": "BANK-MRC-PARKING-01" }
}
```

- `pspTransactionId` je UUID koji generiše Core i ključ je idempotencije.
- `pspMerchantId` služi samo za log i audit. Banci ide `config.acquirerMerchantId`.

Plugin generiše `stan` (6 cifara, jedinstven po `acquirerMerchantId`) i `pspTimestamp`, upisuje ih uz `pspTransactionId`, pa zove banku:

`POST /bank/api/payment-requests` `{merchantId: acquirerMerchantId, amount, currency, stan, pspTimestamp}`

| Odgovor | Kada |
| --- | --- |
| `201` `{pspTransactionId, paymentUrl, paymentId, stan, pspTimestamp, expiresAt}` | nova forma |
| `200` (isto telo) | ponovljen init sa istim `pspTransactionId`, iznosom i valutom. Plugin banci šalje isti `stan` + `pspTimestamp`, pa banka vraća istu formu. |
| `409` | isti `pspTransactionId`, a drugačiji iznos, valuta ili prodavac; ili je plaćanje sa tim `pspTransactionId` već završeno (npr. posle `422`) |
| `422` | banka ne poznaje `acquirerMerchantId` (banka je vratila 404), dakle pogrešna konfiguracija. Plaćanje ide u `ERROR` i Core za njega ne dobija (b). |
| `400` | neispravna polja ili valuta koju banka ne podržava |
| `502` | banka je nedostupna ili je vratila 5xx |

Core čuva `stan`, `pspTimestamp` i `paymentId` u svojoj transakciji i preusmerava kupca na `paymentUrl`. Forma važi do `expiresAt` (15 min).

## (b) Status: plugin → Core

`POST {coreUrl}/api/internal/transactions/{pspTransactionId}/status`, zaglavlje `X-Internal-Token`

```json
{
  "method": "CARD",
  "status": "SUCCESS",
  "paymentId": "0b6f…",
  "stan": "123456",
  "pspTimestamp": "2026-12-02T10:00:00.123456Z",
  "globalTransactionId": "9d2e…",
  "acquirerTimestamp": "2026-12-02T10:01:05.000000Z"
}
```

Mapiranje statusa banke na status za Core:

| Banka | Core |
| --- | --- |
| `RESERVED` | `SUCCESS` |
| `DECLINED` | `FAILED` |
| `ERROR` | `ERROR` |
| `EXPIRED` | `EXPIRED` |
| `REFUNDED` | `REFUNDED` |
| `PENDING` | ne šalje se |

`globalTransactionId` i `acquirerTimestamp` postoje samo kad banka ima ishod (za `EXPIRED` su `null`).

**Kada plugin šalje (b):**
1. Kad stigne callback banke na `POST /card/callbacks/bank`. Plugin ga upari sa transakcijom po `merchantId` + `stan` + `pspTimestamp` (i proveri `paymentId`). **Callback je samo okidač:** plugin ne veruje statusu iz njegovog tela, nego ga uvek potvrdi upitom `GET /bank/api/transactions`, pa tek onda sačuva status i javi Core-u. Ova provera ostaje i posle uvođenja mTLS-a, kao zaštita od izmenjenog statusa.
   Odgovori plugina banci: `200` (obrađeno, i ako banka još nema ishod), `404` (nepoznat zahtev ili drugi `paymentId`), `400` (nedostaje `merchantId`, `stan` ili `pspTimestamp`), `503` (banka nije odgovorila na proveru, pa neka ponovi callback).
2. Kad na povratku kupca (c) sinhrono sazna ishod od banke.
3. Ako callback ne stigne do `expiresAt` + 2 min, plugin sam pita banku (`GET /bank/api/transactions?merchantId&stan&pspTimestamp`).

| Odgovor Core-a | Značenje |
| --- | --- |
| `200` | primljeno. Isti status poslat ponovo opet daje `200` i ništa ne menja. |
| `409` | transakcija je već u drugom završnom statusu. Plugin to loguje i ne ponavlja. |
| `404` | nepoznat `pspTransactionId` |

Na 5xx ili timeout plugin ponavlja: 3 pokušaja, pauze 1 s pa 2 s. Posle toga Core sam pita plugin. Radi to za transakcije koje su u `REDIRECTED` duže od 20 min (`psp.transactions.redirected-check-after`), svaku najviše jednom u 5 min:

`GET /card/api/payments/{pspTransactionId}` → `200 {pspTransactionId, status, paymentId, globalTransactionId, acquirerTimestamp}`, ili `404`. `status` je `INITIATED` (banka nije odgovorila na init), `PENDING`, `SUCCESS`, `FAILED`, `ERROR`, `EXPIRED`, `REFUND_PENDING` ili `REFUNDED`. Ako plugin još nema ishod, ili je `REFUND_PENDING`, pre odgovora pita banku; ako banka ne odgovori, vraća trenutni status. `SUCCESS` se na upit statusa ne proverava ponovo: banka ne može sama da refundira. Bankin `REFUNDED` se upisuje kao `REFUNDED` i ne sme da se vrati u `SUCCESS` ni u `ERROR`.

### Refundacija: Core → plugin

`POST /card/api/payments/{pspTransactionId}/refund`, zaglavlje `X-Internal-Token`. Idempotentno po `pspTransactionId`. Samo `SUCCESS` (ili već započeta refundacija); ostalo `409`. Plugin zove banku `POST /bank/api/refunds` na 9082.

| Odgovor | Kada |
| --- | --- |
| `200` `{status: REFUNDED, ...}` | banka je otpustila rezervaciju (i za ponovljen zahtev) |
| `202` `{status: REFUND_PENDING, ...}` | banka nije dostupna; reconciler ponavlja i kasnije javlja `REFUNDED` Core-u |
| `409` | plaćanje nije `SUCCESS` |
| `404` | nepoznat `pspTransactionId` |

Ako ni (b) ni ovaj upit ne uspeju, plugin ima reconciler (na 30 s): pita banku za plaćanja bez ishoda posle isteka forme + 2 min (init bez odgovora banke posle 17 min; ako banka za njega ne zna, ide u `ERROR`), ponavlja `REFUND_PENDING` refundacije i ponovo šalje Core-u statuse koje Core nije potvrdio. `REFUND_PENDING` se Core-u ne šalje.

## (c) Povratak kupca posle forme banke

1. Forma banke preusmerava kupca na `GET /card/return?paymentId=…&status=…`. **Plugin ignoriše `status` iz URL-a**, jer ga kupac može izmeniti.
2. Plugin nalazi transakciju po `paymentId`. Ako callback banke još nije stigao, sinhrono pita banku (`GET /bank/api/transactions`). Ako banka ima ishod, plugin ga čuva i javlja Core-u kroz (b) **pre** preusmerenja.
3. Plugin vraća `302` na `{coreUrl}/checkout/{pspTransactionId}/return`. Status ne prosleđuje.
4. Core čita status iz svoje baze i vraća `302` na URL klijenta:

| Status u Core-u | Preusmerenje |
| --- | --- |
| `SUCCESS` | `successUrl?merchantOrderId=…` |
| `FAILED`, `EXPIRED` | `failedUrl?merchantOrderId=…` |
| `ERROR` | `errorUrl?merchantOrderId=…` |
| još nepoznat | `successUrl?merchantOrderId=…&status=pending` |

Preusmerenje je samo za prikaz poruke kupcu. Parking sesiju aktivira isključivo webhook PSP-a. Ako je status `pending`, parking prikazuje "plaćanje se obrađuje" i čeka webhook ili pita PSP (`GET /api/v1/transactions?merchantOrderId=…`, vidi [parking-psp-api.md](parking-psp-api.md)).

Nepoznat `paymentId` na `/card/return`: plugin vraća jednostavnu stranicu sa porukom "Plaćanje nije pronađeno", bez preusmerenja.

## (d) `configJson` za CARD

```json
{ "acquirerMerchantId": "BANK-MRC-PARKING-01" }
```

- `acquirerMerchantId` je bankin MERCHANT_ID prodavca. Izdaje ga banka, a u Core unosi super admin ili klijent.
- Plugin nema svoju tabelu prodavaca. Core mu konfiguraciju šalje u svakom init-u.
- Ključevi i sertifikati za mTLS prema banci nisu po prodavcu. Oni su u keystore-u plugina.
- Dok `configJson` nije podešen, Core ne nudi CARD kupcu. Ako ipak pozove init, plugin vraća `400` (nedostaje `config.acquirerMerchantId`).

## Kolega potvrđuje

1. Core šalje `configJson` u svakom init-u, umesto da plugin vodi tabelu prodavaca. Za to Core dodaje `PaymentMethod.pluginUrl` i endpoint za postavljanje `configJson`. Treba dogovoriti ko ga unosi (admin ili klijent) i da li se CARD sakriva dok nije podešen.
2. Plugin generiše `stan` i `pspTimestamp`, a Core ih samo čuva.
3. `pspTransactionId` je UUID iz Core-a i ključ idempotencije za init.
4. `X-Internal-Token` + `ROLE_PLUGIN` za KT1, mTLS za KO (Core mora da doda filter, jer je `/api/**` `permitAll`).
5. Putanje na Core-u: `POST /api/internal/transactions/{id}/status` i javni `GET /checkout/{id}/return`. Ranije je predlog bio `/api/v1/transactions/{id}/return`, ali na `/api/v1/**` Core traži API ključ prodavca, pa je povratak premešten pod `/checkout`.
6. Statusi `SUCCESS`/`FAILED`/`ERROR`/`EXPIRED` i to da `EXPIRED` vodi na `failedUrl`.
7. Ako status na povratku još nije poznat, Core vraća kupca na `successUrl?merchantOrderId=…&status=pending`, a parking čeka webhook ili pita PSP. To je redak slučaj, jer forma banke čeka 3 s pre preusmerenja, a banka šalje callback odmah posle commita.
8. Format grešaka: Core dodaje handler za `BusinessException` sa istim `ApiError` oblikom (ili bar `server.error.include-message=always`).

## Nalazi u psp-backend

Pregledano na `origin/development` i `origin/kiki_branch` (obe na commitu `a483f5d`). Ništa nije menjano.

**Propusti:**

1. **`PUT /api/client/payment-methods/{merchantId}` ne proverava vlasništvo.** `ClientPaymentMethodController.update` prosleđuje `merchantId` iz putanje direktno u `ClientService.update`, bez provere da pripada ulogovanom klijentu. Svaki korisnik sa rolom `CLIENT` može da promeni ime, email i success/failed/error URL-ove tuđeg prodavca. To su URL-ovi na koje PSP preusmerava kupce, pa je ovo i rizik od preusmeravanja na lažni sajt. Predlog: ukloniti `{merchantId}` iz putanje (npr. `PUT /api/client/me`) i klijenta uzeti iz `Principal`-a.
2. **NPE za nepostojeći `merchantId`.** `ClientService.findByMerchantId` prosleđuje `null` iz `clientRepository.findByMerchantId` u `toSummary`, pa `GET /api/admin/client/{merchantId}` za nepostojeći ID vraća 500 umesto 404. `update` u istom slučaju baca `RuntimeException`, što je takođe 500. Predlog: `Optional` u repozitorijumu i `BusinessException(NOT_FOUND, "Klijent ne postoji")`.

**Nedostaje za plaćanje:**

- **Transakcije:** nema entiteta (`PspTransaction`, `TransactionEvent`), nema `POST /api/v1/transactions` (parking → PSP) ni `GET /api/v1/transactions/{merchantOrderId}`.
- **`webhookUrl`:** `Client` ga nema, pa PSP nema gde da javi parkingu ishod plaćanja.
- **Provera API ključa:** ključ se generiše i čuva kao SHA-256, ali ga nijedan filter ne proverava (`X-Merchant-Id` + `X-Api-Key`).
- **Handler za `BusinessException`:** ne postoji, pa Spring vraća podrazumevano telo `{timestamp, status, error, path}` bez poruke. Srpske poruke grešaka ne stižu do klijenta.
- Za ovaj ugovor još: `PaymentMethod.pluginUrl`, endpoint za `configJson` i autentifikacija plugina (`ROLE_PLUGIN`).

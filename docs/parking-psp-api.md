# Parking ↔ PSP: API za plaćanje

Ugovor između parking sistema (student 3) i PSP Core-a (`psp-backend`). Pokriva pokretanje plaćanja, preusmeravanje kupca, webhook sa ishodom i upit statusa. Kako PSP dalje priča sa bankom i plugin-ima, parkingu nije bitno. To je u [card-plugin-api.md](card-plugin-api.md).

Pitanja za studenta 3 su na kraju, u sekciji "Parking potvrđuje".

## Ukratko

1. Kupac u parkingu potvrdi kupovinu. Parking backend zove `POST /api/v1/transactions` i dobija `paymentPageUrl`.
2. Parking preusmerava kupca na `paymentPageUrl`. To je PSP stranica na kojoj kupac bira način plaćanja (kartica, QR, …).
3. Kupac plaća na stranici banke ili drugog servisa.
4. PSP šalje parkingu **webhook** sa ishodom. **Samo webhook aktivira parking sesiju.**
5. PSP vraća kupca na `successUrl`, `failedUrl` ili `errorUrl` parkinga. To je samo za prikaz poruke.
6. Ako webhook kasni, parking može da pita PSP za status (`GET /api/v1/transactions`).
7. Ako uspešno plaćanje ne može da se primeni, parking traži refundaciju (`POST /api/v1/transactions/{pspTransactionId}/refund`).

## Opšta pravila

- Adresa PSP-a je lokalno `https://localhost:8443`. HTTPS dolazi za KO.
- JSON polja su camelCase.
- Iznos je JSON broj, veći od 0, sa najviše 2 decimale. U Javi uvek `BigDecimal`, nikad `double`.
- Valuta je ISO 4217: `RSD`, `EUR`, `USD` ili `CHF`.
- Vreme je ISO-8601 sa zonom, npr. `2026-12-06T10:00:00Z` ili `2026-12-06T11:00:00+01:00`. PSP vraća vreme u UTC.
- Greške imaju oblik:
  ```json
  {"timestamp":"2026-12-06T10:00:00Z","status":400,"error":"Bad Request","message":"Neispravan zahtev","fieldErrors":[{"field":"amount","message":"Iznos mora biti veći od 0"}]}
  ```
  `fieldErrors` postoji samo kod `400`.

## Podaci koje parking dobija pri registraciji

Super admin registruje parking kao klijenta PSP-a u PSP dashboard-u. Parking tada dobija:

| Podatak | Gde se koristi |
| --- | --- |
| `merchantId` (npr. `MRC-8f3a1c92d4e7a1b2`) | zaglavlje `X-Merchant-Id` |
| API ključ | zaglavlje `X-Api-Key`. Prikazuje se samo jednom. PSP čuva samo njegov heš. |
| `successUrl`, `failedUrl`, `errorUrl` | upisuju se u PSP. Na njih PSP vraća kupca. |

Webhook URL i tajnu za potpis parking podešava sam, ulogovan u PSP dashboard kao klijent:

- `PUT /api/client/webhook` `{"url":"https://localhost:8085/api/payments/webhook"}`
  - URL mora da vodi na javnu adresu. PSP odbija loopback, privatne i link-local adrese (zaštita od SSRF), i pri čuvanju i pri svakom slanju. Lokalno (parking na `localhost`) PSP se pokreće sa profilom `dev`, koji to dozvoljava.
- `POST /api/client/webhook/secret` vraća novu tajnu, `{"secret":"…"}`. Prikazuje se samo jednom, a stara tajna prestaje da važi.

API ključ i tajna za webhook su tajne parking backend-a. Ne idu u frontend, git ni logove.

## Autentifikacija

Svaki poziv na `/api/v1/**` nosi zaglavlja:

```
X-Merchant-Id: MRC-8f3a1c92d4e7a1b2
X-Api-Key: <API ključ>
```

Pogrešan ključ, nepoznat ili neaktivan `merchantId` i izostavljeno zaglavlje daju isti odgovor: `401` `"Neispravni pristupni podaci"`.

## (1) Pokretanje plaćanja: parking → PSP

`POST /api/v1/transactions`

```json
{
  "merchantOrderId": "ORD-2026-000123",
  "amount": 250.00,
  "currency": "RSD",
  "merchantTimestamp": "2026-12-06T10:00:00Z"
}
```

| Polje | Pravilo |
| --- | --- |
| `merchantOrderId` | ID porudžbine u parkingu. 1–64 znaka, `A-Z a-z 0-9 . _ -`. Jedinstven po prodavcu. Produženje sesije je nova porudžbina sa novim ID-em. |
| `amount` | veći od 0, najviše 2 decimale |
| `currency` | `RSD`, `EUR`, `USD` ili `CHF` |
| `merchantTimestamp` | kada je parking napravio porudžbinu. Ne sme biti više od 5 min u budućnosti ni starije od 24 h. |

Odgovor `201 Created`:

```json
{
  "pspTransactionId": "3f1c2b9e-6a0d-4c1e-9a43-5b2f0c7d8e11",
  "merchantOrderId": "ORD-2026-000123",
  "status": "INITIATED",
  "amount": 250.00,
  "currency": "RSD",
  "paymentPageUrl": "https://localhost:4202/checkout/3f1c2b9e-6a0d-4c1e-9a43-5b2f0c7d8e11",
  "expiresAt": "2026-12-06T10:15:00Z"
}
```

| Odgovor | Kada |
| --- | --- |
| `201` | nova transakcija |
| `200` (isto telo, sa trenutnim `status`-om) | ponovljen zahtev sa istim `merchantOrderId`, iznosom i valutom. Ništa se ne menja. |
| `409` | isti `merchantOrderId`, a drugačiji iznos ili valuta |
| `400` | neispravna polja |
| `401` | neispravni pristupni podaci |

**Idempotencija:** ključ je `merchantId` + `merchantOrderId`. Ako parking ne dobije odgovor (timeout, pad mreže), sme da pošalje isti zahtev ponovo i dobiće istu transakciju. Zato `merchantOrderId` treba napraviti i sačuvati **pre** poziva PSP-u.

Parking čuva `pspTransactionId` uz porudžbinu i preusmerava kupca na `paymentPageUrl`. Ako kupac do `expiresAt` (15 min) ne izabere način plaćanja, transakcija prelazi u `EXPIRED` i parking dobija webhook. Kad kupac izabere način plaćanja, važi rok tog servisa (forma banke ima svojih 15 min), pa ishod može stići i posle `expiresAt`.

## (2) Povratak kupca: PSP → browser kupca

Kad plaćanje završi, PSP vraća kupca (`302`) na URL parkinga:

| Status | Preusmerenje |
| --- | --- |
| `SUCCESS` | `successUrl?merchantOrderId=ORD-2026-000123` |
| `FAILED`, `EXPIRED`, `REFUNDED` | `failedUrl?merchantOrderId=…` |
| `ERROR` | `errorUrl?merchantOrderId=…` |
| ishod još nije poznat, ili `REFUND_PENDING` | `successUrl?merchantOrderId=…&status=pending` |

**Preusmerenje služi samo za prikaz poruke.** Kupac može da izmeni URL ili da zatvori tab pre preusmerenja. Parking na ovim stranicama ne aktivira sesiju i ne menja status porudžbine. Stranica čita status porudžbine iz parking backend-a, a ako on još nije konačan, prikazuje "Plaćanje se obrađuje" i osvežava se dok ne stigne webhook.

## (3) Webhook: PSP → parking

`POST {webhookUrl}`

```
Content-Type: application/json
X-PSP-Event-Id: 7c0e1a52-0f7d-4b8e-8f3e-2d1f5a6b9c40
X-PSP-Signature: t=1796551265,v1=5f2a…(64 hex znaka)
```

```json
{
  "eventId": "7c0e1a52-0f7d-4b8e-8f3e-2d1f5a6b9c40",
  "eventType": "transaction.status",
  "pspTransactionId": "3f1c2b9e-6a0d-4c1e-9a43-5b2f0c7d8e11",
  "merchantOrderId": "ORD-2026-000123",
  "status": "SUCCESS",
  "amount": 250.00,
  "currency": "RSD",
  "paymentMethod": "CARD",
  "globalTransactionId": "9d2e5f1a-…",
  "acquirerTimestamp": "2026-12-06T10:01:05.000000Z",
  "occurredAt": "2026-12-06T10:01:05.412000Z"
}
```

- Webhook se šalje za `SUCCESS`, `FAILED`, `ERROR`, `EXPIRED`, `REFUND_PENDING` i `REFUNDED`. Posle `SUCCESS` refundacija šalje još dva događaja: `REFUND_PENDING`, pa `REFUNDED`.
- `globalTransactionId` i `acquirerTimestamp` postoje samo kad je servis za plaćanje dao ishod. Za `EXPIRED` su `null`, a `paymentMethod` je `null` ako kupac nije izabrao način plaćanja.
- `eventId` je isti u svakom ponovljenom slanju istog događaja.

### Provera potpisa

`v1` je HMAC-SHA256 nad tekstom `t + "." + telo`, sa tajnom za webhook kao ključem, zapisan kao 64 mala hex znaka. `telo` su **sirovi bajtovi zahteva**, pre JSON parsiranja.

Parking:

1. Izdvoji `t` i `v1` iz `X-PSP-Signature`.
2. Odbije zahtev ako se `t` od trenutnog vremena razlikuje za više od 5 min (zaštita od ponovnog slanja starog zahteva).
3. Izračuna HMAC i uporedi ga sa `v1` u konstantnom vremenu.
4. Tek onda parsira telo.

Pogrešan ili istekao potpis: parking vraća `401` i ništa ne menja.

```java
// Primer provere u Spring Boot-u. Tajna se čita iz konfiguracije, ne iz koda.
@PostMapping(value = "/api/payments/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
public ResponseEntity<Void> webhook(@RequestHeader("X-PSP-Signature") String header,
                                    @RequestBody byte[] body) throws Exception {
    Map<String, String> parts = Arrays.stream(header.split(","))
            .map(p -> p.split("=", 2)).filter(kv -> kv.length == 2)
            .collect(Collectors.toMap(kv -> kv[0].trim(), kv -> kv[1].trim(), (a, b) -> a));
    String t = parts.get("t");
    String v1 = parts.get("v1");
    if (t == null || v1 == null || !t.matches("\\d{1,12}")
            || Math.abs(Instant.now().getEpochSecond() - Long.parseLong(t)) > 300) {
        return ResponseEntity.status(401).build();
    }
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    mac.update((t + ".").getBytes(StandardCharsets.UTF_8));
    byte[] expected = HexFormat.of().formatHex(mac.doFinal(body)).getBytes(StandardCharsets.US_ASCII);
    if (!MessageDigest.isEqual(expected, v1.getBytes(StandardCharsets.US_ASCII))) {
        return ResponseEntity.status(401).build();
    }
    PspWebhookEvent event = objectMapper.readValue(body, PspWebhookEvent.class);
    paymentService.applyPspStatus(event);   // idempotentno, vidi niže
    return ResponseEntity.ok().build();
}
```

### Šta parking radi sa webhook-om

- Nalazi porudžbinu po `merchantOrderId` i proverava da se `pspTransactionId`, `amount` i `currency` poklapaju. Ako se ne poklapaju, ne menja ništa, loguje to i vraća `200` (ponavljanje ne bi pomoglo).
- **Idempotentno:** isti `eventId`, ili porudžbina koja je već u tom statusu, ne menja ništa i opet vraća `200`. Isti događaj može stići više puta.
- Mapiranje statusa: `SUCCESS` → porudžbina `PAID` i aktivacija sesije; `FAILED` → `FAILED`; `EXPIRED` → `EXPIRED`; `ERROR` → `FAILED`, uz poruku da je došlo do greške; `REFUND_PENDING` → porudžbina ostaje u refundaciji; `REFUNDED` → porudžbina `REFUNDED`.
- Odgovara brzo (PSP čeka najviše 5 s). Svaki `2xx` znači "primljeno".

### Ponavljanje

Ako parking ne vrati `2xx` (greška, timeout, nedostupan servis), PSP ponavlja slanje posle 30 s, 1, 2, 4, 8, 16 i 32 min, pa još tri puta na po 1 h. To je prvo slanje i još 10 ponavljanja (ukupno 11 pokušaja), u periodu od oko 4 h. Jedno slanje čeka odgovor najviše 5 s; preusmerenja (3xx) se ne prate i računaju se kao neuspeh. Posle toga PSP odustaje, a parking ishod može da sazna upitom statusa (4). Svaki pokušaj ima novi `t` i novi potpis, a isti `eventId` i isto telo.

## (4) Upit statusa: parking → PSP

Za porudžbinu koja predugo čeka webhook (npr. kupac je na stranici "Plaćanje se obrađuje" duže od 1 min), ili za proveru posle pada parking servisa.

`GET /api/v1/transactions?merchantOrderId=ORD-2026-000123`
`GET /api/v1/transactions?globalTransactionId=9d2e5f1a-…`

Zaglavlja su ista kao u (1). Navodi se tačno jedan od dva parametra.

```json
{
  "pspTransactionId": "3f1c2b9e-6a0d-4c1e-9a43-5b2f0c7d8e11",
  "merchantOrderId": "ORD-2026-000123",
  "status": "SUCCESS",
  "amount": 250.00,
  "currency": "RSD",
  "paymentMethod": "CARD",
  "globalTransactionId": "9d2e5f1a-…",
  "acquirerTimestamp": "2026-12-06T10:01:05.000000Z",
  "createdAt": "2026-12-06T10:00:00.120000Z",
  "updatedAt": "2026-12-06T10:01:05.412000Z"
}
```

| Odgovor | Kada |
| --- | --- |
| `200` | transakcija postoji i pripada ovom prodavcu |
| `404` | ne postoji, ili pripada drugom prodavcu |
| `400` | nijedan ili oba parametra |
| `401` | neispravni pristupni podaci |

Status iz ovog odgovora parking obrađuje isto kao webhook (ista idempotentna logika).

## (5) Refundacija: parking → PSP

`POST /api/v1/transactions/{pspTransactionId}/refund`

Zaglavlja su ista kao u (1). Telo nije potrebno. Dozvoljeno samo za `SUCCESS` transakciju ovog prodavca. Ponovljen zahtev vraća trenutni ishod i ne pravi novu refundaciju.

| Odgovor | Kada |
| --- | --- |
| `200` `{status: REFUNDED, ...}` | plugin je potvrdio refundaciju (i za ponovljen zahtev) |
| `202` `{status: REFUND_PENDING, ...}` | refundacija je započeta, plugin još nije potvrdio; parking čeka webhook `REFUNDED` ili pita status |
| `409` | transakcija nije `SUCCESS` |
| `404` | ne postoji, ili pripada drugom prodavcu |
| `401` | neispravni pristupni podaci |

PSP prvo prelazi `SUCCESS` → `REFUND_PENDING` (audit i webhook), pa zove plugin. Ishod `REFUNDED` stiže webhook-om.

## Statusi transakcije

| Status | Značenje | Završni |
| --- | --- | --- |
| `INITIATED` | transakcija je napravljena, kupac još nije izabrao način plaćanja | ne |
| `REDIRECTED` | kupac je poslat na stranicu servisa za plaćanje (banka, …) | ne |
| `SUCCESS` | plaćanje je uspelo | da, osim refundacije |
| `FAILED` | plaćanje je odbijeno (npr. nedovoljno sredstava, pogrešni podaci kartice) | da |
| `ERROR` | tehnička greška kod servisa za plaćanje | da |
| `EXPIRED` | rok je istekao pre plaćanja | da |
| `REFUND_PENDING` | refundacija je zatražena, plugin još nije potvrdio | ne |
| `REFUNDED` | plaćanje je refundirano | da |

`FAILED`, `ERROR`, `EXPIRED` i `REFUNDED` se više ne menjaju. `SUCCESS` sme samo u refundaciju.

## Parking potvrđuje

Potvrđeno i urađeno u `parking-backend` / `parking-frontend` (student 3):

1. **`merchantOrderId`** je `ORD-<godina>-<12 nasumičnih znakova>`, npr. `ORD-2026-7KQ2M9XA4BFD`. Nasumičan je, kako traži specifikacija ("generiše se nasumično"): ne otkriva broj porudžbina i ne može se pogoditi. Pravi se i čuva **pre** poziva PSP-u. Produženje sesije (KO) je nova porudžbina sa novim ID-em (`ParkingOrder.type = EXTENSION`, `parentSession`).
2. **Webhook:** `POST https://localhost:8085/api/payments/webhook`. Port parking backend-a je `8085`.
3. **Stranice povratka** su u parking frontend-u (`4203`): `successUrl` = `https://localhost:4203/placanje/uspeh`, `failedUrl` = `…/placanje/neuspeh`, `errorUrl` = `…/placanje/greska`. Sve tri prikazuju status porudžbine iz parking backend-a, ne iz adrese. Dok ishod nije poznat, prikazuju "Plaćanje se obrađuje" i proveravaju status svake 2 s. Posle 1 min backend sam pita PSP (4). `status=pending` iz adrese se zato ne koristi.
4. **Idempotencija:** parking čuva `pspTransactionId`, status, `paymentMethod`, `globalTransactionId` i `acquirerTimestamp` po porudžbini.
   - Primljeni `eventId` se upisuje u istoj DB transakciji kao i obrada (jedinstven ključ), a porudžbina se zaključava pre promene.
   - Isti događaj više puta, webhook i upit statusa u isto vreme, kao i drugi `eventId` sa istim statusom, ne prave drugu sesiju.
   - Pre promene se proveravaju `pspTransactionId`, iznos i valuta. Ako se ne poklapaju, parking vraća `200` i ništa ne menja.
5. **Valuta:** zona određuje valutu. Seed ima RSD zone i jednu EUR zonu (`P2`), da se vidi da sistem radi sa više valuta. Valute su iste kao one koje PSP prima.

Pravila parkinga vezana za plaćanje:

- **Sesija** počinje u trenutku potvrde plaćanja (webhook ili upit statusa) i traje plaćeno trajanje. Cena se fiksira pri kreiranju porudžbine.
- **Vozilo** može imati samo jednu sesiju koja traje. Ako stigne uspešna uplata za vozilo koje već ima aktivnu sesiju (npr. dva taba), porudžbina ide u `REFUND_PENDING` i nova sesija se ne pravi (refundacija je KO).
- **`globalTransactionId`** se čuva uz porudžbinu i sesiju. Po njemu parking proverava uplatu aktivne sesije (`GET /api/v1/transactions?globalTransactionId=`, stranica sa detaljima parkiranja).
- **Usklađivanje:** porudžbinu bez ishoda starije od 1 min backend proverava upitom statusa, najviše jednom u minuti po porudžbini. Rade to stranica rezultata i reconciler na 60 s. Porudžbinu koju PSP ne zna (init nije stigao) posle 30 min proglašava neuspelom.

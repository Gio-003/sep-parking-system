# parking-backend

Online parking sistem (Spring Boot 4, Java 17, port **8085**, baza `parking_db`). Korisnici se registruju i prijavljuju, unose vozila, biraju zonu i trajanje, plaćaju preko PSP-a, a posle potvrđenog plaćanja dobijaju aktivnu parking sesiju. Frontend je [parking-frontend](../parking-frontend) (4203).

Ugovor sa PSP-om: [docs/parking-psp-api.md](../docs/parking-psp-api.md). Ručni test celog toka: [docs/kt1-parking-pokretanje-i-test.md](../docs/kt1-parking-pokretanje-i-test.md).

## Pokretanje

Potrebna je PostgreSQL baza `parking_db` na `localhost:5432`. Šemu pravi Hibernate (`ddl-auto=update`), a zone se upisuju pri startu (`ZoneSeeder`).

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # dev: lokalna lozinka baze (root), JWT tajna, Mailpit
./mvnw spring-boot:run                                  # sve iz .env / env varijabli; mejl na Mailpit (localhost:1025)
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo  # Gmail; SPRING_MAIL_USERNAME i SPRING_MAIL_PASSWORD iz .env
./mvnw test                                             # H2 + WireMock + GreenMail; Testcontainers Postgres (bez Dockera se preskače)
```

Tajne se čitaju iz `parking-backend/.env` (šablon [.env.example](.env.example)). Ne commituje se, a aplikaciju treba pokretati iz `parking-backend/`. Prave env varijable imaju prednost.

| Varijabla | Značenje |
| --- | --- |
| `PARKING_DB_PASSWORD` | lozinka baze (`PARKING_DB_URL` i `PARKING_DB_USERNAME` su opcioni) |
| `PARKING_JWT_SECRET` | tajna za JWT korisnika (HS512), **najmanje 64 bajta**: `openssl rand -base64 64`. Bez nje aplikacija ne startuje (osim u profilu `dev`). |
| `PARKING_PSP_MERCHANT_ID`, `PARKING_PSP_API_KEY` | iz PSP-a, pri registraciji parkinga kao klijenta. Bez njih plaćanje vraća `503`. |
| `PARKING_PSP_WEBHOOK_SECRET` | tajna za webhook (PSP dashboard, `POST /api/client/webhook/secret`). Bez nje se svaki webhook odbija sa `401`. |
| `PARKING_PSP_URL` | adresa PSP-a, podrazumevano `https://localhost:8443` |
| `PARKING_FRONTEND_URL` | origin frontend-a za CORS i link u mejlu, podrazumevano `https://localhost:4203` |
| `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | samo profil `demo` (Gmail). Dev i test koriste Mailpit i ove vrednosti ne čitaju. Nikad u `application.properties`. |

U PSP-u se za klijenta upisuju `successUrl` `https://localhost:4203/placanje/uspeh`, `failedUrl` `…/placanje/neuspeh`, `errorUrl` `…/placanje/greska` i webhook `https://localhost:8085/api/payments/webhook` (PSP u profilu `dev`, jer je adresa `localhost`).

Swagger: <https://localhost:8085/swagger-ui.html>. Token iz `/api/auth/login` se upisuje u **Authorize**.

## API

| Putanja | Pristup | Opis |
| --- | --- | --- |
| `POST /api/auth/register`, `POST /api/auth/login` | javno | nalog i prijava; vraćaju JWT (60 min) |
| `GET /api/profile`, `PUT /api/profile` | prijavljen | `notifyBeforeMinutes` (1–60); PUT preračunava `scheduledAt` za PENDING, SENT ne dira |
| `GET /api/zones` | javno | zone sa cenovnikom i pravilima |
| `GET /api/zones/{id}/quote` | javno | trajanja koja se sada mogu kupiti, sa cenama, ili razlog zašto ne mogu |
| `GET/POST /api/vehicles`, `DELETE /api/vehicles/{id}` | prijavljen | vozila korisnika |
| `POST /api/orders` | prijavljen | kupovina: `{zoneId, vehicleId, durationMinutes, expectedAmount}` → `paymentPageUrl` |
| `GET /api/orders`, `GET /api/orders/{merchantOrderId}` | prijavljen | istorija plaćanja, status za stranicu rezultata |
| `GET /api/sessions/active`, `GET /api/sessions` | prijavljen | aktivne sesije sa preostalim vremenom, istorija |
| `GET /api/sessions/{id}` | prijavljen | sesija sa uplatama (identifikatori transakcije) i tragom promena |
| `GET /api/sessions/{id}/payment-check` | prijavljen | provera uplate kod PSP-a po `globalTransactionId` |
| `GET /api/sessions/{id}/extension-quote` | prijavljen | trajanja i cene produženja od trenutnog `endAt` |
| `POST /api/sessions/{id}/extensions` | prijavljen | pokretanje produženja: `{durationMinutes, expectedAmount}` → `paymentPageUrl` |
| `POST /api/payments/webhook` | PSP, `X-PSP-Signature` | ishod plaćanja |

Korisnik vidi samo svoje podatke: tuđe vozilo, porudžbina i sesija vraćaju `404`. Greške imaju isti oblik (`ApiError`) kao u ostalim servisima.

## Pravila zone i cena

Zona (`ParkingZone`) ima:
- valutu, min/max trajanje i korak kupovine (dozvoljeni intervali);
- dane i sate naplate;
- pravo na produženje i najveći broj produženja (KO);
- cenovnik po dobu dana (`PriceRule`, može i preko ponoći).

`PriceCalculator` je jedino mesto gde se računa iznos:
- Cena se računa po minutu: svaki minut pripada jednom pravilu, a iznos je zbir (cena po satu / 60), zaokružen na 2 decimale tek na kraju.
- Cela sesija mora biti u vremenu naplate. Van njega je parkiranje besplatno, pa se ne prodaje.
- Zahtev suprotan pravilima dobija `422` sa razlogom.

Seed (`ZoneSeeder`, proverava ga `ZoneRulesValidator`):

| Zona | Naplata | Trajanje | Cena | Produženje |
| --- | --- | --- | --- | --- |
| Z1 crvena | pon–sub 07–21 | 30–60 min, korak 30 | 120 RSD/h | ne |
| Z2 žuta | pon–sub 07–21 | 30–120 min, korak 30 | 90 RSD/h | 1 |
| Z3 zelena | pon–pet 07–21 | 30–180 min, korak 30 | 70 RSD/h do 16 h, zatim 50 | 2 |
| G1 garaža | svakog dana 0–24 | 1–12 h, korak 1 h | 100 RSD/h 07–19, 50 noću | 3 |
| P2 aerodrom | svakog dana 0–24 | 1–24 h, korak 1 h | 2,50 EUR/h | ne |

## Kako radi plaćanje

1. **Porudžbina** (`POST /api/orders`), u DB transakciji:
   - provera vozila i zone, i obračun cene na serveru;
   - ako se cena razlikuje od `expectedAmount` koju je korisnik video, `409` sa novom cenom (prikazana cena = iznos za plaćanje);
   - provera da vozilo nema sesiju koja traje;
   - upis `ParkingOrder` (`CREATED`) sa novim `merchantOrderId`.

   Isti zahtev dok porudžbina čeka plaćanje vraća **istu** porudžbinu (dupli klik). Vozilo se zaključava, pa i dva istovremena zahteva daju jednu porudžbinu.
2. **Init kod PSP-a**, van DB transakcije, pa `PENDING` sa `pspTransactionId` i `paymentPageUrl`.
   - Odgovor PSP-a mora da se poklopi po `merchantOrderId`, iznosu i valuti.
   - PSP nedostupan: `503`, porudžbina ostaje `CREATED`, a ponovni klik šalje isti `merchantOrderId`, pa PSP vraća istu transakciju.
   - PSP odbio zahtev: `502`, porudžbina je `FAILED`.
3. **Webhook** (`PspWebhookController`):
   - Potpis se proverava nad sirovim telom, pre parsiranja: HMAC-SHA256, ±5 min, poređenje u konstantnom vremenu. Pogrešan ili istekao potpis dobija `401`.
   - Primljen `eventId` se upisuje u istoj DB transakciji kao i obrada, pa se isti događaj ne obrađuje dvaput.
4. **Ishod** (`PaymentOutcomeService`, isto za webhook i upit statusa). Porudžbina se zaključava, pa se proveravaju `pspTransactionId`, iznos i valuta.
   - `SUCCESS`: `SessionActivator` zaključa vozilo i napravi sesiju (početak = trenutak potvrde), a porudžbina postaje `PAID`. Ako vozilo već ima sesiju koja traje, porudžbina ide u `REFUND_PENDING`.
   - `FAILED`/`ERROR` → `FAILED`, `EXPIRED` → `EXPIRED`. Sesija se ne pravi.
   - `REFUND_PENDING`: porudžbina ostaje u refundaciji. `REFUNDED`: porudžbina (i produženje) postaju `REFUNDED`.
   - Završni status se ne prepisuje, osim `REFUND_PENDING` → `REFUNDED`.
5. **Usklađivanje** (`OrderStatusSync`): porudžbina bez ishoda starija od 1 min proverava se upitom statusa (`GET /api/v1/transactions?merchantOrderId=`), najviše jednom u minuti. Isto važi za `REFUND_PENDING` (`REFUNDED` zatvara porudžbinu). Pokreću ga stranica rezultata (`GET /api/orders/{id}`) i reconciler na 60 s. Porudžbinu koju PSP ne zna posle 30 min proglašava neuspelom. Posle 24 h (`reconcile-max-age`) se porudžbina bez ishoda više ne proverava sama, npr. kad PSP javlja iznos koji se ne poklapa. Tada ostaje za ručnu proveru, uz grešku u logu. `REFUND_PENDING` se proverava i posle 24 h.
6. **Refundacija** (`RefundService`, na 60 s): porudžbina `REFUND_PENDING` (prva kupovina ili produženje) zove `POST /api/v1/transactions/{id}/refund`. `200` odmah zatvara `REFUNDED`; `202` čeka webhook. PSP nedostupan: sledeći prolaz ponavlja. Za produženje se upisuje `SessionStatusHistory` sa `extensionId`.
7. **Provera aktivne sesije** (`SessionService.checkPayment`, spec tačka 6b): parking pita PSP po `GLOBAL_TRANSACTION_ID`-u (`GET /api/v1/transactions?globalTransactionId=`). Odgovor je potvrda samo ako je `SUCCESS` sa istom transakcijom, porudžbinom, iznosom i valutom. Provera ništa ne menja.
8. **Istek** (`SessionExpiryService`, na 30 s): `ACTIVE` sa prošlim `endAt` prelazi u `EXPIRED`. Ako produženje još čeka plaćanje, sesija ide u `GRACE`.
9. **Kasna potvrda** (`parking.extensions.late-confirm-after`, podrazumevano `20m`): SUCCESS produženja posle isteka, a u ovom roku od pokretanja, i dalje se primenjuje od starog `endAt`. Posle roka PENDING se pita kod PSP-a i zatvara; kasni SUCCESS ide u refundaciju. Za demo: `parking.extensions.late-confirm-after=2m`.
10. **Obaveštenje o isteku** (`session_expiry_notice`): aktivacija sesije zakazuje jedan `PENDING` red za taj `endAt`, sa `scheduledAt` = kraj minus `notifyBeforeMinutes` (podrazumevano 5). Produženje otkazuje stari `PENDING` i zakazuje red za novi kraj; `SENT` ostaje. `GRACE` i `EXPIRED` otkazuju `PENDING`. Jedinstvenost je `(session_id, end_at)`.
    Izmena `notifyBeforeMinutes` u profilu preračunava `scheduledAt` za PENDING redove tog korisnika; SENT se ne dira.
    Slanje (`ExpiryNoticeDispatcher`, na 15 s): `SELECT … FOR UPDATE SKIP LOCKED` i zakup (`locked_until` / `locked_by`). Pre slanja sesija mora biti `ACTIVE`, `endAt` isti kao na redu i `now < endAt`; inače `CANCELLED` bez mejla. Posle SMTP-a `SENT` samo ako red i dalje drži ova instanca. SMTP nedostupan: red ostaje `PENDING` i ponavlja se; posle `endAt` se ne šalje. Isporuka je **bar jednom**: pad posle slanja, a pre upisa `SENT`, posle isteka zakupa šalje mejl ponovo. Mejl sadrži vozilo, zonu, vreme isteka i link na `/sesije/{id}` bez tokena; link za produženje samo kad `canExtend`.

Svaka promena statusa porudžbine upisuje `OrderEvent`, a svaka promena sesije `SessionStatusHistory` (ko, kada, iz kog u koji status i zašto). Slanje obaveštenja koristi `SKIP LOCKED` i zakup, pa dve instance ne šalju isti red. Ostali pozadinski poslovi su za jednu instancu; za više instanci (KO) treba ShedLock.

**Bezbednost:**
- Lozinke se čuvaju kao BCrypt heš. Posle 5 neuspelih prijava u minuti po IP-u ili email-u sledi `429`.
- Za nepostojeći email se ipak radi BCrypt provera, da se po vremenu odgovora ne vidi koji nalozi postoje.
- JWT tajna i PSP pristupni podaci su samo u env-u. API ključ, tajna za webhook i tokeni se ne loguju.
- Iznos nikad ne dolazi iz browser-a.

## Testovi

Pokriveno je ono što utiče na novac i sesiju; trivijalna validacija i Spring/Jackson ponašanje se ne testiraju posebno.

| Klasa | Šta pokriva |
| --- | --- |
| `PriceCalculatorTest`, `ZoneRulesValidatorTest` | cena po minutu i dobu dana (i preko ponoći), granice i korak trajanja, vreme naplate, ponuda trajanja, ispravnost seed-a |
| `AuthApiTest`, `VehicleApiTest` | isti email, ista poruka za pogrešnu lozinku i nepostojeći nalog, ograničenje pokušaja, zaštićene putanje, tuđe vozilo |
| `ProfileApiTest` | izmena `notifyBeforeMinutes`, preračun PENDING, SENT netaknut, opseg 1–60, tuđi redovi |
| `OrderApiTest` (WireMock PSP) | zaglavlja i telo init-a, iznos sa servera i promenjena cena, tuđi podaci, dupli klik, PSP nedostupan i odbio |
| `WebhookApiTest` | aktivacija sesije, ponovljen događaj, neispravan/izmenjen/star potpis, FAILED i EXPIRED, pogrešan iznos/valuta, završni status, dve uplate za isto vozilo |
| `RefundApiTest` (WireMock PSP) | kasni SUCCESS do REFUNDED, webhook REFUNDED i ponavljanje, PSP dole pa gore, prva kupovina |
| `OrderStatusSyncTest` | upit statusa posle 1 min, reconciler, napuštena porudžbina, granica od 24 h, REFUND_PENDING/REFUNDED |
| `SessionApiTest` | preostalo vreme, istek i istorija, detalji sesije sa identifikatorima transakcije, provera uplate po `globalTransactionId` |
| `ExpiryNoticeApiTest` | zakazivanje obaveštenja pri aktivaciji, pomeranje posle produženja, otkazivanje u GRACE/EXPIRED, jedinstvenost `(session, endAt)` |
| `ExpiryNoticeMailTest` (GreenMail) | slanje u pravom trenutku i sadržaj, nema duplog slanja, dve instance, SMTP dole pa gore, posle kraja se ne šalje |
| `ExpiryNoticeSendRaceTest` | produženje tokom slanja ne prepisuje otkazani red u `SENT` |
| `ExpiryNoticeClaimPostgresTest` (Testcontainers) | dve instance, 40 dospelih obaveštenja, svako poslato tačno jednom; `SKIP LOCKED` ne čeka zaključan red |
| `ConcurrentPaymentPostgresTest` (Testcontainers) | istovremeni dupli klik: jedna porudžbina; isti webhook istovremeno i istovremene uplate za isto vozilo: jedna sesija |

Testcontainers traže Docker i bez njega se preskaču.

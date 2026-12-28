# Ručni end-to-end test plaćanja karticom

Ceo tok: `parking-backend` / `parking-frontend` → PSP (`psp-backend`) → `psp-checkout` → `card-plugin` → `acquirer-bank` → `bank-payment-form` → webhook nazad parkingu.

| Servis | Port | Pokretanje |
| --- | --- | --- |
| `acquirer-bank` | 8082 HTTPS (forma), 9082 mTLS (API) | `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` |
| `card-plugin` | 8083 HTTPS (Core, browser), 9083 mTLS (callback banke) | isto |
| `psp-backend` | 8443 (HTTPS) | isto (profil `dev` je **obavezan**, vidi korak 4) |
| `bank-payment-form` | 4201 | `npm start` |
| `psp-checkout` | 4202 | `npm start` |
| `parking-backend` | 8085 (HTTPS) | `./mvnw spring-boot:run` (vidi [kt1-parking-pokretanje-i-test.md](../../docs/kt1-parking-pokretanje-i-test.md)) |
| `parking-frontend` | 4203 | `npm start` |
| `psp-dashboard` (opciono) | 4200 | `npm start` |

Sve komande su iz korena repoa, osim ako piše drugačije.

Isti test može i sa bankom, plugin-om i obe forme u Docker-u, a `psp-backend` i parking lokalno: vidi [odeljak 8](#8-varijanta-docker-servisi-za-kartice-u-docker-u-psp-backend-i-parking-lokalno). Parking može i u Docker-u (`docker compose --profile parking …`).

## 1. Preduslovi

- Java 17, Node 18 ili noviji (skripte koriste ugrađeni `fetch`), OpenSSL 3.2 ili noviji (Git za Windows ga ima).
- PostgreSQL na `localhost:5432` sa bazama: `sep_db` (psp-backend), `bank_db`, `card_plugin_db` i `parking_db`. Šeme prave sami servisi.
- `npm install` u `bank-payment-form/`, `psp-checkout/` i `parking-frontend/` (jednom).
- Za obaveštenje o isteku parking sesije: Mailpit **ili** Gmail (vidi [odeljak 4a](#4a-mejl-o-isteku-parking-sesije-mailpit-ili-gmail)).

## 2. Sertifikati i CA (jednom)

```bash
scripts/mtls/generate-certs.sh        # pravi certs/ (gitignored)
```

Skripta na kraju ispiše `BANK_TLS_*` i `CARD_TLS_*` redove (isti sadržaj je u `certs/passwords.env`). Oni idu u `.env` banke i plugina (korak 3).

Forma banke u browseru zove `https://localhost:8082`, pa browser mora da veruje internom CA-u. U PowerShell-u, iz korena repoa:

```powershell
certutil -user -addstore Root certs\ca.crt
```

Posle toga restartuj browser. Uklanjanje i napomene o Firefox-u su u [acquirer-bank/README.md](../../acquirer-bank/README.md#ca-u-windows-trust-store-u-za-formu-u-browseru). Ako ponovo pokreneš `generate-certs.sh --force`, stari CA prvo ukloni iz trust store-a, pa dodaj novi i ažuriraj `.env` fajlove.

## 3. `.env` fajlovi

Nijedan se ne commituje. Šabloni su `.env.example` u svakom modulu.

| Fajl | Šta mora da sadrži |
| --- | --- |
| `acquirer-bank/.env` | `BANK_DB_PASSWORD`, `BANK_PAN_HMAC_KEY`, `BANK_CVK` (ili ih daje `dev` profil) i **četiri `BANK_TLS_*` reda** iz `certs/passwords.env` |
| `card-plugin/.env` | četiri `CARD_TLS_*` reda iz `certs/passwords.env`. `CARD_DB_PASSWORD` i `PSP_INTERNAL_TOKEN` su opcioni u `dev` profilu (lozinka `root`, token `dev-only-internal-token-0123456789abcdef`) |
| `psp-backend/.env` | `PSP_CARD_PLUGIN_TOKEN` = **ista vrednost** kao `PSP_INTERNAL_TOKEN` plugina (u `dev` profilu plugina bez `.env`: `dev-only-internal-token-0123456789abcdef`), i `PSP_WEBHOOK_KEY` = izlaz `openssl rand -base64 32`; četiri `PSP_TLS_*` iz `certs/passwords.env` |
| `parking-backend/.env` | `PARKING_DB_PASSWORD`, `PARKING_JWT_SECRET`, `PARKING_PSP_*` (iste vrednosti kao u `scripts/e2e/.env`) i četiri `PARKING_TLS_*` iz `certs/passwords.env`. Za profil `demo` još `SPRING_MAIL_USERNAME` i `SPRING_MAIL_PASSWORD` (Gmail); za Mailpit nisu potrebni. |
| `scripts/e2e/.env` | `PARKING_MERCHANT_ID`, `PARKING_API_KEY`, `PARKING_WEBHOOK_SECRET`. Popunjava se u koraku 5 |

Bez `PSP_CARD_PLUGIN_TOKEN` checkout ne nudi karticu. Bez `PSP_WEBHOOK_KEY` tajna za webhook ne može da se napravi (`503`).

## 4. Redosled pokretanja

Svaki servis u svom terminalu, i to iz direktorijuma modula (`.env` se traži u radnom direktorijumu):

1. `cd acquirer-bank && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`. Pri prvom pokretanju (prazna `bank_db`) seed ispiše test kartice sa CVV-om u log. Zapiši ih.
2. `cd card-plugin && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`
3. `cd psp-backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`. **Profil `dev` je obavezan**: samo on dozvoljava webhook na `localhost` (inače SSRF zaštita odbija URL već pri čuvanju).
4. `cd bank-payment-form && npm start`
5. `cd psp-checkout && npm start`
6. Posle koraka 5 (kad postoje merchantId/API ključ/tajna): `cd parking-backend && ./mvnw spring-boot:run`, pa `cd parking-frontend && npm start`. Detalji u [kt1-parking-pokretanje-i-test.md](../../docs/kt1-parking-pokretanje-i-test.md). Za mejl o isteku prvo podigni Mailpit ili Gmail (odeljak 4a).

## 4a. Mejl o isteku parking sesije: Mailpit ili Gmail

Parking šalje obaveštenje `notifyBeforeMinutes` pre kraja sesije (podrazumevano 5). Link u mejlu vodi na `https://localhost:4203/sesije/{id}` bez tokena; korisnik se prijavljuje normalno. Produženje je u mejlu samo kad zona dozvoljava još jedno.

**Mailpit (podrazumevano, i profil `dev`)** — lokalni SMTP, bez Gmail naloga:

```bash
docker run -d --name mailpit -p 1025:1025 -p 8025:8025 axllent/mailpit
```

Inbox: <http://localhost:8025>. `parking-backend` bez profila ili sa `dev` šalje na `localhost:1025`. Ako Mailpit nije dignut, red ostaje `PENDING` i šalje se kad SMTP proradi, dok sesija nije istekla.

**Gmail (profil `demo`)** — kao psp-backend, ali kredencijali samo iz `parking-backend/.env`, ne iz `application.properties`:

```
SPRING_MAIL_USERNAME=...
SPRING_MAIL_PASSWORD=...
```

Pokretanje: `cd parking-backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=demo`. Mejl stiže na adresu naloga kojim si se registrovao na parkingu.

Za ručni test parkiraj (npr. G1, 1 h) i sačekaj poslednjih 5 min: job šalje na 15 s čim `scheduledAt` prođe.

Servis se gasi sa `Ctrl+C` u njegovom terminalu. Na Windows-u gašenje samo roditeljskog procesa (npr. terminala bez `Ctrl+C`) zna da ostavi `java.exe` da radi; proveri sa `netstat -ano | findstr :8083`.

## 5. Podešavanje klijenta preko Swagger-a (jednom)

Swagger: <https://localhost:8443/swagger-ui.html>. Token se unosi preko dugmeta **Authorize** (samo token, bez reči `Bearer`).

1. `POST /auth/login` kao super admin: `{"username":"superadmin","password":"<app.admin.password iz psp-backend/src/main/resources/application.properties>"}`. Iz odgovora uzmi `accessToken` i unesi ga u Authorize.
2. `POST /api/admin/client`:
   ```json
   {"name":"Parking E2E d.o.o.","contactEmail":"<tvoj email>","username":"parking-e2e"}
   ```
   Odgovor sadrži `merchantId`, `apiKey` i `temporaryPassword`. **Prikazuju se samo jednom.** `merchantId` i `apiKey` upiši u `scripts/e2e/.env`.
   PSP pri registraciji šalje mejl preko Gmail naloga iz `application.properties`. Ako slanje ne uspe, ne uspe ni registracija.
3. `PUT /api/admin/client/{merchantId}`: adrese na koje PSP vraća kupca (`parking-frontend`). Pri registraciji `ClientService` već upisuje podrazumevane URL-ove iz `app.parking.frontend-url` (`https://localhost:4203/placanje/…`); ovaj korak treba ako su drugačiji ili si ranije koristio druge adrese:
   ```json
   {"name":"Parking E2E d.o.o.","contactEmail":"<tvoj email>",
    "successUrl":"https://localhost:4203/placanje/uspeh",
    "failedUrl":"https://localhost:4203/placanje/neuspeh",
    "errorUrl":"https://localhost:4203/placanje/greska"}
   ```
4. `PUT /api/admin/clients/{merchantId}/payment-methods/CARD/config`: `{"acquirerMerchantId":"BANK-MRC-PARKING-01"}` (prodavac iz seed-a banke). Bez ovoga checkout ne nudi karticu.
5. Authorize → Logout. `POST /auth/login` kao `parking-e2e` sa `temporaryPassword`, pa novi token u Authorize. Dashboard bi tražio promenu lozinke (`POST /auth/change-password`); API to ne traži, ali je možeš promeniti.
6. `PUT /api/client/webhook`: `{"url":"https://localhost:8085/api/payments/webhook"}`
7. `POST /api/client/webhook/secret`: vrednost `secret` (`whsec_…`) upiši u `scripts/e2e/.env` kao `PARKING_WEBHOOK_SECRET` **i** u `parking-backend/.env` kao `PARKING_PSP_WEBHOOK_SECRET`. Prikazuje se samo jednom; nova rotacija poništava staru tajnu.

Za isto preko dashboard-a (4200) korak 4 i koraci 6–7 još nemaju ekran.

## 6. Skripte

```bash
cp scripts/e2e/.env.example scripts/e2e/.env          # pa popuni (korak 5); iste vrednosti u parking-backend/.env

node scripts/e2e/psp.mjs init                          # nova porudžbina ORD-E2E-<vreme>, 250.00 RSD
node scripts/e2e/psp.mjs init ORD-1 250.00 RSD         # zadat merchantOrderId, iznos, valuta
node scripts/e2e/psp.mjs status ORD-1                  # GET /api/v1/transactions?merchantOrderId=ORD-1
```

`psp.mjs init` ispisuje sirov odgovor PSP-a i `paymentPageUrl`, koji se otvara u browseru (to je korak "parking preusmerava kupca"). Za pun UI tok koristi `parking-frontend` (`https://localhost:4203`).

`parking-backend` proverava potpis webhook-a (`docs/parking-psp-api.md`, "Provera potpisa") i u logu ispisuje red tipa:

```
Webhook <eventId>: SUCCESS za porudžbinu ORD-E2E-A -> PAID
```

Pogrešan potpis daje `401` i `Webhook odbijen (401): …`. Isti `eventId` ponovo se zanemaruje. Stranice povratka na `parking-frontend` (`/placanje/uspeh|neuspeh|greska`) su za kupca; parking session se aktivira tek kad stigne potvrđen webhook (ili upit statusa).

## 7. Scenariji

Test kartice (seed banke, CVV iz loga banke pri prvom pokretanju; zavisi od `BANK_CVK`):

| Kartica | Važi do | Stanje |
| --- | --- | --- |
| Visa `4111 1111 1111 1111` | 12/29 | 100.000 RSD |
| Mastercard `5555 5555 5555 4444` | 12/29 | 50.000 RSD |
| Visa `4012 8888 8888 1881` | 12/29 | **100 RSD** (za nedovoljna sredstva) |

Svaki scenario počinje sa `node scripts/e2e/psp.mjs init <ORD-…> <iznos>` i otvaranjem `paymentPageUrl`, osim ako piše drugačije. Status se uvek može proveriti sa `psp.mjs status <ORD-…>`.

### a) Uspešno plaćanje → webhook SUCCESS sa ispravnim potpisom

1. `psp.mjs init ORD-A 250.00` → `HTTP 201`, `status` `INITIATED`.
2. Checkout pokazuje "Parking E2E d.o.o." i `250,00 RSD` sa odbrojavanjem (15 min). Klik na "Plaćanje platnom karticom".
3. Forma banke (4201): Visa `4111…1111`, `12/29`, CVV iz loga, bilo koje ime → "Plati".

**Očekivano:**
- Forma: "Plaćanje je uspešno", odbrojavanje 3 s, pa preusmerenje.
- Browser ide preko `localhost:8083/card/return` i `localhost:8443/checkout/{id}/return` na `localhost:8085/placanje/uspeh?merchantOrderId=ORD-A`, gde piše "Status iz webhook-a: SUCCESS".
- Lažni parking: `WEBHOOK SUCCESS order=ORD-A … (potpis OK)`, u telu `amount` `250.00`, `paymentMethod` `CARD`, `globalTransactionId` i `acquirerTimestamp` popunjeni.
- `psp.mjs status ORD-A` → `SUCCESS`, isti `globalTransactionId`.
- Dodatna provera: ako u adresi `card/return?…&status=RESERVED` ručno upišeš `status=DECLINED` i otvoriš je, kupac i dalje završi na `/placanje/uspeh` (status iz URL-a se ignoriše).

### b) Nedovoljno sredstava → FAILED

1. `psp.mjs init ORD-B 250.00`, izaberi karticu.
2. Visa `4012 8888 8888 1881` (stanje 100 RSD).

**Očekivano:**
- Forma: "Plaćanje je odbijeno. Proverite podatke kartice ili stanje na računu."
- Kupac završi na `/placanje/neuspeh`.
- Webhook `FAILED`, potpis OK, `globalTransactionId` popunjen (banka je dala ishod).

### c) Kupac zatvori tab posle unosa kartice → webhook ipak stigne

1. `psp.mjs init ORD-C 300.00`, izaberi karticu, unesi Visa `4111…1111`.
2. Klikni "Plati" i **odmah zatvori tab** (pre preusmerenja od 3 s).

**Očekivano:**
- Lažni parking za 1–2 s dobija `WEBHOOK SUCCESS order=ORD-C (potpis OK)`, a red `POVRATAK KUPCA` za ORD-C se ne pojavljuje.
- `psp.mjs status ORD-C` → `SUCCESS`.
- Tok ne zavisi od browsera: banka šalje callback plugin-u, plugin proverava status upitom banci i javlja Core-u, Core šalje webhook.

### d) Ponovljen init sa istim merchantOrderId → 200, ista transakcija

1. `psp.mjs init ORD-D 250.00 RSD` → `HTTP 201`.
2. Isto još jednom → `HTTP 200`, isti `pspTransactionId` i `paymentPageUrl`, `status` trenutni (npr. `SUCCESS` ako si u međuvremenu platio).
3. `psp.mjs init ORD-D 300.00 RSD` → `HTTP 409` "Porudžbina sa ovim merchantOrderId već postoji sa drugim iznosom ili valutom".

**Očekivano:** nijedan ponovljen poziv ne pravi novu transakciju ni webhook.

### e) Istekla forma banke → EXPIRED

Forma banke važi 15 min (`bank.payment.ttl`). Za brži test banku pokreni sa kraćim rokom:

```bash
cd acquirer-bank && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev -Dspring-boot.run.arguments=--bank.payment.ttl=1m
```

**e1. Kupac otvori formu posle isteka.**

1. `psp.mjs init ORD-E1 120.00`, izaberi karticu, ne plaćaj.
2. Sačekaj da odbrojavanje na formi istekne (forma sama pređe na "Rok za plaćanje je istekao"), pa osveži stranicu forme.

**Očekivano:**
- Osvežena forma: "Rok za plaćanje je istekao" i link za povratak.
- Za 1–2 s webhook `EXPIRED`, `paymentMethod` `CARD`, `globalTransactionId` `null`.
- Povratak vodi na `/placanje/neuspeh`.

**e2. Kupac se više ne vrati.**

1. `psp.mjs init ORD-E2 120.00`, izaberi karticu, zatvori tab.
2. Čekaj.

**Očekivano:** reconciler u card-plugin-u posle `card.reconciler.initiated-timeout` (17 min od izbora kartice) pita banku, banka kaže `EXPIRED`, i stiže webhook `EXPIRED`. Za brži test plugin pokreni sa `-Dspring-boot.run.arguments=--card.reconciler.initiated-timeout=2m`. Webhook tada stiže 2–3 min posle izbora kartice.

**e3 (opciono). Kupac ne izabere način plaćanja.** Posle 15 min (`psp.transactions.selection-timeout`) transakcija prelazi u `EXPIRED`, a webhook ima `paymentMethod` `null`. Checkout prikaže poruku o isteku čim odbrojavanje dođe do nule.

### f) card-plugin ugašen dok kupac bira karticu → 503, ponovni izbor radi kad se plugin vrati

1. `psp.mjs init ORD-F 99.90`, otvori checkout.
2. Ugasi card-plugin (`Ctrl+C`). Proveri da 8083 više ne sluša.
3. Klikni "Plaćanje platnom karticom".

**Očekivano posle klika:**
- Checkout: "Servis za plaćanje trenutno nije dostupan, pokušajte ponovo", dugme ponovo aktivno.
- `psp.mjs status ORD-F` → `INITIATED`, `paymentMethod` `null` (izbor je poništen).

4. Pokreni card-plugin ponovo i klikni ponovo.

**Očekivano:** forma banke se otvara, plaćanje i webhook teku kao u (a).

### g) parking-backend ugašen → webhook se ponavlja i stigne kad se upali

1. Ugasi `parking-backend` (`Ctrl+C`, ili `docker compose stop parking-backend` ako je u Docker-u).
2. `psp.mjs init ORD-G 75.50` i plati kao u (a).
3. U logu psp-backend-a prati pokušaje:
   ```
   Webhook <eventId> pokušaj 1 nije uspeo (greška u konekciji), sledeći za PT30S
   Webhook <eventId> pokušaj 2 nije uspeo (greška u konekciji), sledeći za PT1M
   ```
4. Posle par minuta pokreni `parking-backend` ponovo.

**Očekivano:**
- Na sledećem zakazanom pokušaju parking-backend loguje `Webhook <eventId>: SUCCESS za porudžbinu ORD-G -> …`, sa istim `eventId` kao u logu PSP-a.
- psp-backend loguje `Webhook <eventId> isporučen`.
- Svaki pokušaj ima nov `t` i potpis, ali isto telo.
- Raspored je 30 s, 1, 2, 4, 8, 16, 32 min, pa 3 × 1 h (11 pokušaja). Posle svih neuspeha isporuka je `FAILED` uz upozorenje u logu, a status je i dalje dostupan preko `psp.mjs status`.

## 8. Varijanta Docker: servisi za kartice u Docker-u, psp-backend i parking lokalno

`acquirer-bank`, `card-plugin`, `bank-payment-form`, `psp-checkout` i njihov Postgres rade iz `docker-compose.yml` (detalji u [docker/README.md](../../docker/README.md)). Lokalno rade `psp-backend` (8443) i parking (`parking-backend` 8085, `parking-frontend` 4203). Portovi su isti kao gore, pa browser i skripte ne primećuju razliku. Parking može i u Docker-u: `docker compose --profile parking up -d --build --wait`.

| Servis | Gde | Pokretanje |
| --- | --- | --- |
| `acquirer-bank`, `card-plugin`, obe forme, Postgres | Docker | `docker compose up -d --build --wait` |
| `psp-backend` | lokalno | `cd psp-backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` |
| `parking-backend`, `parking-frontend` | lokalno | vidi [kt1-parking-pokretanje-i-test.md](../../docs/kt1-parking-pokretanje-i-test.md) |

**Razlike u pripremi u odnosu na korake 1–4:**

- Lokalni PostgreSQL treba za `sep_db` i `parking_db`. `bank_db` i `card_plugin_db` su u kontejneru (volume `pgdata`), odvojene od lokalnih.
- Sertifikati: isti `certs/` (korak 2) i isti CA u trust store-u. Kontejneri ih čitaju read-only iz `certs/`. Na Linux-u pogledaj napomenu o vlasniku keystore-a u `docker/README.md`.
- `.env`: umesto `acquirer-bank/.env` i `card-plugin/.env` popunjava se jedan `.env` u korenu (`cp .env.example .env`). `PSP_INTERNAL_TOKEN` u njemu mora biti **ista vrednost** kao `PSP_CARD_PLUGIN_TOKEN` u `psp-backend/.env`. `psp-backend/.env`, `parking-backend/.env` i `scripts/e2e/.env` su isti kao u koraku 3.
- CVV-ovi: u korenski `.env` pre **prvog** starta upiši `BANK_SPRING_PROFILES=docker,dev`, pa ih nađi sa `docker compose logs acquirer-bank | grep CVV`. Profil `dev` je samo za ručni test.

**Redosled:**

1. `docker compose up -d --build --wait` (prvi build traje nekoliko minuta; `--wait` se vraća kad su svi kontejneri healthy).
2. psp-backend sa profilom `dev` (obavezan, kao u koraku 4).
3. Podešavanje klijenta preko Swagger-a kao u koraku 5, pa parking-backend i parking-frontend.

**Kako saobraćaj ide:** psp-backend zove plugin na `https://localhost:8083/card` (objavljen port). Plugin javlja Core-u na `https://host.docker.internal:8443`, pa psp-backend mora da sluša na svim interfejsima (podrazumevano je tako). Ako Windows firewall pita za `java.exe`, dozvoli privatne mreže. Banka i plugin se međusobno zovu preko mTLS-a samo u docker mreži (`acquirer-bank:9082`, `card-plugin:9083`), pa ti portovi nisu na hostu.

**Scenariji:** svi iz odeljka 7 rade isto. Razlike:

| Scenario | Šta je drugačije |
| --- | --- |
| a, b, c, d, g | ništa |
| e | kraći `bank.payment.ttl` i `card.reconciler.initiated-timeout` se ne mogu zadati kroz compose bez izmene `docker-compose.yml`. Sa podrazumevanim rokovima (15 i 17 min) scenario radi, samo sporije. Za brzu varijantu koristi lokalno pokretanje |
| f | plugin se gasi sa `docker compose stop card-plugin` i vraća sa `docker compose up -d --wait card-plugin` |

Logovi: `docker compose logs -f acquirer-bank card-plugin`. Gašenje: `docker compose down` (baze ostaju) ili `docker compose down -v` (novi seed i novi CVV-ovi u logu pri sledećem startu).

Kad nešto ne radi u ovoj varijanti:

- Plaćanje uspe u formi, ali status u PSP-u ostane `REDIRECTED` i webhook ne stiže: plugin ne može do Core-a. Proveri `docker compose logs card-plugin | grep Core`: "Core nije dostupan" znači da psp-backend ne radi ili ga firewall blokira, a "Core je odbio X-Internal-Token" da se `PSP_INTERNAL_TOKEN` i `PSP_CARD_PLUGIN_TOKEN` razlikuju. Kad se uzrok otkloni, reconciler plugina ponovo šalje status.
- `docker compose up` odbija start sa `required variable … is missing a value`: ta vrednost fali u korenskom `.env`.
- Kontejner banke ili plugina se ne podigne (`unhealthy` ili restart): `docker compose logs acquirer-bank`. Najčešće pogrešna lozinka keystore-a ili `certs/` nije na mestu (`CERTS_DIR`).

## Gde gledati kad nešto ne radi

- Checkout ne nudi karticu: nema `PSP_CARD_PLUGIN_TOKEN`, CARD config (korak 5.4), ili je CARD pretplata neaktivna.
- Izbor kartice daje 502 "Plaćanje ovim načinom trenutno nije moguće": plugin je odbio init, najčešće pogrešan `acquirerMerchantId` ili token. Transakcija je tada `ERROR`, pa treba nova porudžbina.
- Forma banke prazna ili "Banka trenutno nije dostupna": browser ne veruje CA-u (korak 2), ili banka ne radi.
- Webhook nikad ne stiže, a psp-backend loguje `nedozvoljena adresa`: psp-backend nije pokrenut sa profilom `dev`.
- Webhook `401` / `Webhook odbijen`: tajna u `parking-backend/.env` (`PARKING_PSP_WEBHOOK_SECRET`) nije poslednja rotirana (ista kao u `scripts/e2e/.env`).

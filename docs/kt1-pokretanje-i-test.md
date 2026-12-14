# KT1: pokretanje i testiranje mog dela

Moj deo: `acquirer-bank`, `bank-payment-form`, `card-plugin`, transakcije u PSP Core-u (`psp-backend`, paket `payment`) i `psp-checkout`. Za krajnji webhook i povratak kupca koristi se stvarni parking ([kt1-parking-pokretanje-i-test.md](kt1-parking-pokretanje-i-test.md)).

Servisi za kartice rade u Docker-u, a `psp-backend` i parking lokalno. Detalji i varijanta bez Docker-a su u [scripts/e2e/README.md](../scripts/e2e/README.md). Sve komande su iz korena repoa (Git Bash), osim ako piše drugačije.

| Servis | Adresa | Gde radi |
| --- | --- | --- |
| `psp-backend` (Core + Swagger) | <https://localhost:8443/swagger-ui.html> | lokalno |
| `psp-checkout` | <https://localhost:4202> | Docker |
| `card-plugin` | <https://localhost:8083> | Docker |
| `acquirer-bank` (API za formu) | <https://localhost:8082> | Docker |
| `bank-payment-form` | <https://localhost:4201> | Docker |
| `parking-backend` | <https://localhost:8085> | lokalno |
| `parking-frontend` | <https://localhost:4203> | lokalno |

---

## Deo 1: pokretanje

### 1. Preduslovi (jednom)

- Docker Desktop (pokrenut), Java 17, Node 18 ili noviji, Git Bash (u njemu je OpenSSL 3.2+).
- Lokalni PostgreSQL sa bazom `sep_db` za `psp-backend`. `bank_db` i `card_plugin_db` su u Docker-u.
- Grana: `development` (ili `card-payment` ako je lokalno ista kao `development`).

### 2. Sertifikati i CA (jednom)

```bash
scripts/mtls/generate-certs.sh
```

Napravi `certs/` (CA, keystore-ovi, `certs/passwords.env`). Zatim u PowerShell-u dodaj CA u Windows trust store, da browser veruje formi na `https://localhost:8082`:

```powershell
certutil -user -addstore Root certs\ca.crt
```

Restartuj browser.

### 3. `.env` fajlovi (jednom)

**a) `.env` u korenu** (za Docker): `cp .env.example .env`, pa popuni:

| Promenljiva | Vrednost |
| --- | --- |
| `POSTGRES_PASSWORD`, `BANK_DB_PASSWORD`, `CARD_DB_PASSWORD` | svaka svoja, `openssl rand -base64 48` |
| `BANK_PAN_HMAC_KEY`, `BANK_CVK` | svaki svoj, `openssl rand -base64 48` (moraju biti različiti) |
| `PSP_INTERNAL_TOKEN` | npr. `openssl rand -hex 24`. Ista vrednost ide u `psp-backend/.env` |
| četiri `*_TLS_*_PASSWORD` | prepiši iz `certs/passwords.env` |
| `BANK_SPRING_PROFILES` | `docker,dev`, da banka ispiše CVV-ove test kartica (samo za ručni test) |

**b) `psp-backend/.env`**: `cp psp-backend/.env.example psp-backend/.env`, pa:

- `PSP_CARD_PLUGIN_TOKEN` = ista vrednost kao `PSP_INTERNAL_TOKEN` iz korenskog `.env`;
- `PSP_WEBHOOK_KEY` = izlaz `openssl rand -base64 32`.

**c) `scripts/e2e/.env`** se popunjava u koraku 6.

### 4. Podizanje servisa u Docker-u

```bash
docker compose up -d --build --wait
docker compose ps                                     # svih 5 mora biti "healthy"
docker compose logs acquirer-bank | grep CVV          # CVV-ovi test kartica: zapiši ih
```

Prvi build traje nekoliko minuta. CVV-ovi se ispisuju samo pri prvom startu sa praznom bazom. Ako ih nema: `docker compose down -v`, pa ponovo `up`.

### 5. Pokretanje psp-backend-a

```bash
cd psp-backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Profil `dev` je obavezan, jer samo on dozvoljava webhook na `localhost`. Ako Windows firewall pita za `java.exe`, dozvoli privatne mreže: plugin iz Docker-a javlja status Core-u preko `host.docker.internal:8443`.

### 6. Podešavanje klijenta (jednom, preko Swagger-a)

Na <https://localhost:8443/swagger-ui.html>. Token se unosi preko dugmeta **Authorize**, samo vrednost tokena bez `Bearer`.

1. `POST /auth/login` kao `superadmin` (lozinka je `app.admin.password` u `psp-backend/src/main/resources/application.properties`) → `accessToken` u Authorize.
2. `POST /api/admin/client` sa `{"name":"Parking E2E d.o.o.","contactEmail":"<tvoj email>","username":"parking-e2e"}`. Zapiši `merchantId`, `apiKey` i `temporaryPassword` (prikazuju se samo jednom).
3. `PUT /api/admin/client/{merchantId}` sa adresama povratka na `parking-frontend` (podrazumevano ih već upisuje `app.parking.frontend-url` pri registraciji):
   ```json
   {"name":"Parking E2E d.o.o.","contactEmail":"<tvoj email>",
    "successUrl":"https://localhost:4203/placanje/uspeh",
    "failedUrl":"https://localhost:4203/placanje/neuspeh",
    "errorUrl":"https://localhost:4203/placanje/greska"}
   ```
4. `PUT /api/admin/clients/{merchantId}/payment-methods/CARD/config` sa `{"acquirerMerchantId":"BANK-MRC-PARKING-01"}`.
5. Logout, pa `POST /auth/login` kao `parking-e2e` sa `temporaryPassword` → novi token u Authorize.
6. `PUT /api/client/webhook` sa `{"url":"https://localhost:8085/api/payments/webhook"}`.
7. `POST /api/client/webhook/secret` → zapiši `secret` (`whsec_…`).
8. `cp scripts/e2e/.env.example scripts/e2e/.env` i upiši `PARKING_MERCHANT_ID`, `PARKING_API_KEY`, `PARKING_WEBHOOK_SECRET`. Iste vrednosti u `parking-backend/.env` kao `PARKING_PSP_*`.

### 7. Parking

Po [kt1-parking-pokretanje-i-test.md](kt1-parking-pokretanje-i-test.md): baza `parking_db`, `parking-backend/.env` (uključujući `PARKING_TLS_*`), pa:

```bash
cd parking-backend && ./mvnw spring-boot:run
cd parking-frontend && npm start
```

Webhook u logu parking-backend-a izgleda kao `Webhook <eventId>: SUCCESS za porudžbinu …`.

### 8. Gašenje

- psp-backend i parking: `Ctrl+C` u njihovim terminalima.
- Docker: `docker compose down` (baze ostaju) ili `docker compose down -v` (briše baze; sledeći start pravi novi seed i nove CVV-ove).

---

## Deo 2: testiranje

### 9. Automatski testovi

Docker Desktop mora da radi, jer Postgres testovi koriste Testcontainers (bez Docker-a se preskaču).

| Modul | Komanda | Očekivano |
| --- | --- | --- |
| `acquirer-bank` | `cd acquirer-bank && ./mvnw test` | 130 testova, 0 grešaka |
| `card-plugin` | `cd card-plugin && ./mvnw test` | 89 testova, 0 grešaka |
| `psp-backend` | `cd psp-backend && ./mvnw clean test` | 117 testova, 0 grešaka |
| `bank-payment-form` | `cd bank-payment-form && npx ng test --watch=false --browsers=ChromeHeadless` | 90 testova |
| `psp-checkout` | `cd psp-checkout && npx ng test --watch=false --browsers=ChromeHeadless` | 44 testa |

### 10. Ručni scenariji u browseru

Svaki scenario počinje sa:

```bash
node scripts/e2e/psp.mjs init <ORD-…> <iznos>     # npr. init ORD-A 250.00
```

pa se u browseru otvori ispisani `paymentPageUrl` (checkout na 4202). Status u svakom trenutku: `node scripts/e2e/psp.mjs status <ORD-…>`.

Test kartice (važe do `12/29`, CVV iz koraka 4):

| Kartica | Stanje |
| --- | --- |
| Visa `4111 1111 1111 1111` | 100.000 RSD |
| Mastercard `5555 5555 5555 4444` | 50.000 RSD |
| Visa `4012 8888 8888 1881` | **100 RSD** (za nedovoljna sredstva) |

**a) Uspešno plaćanje.** Na checkout-u izaberi karticu, pa na formi unesi Visa `4111…`.
- Forma prikaže "Plaćanje je uspešno" i posle 3 s preusmeri.
- Kupac završi na `localhost:8085/placanje/uspeh`, gde piše status iz webhook-a `SUCCESS`.
- Lažni parking: `WEBHOOK SUCCESS … (potpis OK)`, `amount` `250.00`, popunjen `globalTransactionId`.

**b) Nedovoljno sredstava.** Kartica `4012 8888 8888 1881`, iznos 250.00.
- Forma prikaže "Plaćanje je odbijeno…", a kupac završi na `/placanje/neuspeh`.
- Webhook `FAILED`.

**c) Kupac zatvori tab.** Klikni "Plati" i odmah zatvori tab, pre preusmerenja.
- Webhook `SUCCESS` ipak stigne za 1–2 s, a red `POVRATAK KUPCA` se ne pojavi.

**d) Ponovljen init.**
- Isti `init ORD-D 250.00` dvaput: prvi daje `HTTP 201`, drugi `HTTP 200` sa istim `pspTransactionId`.
- `init ORD-D 300.00`: `HTTP 409`.

**e) Istekla forma.** Izaberi karticu i ne plaćaj 15 min (u Docker-u se rok ne skraćuje), pa osveži formu.
- Forma prikaže "Rok za plaćanje je istekao".
- Webhook `EXPIRED`.

Brža varijanta (rok 1 min) zahteva lokalno pokretanje banke: [scripts/e2e/README.md](../scripts/e2e/README.md#e-istekla-forma-banke--expired).

**f) Plugin ugašen.**
1. `init ORD-F 99.90` i otvori checkout.
2. `docker compose stop card-plugin`, pa klikni karticu.
   - Poruka "Servis za plaćanje trenutno nije dostupan, pokušajte ponovo".
   - `status ORD-F` vraća `INITIATED` i `paymentMethod` `null`.
3. `docker compose up -d --wait card-plugin`, pa klikni ponovo.
   - Forma se otvara i plaćanje prolazi kao u (a).

**g) parking-backend ugašen.** Ugasi `parking-backend` (`Ctrl+C`), pa plati kao u (a).
- psp-backend loguje "Webhook … pokušaj 1 nije uspeo …, sledeći za PT30S", zatim PT1M itd.
- Kad parking-backend ponovo pokreneš, na sledećem pokušaju loguje `Webhook …: SUCCESS za porudžbinu …` sa istim `eventId`.

### 11. Bezbednosne provere

- **Izmenjen status u povratku.** Posle (a) u adresi `localhost:8083/card/return?…&status=RESERVED` promeni `status` u `DECLINED` i otvori je. Kupac i dalje završi na `/placanje/uspeh`, jer se status iz URL-a ignoriše.
- **mTLS portovi nisu objavljeni.** `curl -m 3 http://localhost:9082` i `curl -m 3 http://localhost:9083` ne uspevaju da se povežu. `docker compose ps` pokazuje samo 8082, 8083, 4201 i 4202.
- **Nema PAN-a u logovima.** `docker compose logs | grep -c 4111111111111111` vraća `0`.
- **Pogrešan API ključ.** Promeni `PARKING_API_KEY` u `scripts/e2e/.env`. `psp.mjs init` dobija `401`. Posle vrati pravi ključ.
- **Iznos se ne menja na formi.** Iznos je samo tekst, a banka ga čita iz svoje baze.

---

## To-do lista

### Pokretanje

- [ ] 1. Preduslovi: Docker Desktop, Java 17, Node 18+, `sep_db`, `parking_db`, grana `development`
- [ ] 2. `scripts/mtls/generate-certs.sh` i CA u Windows trust store-u (browser restartovan)
- [ ] 3a. Korenski `.env` popunjen (sa `BANK_SPRING_PROFILES=docker,dev`)
- [ ] 3b. `psp-backend/.env` (`PSP_CARD_PLUGIN_TOKEN` = `PSP_INTERNAL_TOKEN`, `PSP_WEBHOOK_KEY`, `PSP_TLS_*`)
- [ ] 3c. `parking-backend/.env` (`PARKING_PSP_*` = vrednosti iz e2e, `PARKING_TLS_*`)
- [ ] 4. `docker compose up -d --build --wait`, svih 5 healthy, CVV-ovi zapisani
- [ ] 5. psp-backend pokrenut sa profilom `dev`
- [ ] 6. Klijent podešen preko Swagger-a (klijent, URL-ovi povratka, CARD config, webhook, tajna)
- [ ] 6.8. `scripts/e2e/.env` popunjen
- [ ] 7. parking-backend i parking-frontend pokrenuti

### Automatski testovi

- [ ] `acquirer-bank`: 130
- [ ] `card-plugin`: 89
- [ ] `psp-backend`: 117
- [ ] `bank-payment-form`: 90
- [ ] `psp-checkout`: 44

### Ručni scenariji

- [ ] a) Uspešno plaćanje → webhook SUCCESS, potpis OK, `/placanje/uspeh`
- [ ] b) Nedovoljno sredstava → FAILED, `/placanje/neuspeh`
- [ ] c) Zatvoren tab → webhook SUCCESS ipak stigne
- [ ] d) Ponovljen init → 201, pa 200 (ista transakcija), drugi iznos → 409
- [ ] e) Istekla forma → "Rok za plaćanje je istekao", webhook EXPIRED
- [ ] f) Plugin ugašen → 503 i izbor poništen; posle starta plaćanje prolazi
- [ ] g) parking-backend ugašen → webhook se ponavlja i stigne kad se upali

### Bezbednosne provere

- [ ] Izmenjen `status` u povratnoj adresi se ignoriše
- [ ] 9082/9083 nisu dostupni sa hosta
- [ ] Nema PAN-a u logovima kontejnera
- [ ] Pogrešan API ključ → 401

### Na kraju

- [ ] `docker compose down` (ili `down -v` za čist start)

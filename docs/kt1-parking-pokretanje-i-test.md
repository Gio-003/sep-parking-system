# KT1: parking sistem, pokretanje i test (student 3)

Moj deo: `parking-backend` (8085) i `parking-frontend` (4203). Zamenjuju lažni parking (`scripts/e2e/fake-parking.mjs`) na istom portu i putanji webhook-a. Plaćanje ide preko stvarnog PSP-a i plaćanja karticom ([kt1-pokretanje-i-test.md](kt1-pokretanje-i-test.md)).

| Servis | Adresa | Gde radi |
| --- | --- | --- |
| `parking-frontend` | <https://localhost:4203> | lokalno (`ng serve`) ili Docker (profil `parking`) |
| `parking-backend` (+ Swagger) | <https://localhost:8085/swagger-ui.html> | lokalno ili Docker (profil `parking`) |
| `psp-backend` | <https://localhost:8443> | lokalno, profil `dev` |
| servisi za kartice, `psp-checkout` | 8082, 8083, 4201, 4202 | Docker |

## Deo 1: pokretanje

1. **Kartice i PSP** po [kt1-pokretanje-i-test.md](kt1-pokretanje-i-test.md), koraci 1–6. Lažni parking (korak 7) se **ne** pokreće, jer parking-backend zauzima port 8085.
2. **Baza** `parking_db` na lokalnom PostgreSQL-u: `CREATE DATABASE parking_db;`.
3. **`parking-backend/.env`**: `cp parking-backend/.env.example parking-backend/.env`, pa popuni:
   - `PARKING_DB_PASSWORD`;
   - `PARKING_JWT_SECRET` (`openssl rand -base64 64 | tr -d '\n'`);
   - `PARKING_PSP_MERCHANT_ID`, `PARKING_PSP_API_KEY`, `PARKING_PSP_WEBHOOK_SECRET`: iste vrednosti kao `PARKING_*` u `scripts/e2e/.env` (korak 6 iz uputstva za kartice).
4. **Adrese povratka u PSP-u** prebaci na parking aplikaciju (Swagger PSP-a, kao superadmin):
   ```
   PUT /api/admin/client/{merchantId}
   {"name":"Parking E2E d.o.o.","contactEmail":"…",
    "successUrl":"https://localhost:4203/placanje/uspeh",
    "failedUrl":"https://localhost:4203/placanje/neuspeh",
    "errorUrl":"https://localhost:4203/placanje/greska"}
   ```
   Webhook ostaje `https://localhost:8085/api/payments/webhook`.
5. **Backend i frontend**, svaki u svom terminalu:
   ```bash
   cd parking-backend && ./mvnw spring-boot:run
   cd parking-frontend && npm ci && npx ng serve
   ```

**Ili u Docker-u:** u korenski `.env` dodaj `PARKING_*` promenljive (vidi `.env.example`), pa `docker compose --profile parking up -d --build --wait`. Ako je volume baze napravljen ranije, `parking_db` se pravi jednom komandom iz [docker/README.md](../docker/README.md#parking-sistem-profil-parking).

## Deo 2: testiranje

### Automatski testovi

| Modul | Komanda | Očekivano |
| --- | --- | --- |
| `parking-backend` | `cd parking-backend && ./mvnw test` | 35 testova (3 traže Docker) |
| `parking-frontend` | `cd parking-frontend && npx ng test --watch=false --browsers=ChromeHeadless` | 17 testova |

### Ručni scenariji (<https://localhost:4203>)

Test kartice i CVV-ovi su iz uputstva za kartice (`docker compose logs acquirer-bank | grep CVV`).

| # | Koraci | Očekivano |
| --- | --- | --- |
| a | **Registracija** sa novim email-om | Prijavljen si i na stranici Vozila. Isti email ponovo daje "Nalog … već postoji". Slaba lozinka (`abcdefgh`) se odbija na formi i na serveru. |
| b | **Vozilo** `bg 123-ab` | Prikazuje se kao `BG 123-AB`. `BG123AB` ponovo daje "već uneto". |
| c | **Zone** (i bez prijave) | 5 zona sa cenovnikom, vremenom naplate, trajanjem i produženjem. Oznaka "Naplata sada važi" ili "Sada besplatno". |
| d | **Uspešno parkiranje:** Parkiraj, garaža G1, vozilo, 2 h, pa Plati | Trajanja imaju cene sa servera (preko 19 h noćna cena). Checkout PSP-a, kartica, Visa `4111…`. Povratak na `/placanje/uspeh`: "Plaćanje je uspešno", parking važi do… Na Aktivno je odbrojavanje. |
| e | **Odbijeno plaćanje:** kartica `4012 8888 8888 1881` (100 RSD), iznos veći od 100 | `/placanje/neuspeh`: "Plaćanje nije uspelo". Nema aktivne sesije. Istorija → Plaćanja: Neuspešno. |
| f | **Druga sesija za isto vozilo** dok prva traje | "Vozilo … već ima aktivnu sesiju u zoni … do HH:mm" |
| g | **Pravila zone:** Z1 posle 20:30 ili nedeljom | Nudi se samo ono što staje do 21:00, ili poruka "Naplata u zoni sada ne važi …" |
| h | **Zatvoren tab:** posle "Plati" na formi banke odmah zatvori tab | U novom tabu (posle prijave) na Aktivno sesija ipak postoji: aktivirao ju je webhook |
| i | **Izmenjena adresa povratka:** posle (e) promeni `/placanje/neuspeh` u `/placanje/uspeh` | I dalje "Plaćanje nije uspelo": status se čita iz backend-a |
| j | **Dupli klik** na Plati | Jedna porudžbina u istoriji. Ponovljen zahtev vraća istu porudžbinu i isti link PSP-a. |
| k | **Druga valuta:** zona P2 (EUR) | Cena u EUR, isti iznos na checkout-u PSP-a. Banka ga konvertuje u RSD. |
| l | **Webhook kasni:** ugasi parking-backend, plati, pa ga upali posle ~1 min | PSP ponavlja webhook (30 s, 1 min…). Kad parking proradi, sesija se aktivira. Stranica rezultata u međuvremenu prikazuje "Plaćanje se obrađuje". |
| m | **Detalji parkiranja:** posle (d) Aktivno, pa "Detalji i plaćanje", pa "Proveri plaćanje kod PSP-a" | Vide se vozilo, zona, početak i kraj, iznos, način plaćanja, PSP transakcija i `globalTransactionId`, i trag "Aktivirano: Plaćanje potvrđeno (ORD-…)". Provera: "PSP potvrđuje uplatu (SUCCESS, …)". |

### Provere bezbednosti

- **Webhook bez potpisa ili sa pogrešnim:** `curl -i -X POST localhost:8085/api/payments/webhook -H 'Content-Type: application/json' -d '{}'` daje `401`.
- **Tuđi podaci:** sa tokenom drugog korisnika `GET /api/orders/{tuđi merchantOrderId}` daje `404`.
- **Iznos:** `POST /api/orders` sa izmenjenim `expectedAmount` daje `409` sa stvarnom cenom. PSP dobija samo iznos koji je izračunao server.
- **Prijava:** 5 pogrešnih lozinki zaredom daje `429` na minut.

## To-do

- [ ] `parking_db` napravljena, `parking-backend/.env` popunjen
- [ ] Adrese povratka u PSP-u na 4203
- [ ] parking-backend i parking-frontend pokrenuti
- [ ] `parking-backend`: 35 testova; `parking-frontend`: 17 testova
- [ ] Scenariji a–m
- [ ] Provere bezbednosti

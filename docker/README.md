# Plaćanje karticom u Docker-u

`docker-compose.yml` u korenu repoa podiže `acquirer-bank`, `card-plugin`, `bank-payment-form`, `psp-checkout` i njihov PostgreSQL. PSP Core (`psp-backend`) za sada radi lokalno na `https://localhost:8443`. Mesto za servise kolega je označeno komentarom na kraju `docker-compose.yml`.

## HTTPS u celom sistemu

Svi servisi rade preko HTTPS-a, sa sertifikatima koje izdaje interni CA (`scripts/mtls/generate-certs.sh`, izlaz u `certs/`).

| Servis | Adresa | Sertifikat |
| --- | --- | --- |
| `psp-backend` (lokalno) | https://localhost:8443 | `psp-backend-keystore.p12` (`PSP_TLS_*` u `psp-backend/.env`) |
| `parking-backend` | https://localhost:8085 | `parking-backend-keystore.p12` (`PARKING_TLS_*`) |
| `acquirer-bank` | https://localhost:8082 (mTLS 9082) | `acquirer-bank-keystore.p12` |
| `card-plugin` / `qr-plugin` | https://localhost:8083 / 8084 (card mTLS 9083) | `card-plugin-` / `qr-plugin-keystore.p12` |
| frontend-i (dashboard 4200, forma banke 4201, checkout 4202, parking 4203, mobilna 4204) | `https://localhost:<port>` | `web.crt` / `web.key` (`ng serve` i nginx u kontejneru) |

Servisi međusobno veruju internom CA-u:
- parking → PSP, PSP → plugin-i i webhook, plugin-i → PSP i banka;
- PSP za webhook veruje i javnim CA-ovima, za prodavce sa javnim sertifikatom.

Kontejneri zovu PSP na hostu preko `https://host.docker.internal:8443`, a to ime je u sertifikatu PSP-a.

Browser veruje sertifikatima kad je CA u trust store-u. Na macOS-u se to radi jednom (posle `generate-certs.sh --force` ponovo):

```bash
sudo security delete-certificate -c "SEP Internal CA" /Library/Keychains/System.keychain   # stari, ako postoji
sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain certs/ca.crt
```

Na Windows-u: `certutil -user -addstore Root certs\ca.crt`. Posle toga restartuj browser.

## Portovi i adrese

| Servis | Na hostu | Samo u docker mreži / kontejneru |
| --- | --- | --- |
| `acquirer-bank` | `8082` HTTPS (forma u browseru) | `9082` mTLS (`/bank/api/**`), `8091` health (127.0.0.1) |
| `card-plugin` | `8083` HTTP (Core, povratak kupca) | `9083` mTLS (callback banke), `8093` health (127.0.0.1) |
| `bank-payment-form` | `4201` | |
| `psp-checkout` | `4202` | |
| `postgres` | | `5432` (`bank_db`, `card_plugin_db`) |

| Ko → koga | Adresa |
| --- | --- |
| banka → plugin (callback, mTLS) | `https://card-plugin:9083/card/callbacks/bank` |
| plugin → banka (mTLS) | `https://acquirer-bank:9082` |
| plugin → Core | `https://host.docker.internal:8443` (Core radi lokalno) |
| Core → plugin | `https://localhost:8083/card` (podrazumevano u psp-backend-u) |
| browser | sve na `localhost`: forma `4201` i `8082`, checkout `4202`, povratak `8083`, `8084` i `8443`; sve preko HTTPS-a (sertifikat `certs/web.crt` i sertifikati servisa iz `generate-certs.sh`) |

Adrese za kontejner su u profilu `docker` (`application-docker.properties`), a Angular aplikacije adresu API-ja dobijaju iz `API_URL` (upisuje se u `config.json` pri startu).

## Priprema (jednom)

1. **Sertifikati:** `scripts/mtls/generate-certs.sh` (iz korena repoa) pravi `certs/`. Montira se read-only u `/certs`, nikad ne ulazi u image. Za formu u browseru CA mora biti u trust store-u, kao u [scripts/e2e/README.md](../scripts/e2e/README.md#2-sertifikati-i-ca-jednom).

   **Linux:** servisi u kontejneru rade kao korisnik `10001`, a skripta pravi fajlove dostupne samo vlasniku. Keystore-ovi sadrže privatni ključ, pa ostaju `600`, samo sa promenjenim vlasnikom:
   ```bash
   sudo chown 10001:10001 certs/*-keystore.p12
   sudo chmod 600 certs/*-keystore.p12
   chmod 644 certs/ca.crt certs/*-truststore.p12
   ```
   Na Windows-u i macOS-u (Docker Desktop) ovo nije potrebno.

2. **Tajne:** `cp .env.example .env` u korenu i popuni (`.env` se ne commituje):
   - lozinke baze i ključevi banke: `openssl rand -base64 48`, svaki svoj;
   - `PSP_INTERNAL_TOKEN`: ista vrednost kao `PSP_CARD_PLUGIN_TOKEN` u `psp-backend/.env`;
   - četiri `*_TLS_*_PASSWORD` iz `certs/passwords.env`. Samo lozinke: putanje su fiksne (`/certs/...`).

   Ako neka obavezna vrednost nedostaje, `docker compose` odbija start i kaže koja.

## Pokretanje

```bash
docker compose up -d --build --wait          # build i start; --wait čeka da svi budu healthy
docker compose ps                            # status i healthcheck
docker compose logs -f card-plugin           # logovi jednog servisa
docker compose stop card-plugin              # gašenje jednog servisa (npr. scenario f)
docker compose down                          # gašenje; baza ostaje u volume-u pgdata
docker compose down -v                       # gašenje i brisanje baze (novi seed pri sledećem startu)
```

**CVV-ovi test kartica:** sa samo profilom `docker` seed ih ne ispisuje. Za ručni test, pri **prvom** startu (prazna baza) postavi u `.env`:

```
BANK_SPRING_PROFILES=docker,dev
```

pa ih nađi sa `docker compose logs acquirer-bank | grep CVV`. **Profil `dev` je samo za ručni test**, nikad za stvarne podatke: ispisuje CVV-ove u log. CVV zavisi od `BANK_CVK`, pa sa istim ključem kao u `acquirer-bank/.env` dobijaš iste CVV-ove kao lokalno.

**Promena `BANK_PAN_HMAC_KEY` ili `BANK_CVK`** traži praznu bazu (`docker compose down -v`), jer su kartice upisane sa HMAC-om starog ključa. Init skripta baze (`docker/postgres/init`) radi samo nad praznim volume-om, pa promena lozinki baze takođe traži `down -v`.

## Health

Spring servisi imaju actuator samo sa `health`, na portu vezanom za `127.0.0.1` u kontejneru (nije objavljen ni dostupan iz mreže). Vraća samo `{"status":"UP"}` (uključuje proveru baze):

```bash
docker compose exec acquirer-bank curl -s http://127.0.0.1:8091/actuator/health
```

nginx kontejneri proveravaju da li služe `config.json`.

## Bezbednost (ukratko)

- Svi kontejneri rade kao non-root: Spring kao `10001`, nginx kao `101`.
- Image ne sadrži sertifikate ni tajne. `.dockerignore` propušta samo izvorni kod.
- Svaki servis ima svog korisnika baze. Korisnik plugina ne može da se poveže na `bank_db`, i obrnuto.
- mTLS portovi, baza i health nisu objavljeni na host.
- nginx šalje CSP (`script-src 'self'`, `connect-src` samo ka API-ju, `form-action 'none'`, `frame-ancestors 'none'`) i ostala bezbednosna zaglavlja.

## Plaćanje QR kodom (profil `qr`)

`qr-plugin` (8084) i `bank-mobile` (4204) su u profilu `qr`. Uputstvo i ručni test su u [docs/qr-placanje.md](../docs/qr-placanje.md).

1. U korenski `.env` dodaj `QR_DB_PASSWORD`, `QR_INTERNAL_TOKEN` i `QR_TLS_*_PASSWORD` (vidi `.env.example`). Sertifikat `qr-plugin`-a pravi `scripts/mtls/generate-certs.sh`.
2. `qr_plugin_db` pravi `docker/postgres/init/15-qr-plugin.sh`, samo nad praznim volume-om. Za postojeći volume: `docker compose up -d postgres && docker compose exec postgres sh /docker-entrypoint-initdb.d/15-qr-plugin.sh`.
3. `docker compose --profile qr up -d --build --wait`

qr-plugin zove banku preko mTLS porta u docker mreži (`https://acquirer-bank:9082`, CN `qr-plugin`), a Core preko `https://host.docker.internal:8443`.

## Parking sistem (profil `parking`)

`parking-backend` (8085) i `parking-frontend` (4203) su u profilu `parking`, pa ih `docker compose up` bez profila ne pokreće i ne traži njihove promenljive.

1. U korenski `.env` dodaj `PARKING_DB_PASSWORD`, `PARKING_JWT_SECRET` (najmanje 64 bajta) i tri `PARKING_PSP_*` vrednosti iz PSP-a (vidi `.env.example`).
2. `parking_db` pravi `docker/postgres/init/20-parking.sh`, ali samo nad praznim volume-om. Za volume napravljen ranije:
   ```bash
   docker compose up -d postgres
   docker compose exec postgres sh /docker-entrypoint-initdb.d/20-parking.sh
   ```
3. `docker compose --profile parking up -d --build --wait`

| Ko → koga | Adresa |
| --- | --- |
| parking → PSP | `https://host.docker.internal:8443` (Core radi lokalno) |
| PSP → parking (webhook) | `https://localhost:8085/api/payments/webhook` (objavljen port) |
| browser | aplikacija `4203`, API `8085` |

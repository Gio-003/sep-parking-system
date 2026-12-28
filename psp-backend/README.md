# psp-backend

PSP Core (Spring Boot 4, Java 17, port **8443**). Ima dva dela:

- **dashboard API** (`controller`, `service`, …): prijava, super admin upravlja klijentima, klijent upravlja svojim načinima plaćanja. Koristi ga `psp-dashboard` (4200).
- **transakcije** (paket `payment`): prodavac (parking) pokreće plaćanje, kupac bira način plaćanja na `psp-checkout` (4202), plugin javlja ishod, PSP šalje webhook prodavcu.

PSP ne zna ništa o parkingu ni o karticama: prodavac je bilo koji klijent, a svaki način plaćanja je plugin (za sada `card-plugin`).

Ugovori:
- [docs/parking-psp-api.md](../docs/parking-psp-api.md): prodavac ↔ PSP (init, povratak kupca, webhook, upit statusa).
- [docs/card-plugin-api.md](../docs/card-plugin-api.md): PSP ↔ card-plugin.
- Ručni end-to-end test celog toka: [scripts/e2e/README.md](../scripts/e2e/README.md).

## Pokretanje

Potrebna je PostgreSQL baza `sep_db` na `localhost:5432` (pristupni podaci u `src/main/resources/application.properties`; šemu pravi Hibernate, `ddl-auto=update`).

```bash
./mvnw spring-boot:run                                  # https://localhost:8443, Swagger na /swagger-ui.html
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # kad je webhook prodavca na localhost-u
./mvnw test                                             # H2 + Testcontainers Postgres (bez Dockera se preskaču)
./mvnw clean test                                       # ako testovi javljaju "Unresolved compilation problem"
```

Aplikaciju pokretati iz `psp-backend/`, jer se `.env` traži u radnom direktorijumu. Šablon je [.env.example](.env.example); `.env` se ne commituje, a prave env varijable imaju prednost.

| Varijabla | Značenje |
| --- | --- |
| `PSP_CARD_PLUGIN_TOKEN` | zajednička tajna sa card-plugin-om (`X-Internal-Token`, u oba smera), ista kao njegov `PSP_INTERNAL_TOKEN`. Bez nje se kartica ne nudi u checkout-u |
| `PSP_WEBHOOK_KEY` | AES-256 ključ (base64 od 32 bajta, `openssl rand -base64 32`) kojim se šifruju webhook tajne klijenata. Bez njega tajna ne može da se napravi (`503`); neispravan ključ sprečava start. Promena ključa poništava sve sačuvane tajne |
| `PSP_CARD_PLUGIN_URL` | opciono, podrazumevano `https://localhost:8083/card` |
| `PSP_CHECKOUT_URL` | opciono, podrazumevano `https://localhost:4202/checkout`. Iz njega se izvodi i CORS origin za `/checkout/api/**` |

Obe tajne su opcione da bi dashboard radio i bez `.env`.

**Profil `dev`** (`application-dev.properties`) uključuje `psp.webhook.allow-private-hosts=true`, jer parking lokalno radi na `localhost`. Bez njega SSRF zaštita odbija webhook URL na loopback ili privatnoj adresi. U produkciji se ne koristi.

## API

| Putanja | Ko | Autentifikacija |
| --- | --- | --- |
| `/auth/login`, `/auth/change-password`, `/api/whoami` | dashboard | JWT (HS512, 30 min) |
| `/api/admin/**` | super admin | JWT + `@PreAuthorize("hasRole('SUPER_ADMIN')")` |
| `/api/client/**` | klijent (prodavac) u dashboard-u | JWT + `@PreAuthorize("hasRole('CLIENT')")` |
| `/api/v1/transactions` | backend prodavca | `X-Merchant-Id` + `X-Api-Key` |
| `/api/v1/transactions/{id}/refund` | backend prodavca: refundacija `SUCCESS` | `X-Merchant-Id` + `X-Api-Key` |
| `/api/internal/transactions/{id}/status` | plugin | `X-Internal-Token` |
| `/checkout/api/{id}`, `/checkout/api/{id}/methods/{code}`, `/checkout/{id}/return` | browser kupca | javno (nepogodiv UUID) |

Za `/api/**` dashboard bezbednost propušta sve na nivou URL-a, pa **svaki novi kontroler mora da ima svoj `@PreAuthorize`**. `/api/v1/**`, `/api/internal/**` i `/checkout/**` imaju zaseban lanac (`payment.security.PaymentSecurityConfig`, `@Order(1)`).

Podešavanja koja nisu deo dashboard ekrana (za sada samo Swagger):

| Ko | Endpoint |
| --- | --- |
| super admin | `PUT /api/admin/clients/{merchantId}/payment-methods/CARD/config` `{"acquirerMerchantId":"…"}`. Bez toga se kartica ne nudi |
| klijent | `PUT /api/client/webhook` `{"url":"…"}` |
| klijent | `POST /api/client/webhook/secret` → `{"secret":"whsec_…"}` (prikazuje se jednom, stara prestaje da važi) |

## Kako radi plaćanje

1. `POST /api/v1/transactions` pravi `PspTransaction` (`INITIATED`, rok za izbor 15 min). Ključ idempotencije je prodavac + `merchantOrderId`: ponovljen zahtev vraća `200` i istu transakciju, a drugačiji iznos ili valuta `409`.
2. Kupac na checkout-u bira metodu. PSP atomski zauzme metodu, van DB transakcije pozove plugin (`POST {pluginUrl}/api/payments`), pa atomski pređe u `REDIRECTED` sa `paymentUrl`:
   - Plugin privremeno nedostupan (5xx, timeout, 401/403/404): izbor se poništava, kupac dobija `503` i može ponovo.
   - Plugin odbio (400/409/422): transakcija prelazi u `ERROR` (`502`).
   - Ista metoda ponovo daje istu formu (init plugina je idempotentan), a druga metoda `409`.
3. Plugin javlja završni status na `POST /api/internal/transactions/{id}/status`. Ako ne javi, `PluginStatusReconciler` posle 20 min sam pita plugin (`GET {pluginUrl}/api/payments/{id}`).
4. Svaka promena statusa ide kroz `TransactionTransitions` (atomski `UPDATE`, audit u `transaction_event`, upis u webhook outbox u istoj DB transakciji). `SUCCESS` sme u `REFUND_PENDING` pa `REFUNDED`; ostali završni statusi se ne menjaju.
5. `POST /api/v1/transactions/{id}/refund` samo za `SUCCESS` tog prodavca. Plugin `200` odmah zatvara `REFUNDED`; `202` ostavlja `REFUND_PENDING`. `PluginStatusReconciler` proverava i `REFUND_PENDING`.
6. `WebhookDispatcher` šalje webhook prodavcu:
   - Potpis je `X-PSP-Signature: t=…,v1=HMAC-SHA256(secret, t + "." + body)`.
   - Ponavljanja: 30 s, 1, 2, 4, 8, 16, 32 min, pa 3 × 1 h (11 pokušaja), zatim `FAILED` uz upozorenje u logu.
   - Isporuke se preuzimaju sa `FOR UPDATE SKIP LOCKED` i zakupom, pa ni dve instance PSP-a ne šalju isti događaj dvaput.
   - Svaki klijent ima ograničen broj istovremenih slanja (`max-in-flight-per-client`), pa spor klijent ne usporava ostale.
7. Kupac se vraća preko `GET /checkout/{id}/return`. PSP ga prema statusu šalje na `successUrl`, `failedUrl` ili `errorUrl` prodavca. Dok ishod nije poznat, šalje ga na `successUrl` sa `&status=pending`.

**SSRF zaštita webhook-a:** `WebhookTargetGuard` razreši host i odbija ga ako je bilo koja adresa loopback, privatna, link-local, CGNAT, ULA ili IPv4 upakovan u IPv6. Proverava se pri čuvanju URL-a i pri svakom slanju. `PinnedHttpSender` (Apache HttpClient 5) se povezuje samo na adrese koje je provera vratila (bez novog DNS upita), ne prati preusmerenja i ne ponavlja zahtev sam.

## Podešavanja (`application.properties`)

| Svojstvo | Podrazumevano | Značenje |
| --- | --- | --- |
| `psp.transactions.selection-timeout` | `15m` | rok da kupac izabere način plaćanja |
| `psp.transactions.expiry-job-interval-ms` | `60000` | koliko često se transakcije bez izbora proglašavaju isteklim (i lenjo, pri svakom pristupu) |
| `psp.transactions.redirected-check-after` | `20m` | posle koliko vremena u `REDIRECTED` Core sam pita plugin |
| `psp.transactions.redirected-recheck-every` | `5m` | najviše jedno pitanje po transakciji u tom periodu |
| `psp.plugin-client.connect-timeout` / `read-timeout` | `3s` / `20s` | pozivi plugin-a |
| `psp.webhook.timeout` | `5s` | jedno slanje webhook-a |
| `psp.webhook.pool-size` | `8` | niti za slanje |
| `psp.webhook.max-in-flight-per-client` | `2` | istovremena slanja po klijentu |
| `psp.webhook.allow-private-hosts` | `false` (`true` u `dev`) | isključuje SSRF proveru adrese |
| `psp.scheduling.enabled` | `true` | poslovi (istek, reconciler, dispečer); u testovima `false` |

## Testovi

`./mvnw test` pokreće testove nad H2 (`src/test/resources/application.properties`, svaki kontekst ima svoju bazu). Postgres testovi (konkurentni init, izbor metode, status od plugina, `SKIP LOCKED` sa dve instance) koriste Testcontainers i preskaču se bez Dockera. Plugin-e i webhook prijemnike glumi WireMock (`payment/support/PluginWireMock`).

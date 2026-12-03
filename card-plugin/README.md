# card-plugin

PSP plugin za plaćanje karticom (Spring Boot, port 8083, baza `card_plugin_db`). Prima init od PSP Core-a, traži formu od acquirer banke, prati ishod plaćanja i javlja ga Core-u. PAN i CVV nikad ne vidi: kartica postoji samo u banci.

Ugovor sa PSP Core-om je u [docs/card-plugin-api.md](../docs/card-plugin-api.md). API banke je u [acquirer-bank/README.md](../acquirer-bank/README.md).

## Pokretanje

Potrebna je PostgreSQL baza `card_plugin_db` na `localhost:5432` (šemu pravi Hibernate, sekvencu za STAN `schema.sql`).

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # dev: lokalna lozinka baze i interni token
./mvnw test                                             # H2 + Testcontainers Postgres (bez Dockera se preskače)
```

Tajne se čitaju iz `card-plugin/.env`, koji se ne commituje (šablon [.env.example](.env.example)). Aplikaciju pokretati iz `card-plugin/`. Prave env varijable imaju prednost.

| Varijabla | Značenje |
| --- | --- |
| `CARD_DB_PASSWORD` | lozinka za bazu (`CARD_DB_URL` i `CARD_DB_USERNAME` su opcioni) |
| `PSP_INTERNAL_TOKEN` | zajednička tajna za `X-Internal-Token` sa Core-om, najmanje 32 karaktera |
| `CARD_BANK_URL` | adresa banke (podrazumevano `http://localhost:8082`) |
| `CARD_CORE_URL` | adresa Core-a za pozive server-server (podrazumevano `http://localhost:8080`) |
| `CARD_CORE_PUBLIC_URL` | adresa Core-a kako je vidi browser kupca (podrazumevano `http://localhost:8080`) |

## Putanje

| Putanja | Ko zove | Zaštita |
| --- | --- | --- |
| `POST /card/api/payments` | PSP Core: init | `X-Internal-Token` |
| `GET /card/api/payments/{pspTransactionId}` | PSP Core: status | `X-Internal-Token` |
| `POST /card/callbacks/bank` | banka: callback | nema (KT1); status se uvek potvrđuje upitom banci |
| `GET /card/return?paymentId=` | browser kupca | nema; status iz URL-a se ignoriše |

## Kako radi

1. **Init**: upiše red sa novim STAN-om (sekvenca `card_stan_seq`, 6 cifara) i `pspTimestamp`-om, commituje ga, pa zove `POST /bank/api/payment-requests`. Ponovljen init sa istim `pspTransactionId` šalje banci isti STAN i `pspTimestamp`, pa banka vraća istu formu.
2. **Ishod**: callback banke, povratak kupca, upit Core-a i reconciler samo pokreću proveru `GET /bank/api/transactions`. Status se upisuje atomskim UPDATE-om (`INITIATED`/`PENDING` → završni), pa ga od istovremenih poziva upiše samo jedan, i samo on javlja Core-u. Odgovor banke mora da se poklopi po PAYMENT_ID-u, iznosu i valuti.
3. **Javljanje Core-u**: `POST {core}/api/internal/transactions/{id}/status`, u pozadini, 3 pokušaja (1 s, 2 s). 2xx, 409 i 404 su definitivni (`core_notify_result`). Na povratku kupca jedan pokušaj ide sinhrono, pre preusmerenja.
4. **Reconciler** (`card.reconciler.*`, na 30 s): plaćanja bez ishoda posle isteka forme + 2 min, init-i bez odgovora banke posle 17 min (ako ih banka ne zna, idu u `ERROR`), i statusi koje Core nije potvrdio posle 1 min. Za više instanci (KO) treba ShedLock.

Statusi: `INITIATED`, `PENDING`, `SUCCESS` (banka `RESERVED`), `FAILED` (`DECLINED`), `ERROR`, `EXPIRED`.

## Testovi

- **H2** + **WireMock** (banka i Core, po jedan server za ceo JVM u `support/WireMockServers`): init, callback, povratak, upit statusa, javljanje Core-u, reconciler. Javljanje ide sinhrono (`TestAsyncConfig`), reconciler se zove ručno.
- **PostgreSQL preko Testcontainers-a**: sekvenca i jedinstveni ključevi, paralelni init sa istim `pspTransactionId`, paralelni callback-ovi i trka callback-a i povratka kupca (Core dobija isti status).

## Ručna provera sa bankom

Banka (`acquirer-bank`, dev profil), plugin (dev profil, `CARD_CORE_URL=http://localhost:8090`) i WireMock standalone na 8090 kao Core:

```bash
curl -X POST localhost:8090/__admin/mappings -d '{"request":{"method":"POST","urlPathPattern":"/api/internal/transactions/.+/status"},"response":{"status":200}}'
curl -X POST localhost:8083/card/api/payments -H 'X-Internal-Token: dev-only-internal-token-0123456789abcdef' \
     -H 'Content-Type: application/json' \
     -d '{"pspTransactionId":"<uuid>","pspMerchantId":"MRC-test","amount":250.00,"currency":"RSD","config":{"acquirerMerchantId":"BANK-MRC-PARKING-01"}}'
# platiti na paymentUrl (forma na :4201) ili POST /bank/pay/{paymentId}; zatim:
curl localhost:8090/__admin/requests                      # Core je dobio status
curl -i "localhost:8083/card/return?paymentId=<paymentId>"  # 302 na Core
```

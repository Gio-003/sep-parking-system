# card-plugin

PSP plugin za plaćanje karticom (Spring Boot, baza `card_plugin_db`). Prima init od PSP Core-a, traži formu od acquirer banke, prati ishod plaćanja i javlja ga Core-u. PAN i CVV nikad ne vidi: kartica postoji samo u banci. Sluša na **8083** (HTTP, Core i browser) i **9083** (mTLS, callback banke); vidi [mTLS sa bankom](#mtls-sa-bankom).

Ugovor sa PSP Core-om je u [docs/card-plugin-api.md](../docs/card-plugin-api.md). API banke, sertifikati i trust store su u [acquirer-bank/README.md](../acquirer-bank/README.md#tls-i-mtls).

## Pokretanje

Potrebna je PostgreSQL baza `card_plugin_db` na `localhost:5432` (šemu pravi Hibernate, sekvencu za STAN `schema.sql`) i sertifikati iz `scripts/mtls/generate-certs.sh`.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # dev: lokalna lozinka baze i interni token
./mvnw test                                             # H2 + Testcontainers Postgres (bez Dockera se preskače)
```

Tajne se čitaju iz `card-plugin/.env`, koji se ne commituje (šablon [.env.example](.env.example)). Aplikaciju pokretati iz `card-plugin/`. Prave env varijable imaju prednost.

| Varijabla | Značenje |
| --- | --- |
| `CARD_DB_PASSWORD` | lozinka za bazu (`CARD_DB_URL` i `CARD_DB_USERNAME` su opcioni) |
| `PSP_INTERNAL_TOKEN` | zajednička tajna za `X-Internal-Token` sa Core-om, najmanje 32 karaktera |
| `CARD_BANK_URL` | adresa banke, njen mTLS port (podrazumevano `https://localhost:9082`) |
| `CARD_CORE_URL` | adresa Core-a za pozive server-server (podrazumevano `https://localhost:8443`) |
| `CARD_CORE_PUBLIC_URL` | adresa Core-a kako je vidi browser kupca (podrazumevano `https://localhost:8443`) |
| `CARD_TLS_KEYSTORE`, `CARD_TLS_KEYSTORE_PASSWORD` | PKCS12 sa ključem i sertifikatom plugina (iz `certs/passwords.env`) |
| `CARD_TLS_TRUSTSTORE`, `CARD_TLS_TRUSTSTORE_PASSWORD` | PKCS12 sa internim CA-om (iz `certs/passwords.env`) |

## Putanje

| Putanja | Port | Ko zove | Zaštita |
| --- | --- | --- | --- |
| `POST /card/api/payments` | 8083 | PSP Core: init | `X-Internal-Token` |
| `GET /card/api/payments/{pspTransactionId}` | 8083 | PSP Core: status | `X-Internal-Token` |
| `POST /card/api/payments/{pspTransactionId}/refund` | 8083 | PSP Core: refundacija | `X-Internal-Token` |
| `GET /card/return?paymentId=` | 8083 | browser kupca | nema; status iz URL-a se ignoriše |
| `POST /card/callbacks/bank` | 9083 | banka: callback | mTLS, CN `acquirer-bank`; status se i dalje potvrđuje upitom banci |

## mTLS sa bankom

- **Dolazno (9083):** HTTPS sa obaveznim klijentskim sertifikatom (`client-auth=need`), samo `/card/callbacks/**`. TLS traži sertifikat po portu, ne po putanji, pa je callback na zasebnom portu; 8083 ostaje za Core i browser. `PortRoutingFilter` vraća 404 za putanju na pogrešnom portu, a `ClientCertificateFilter` vraća 403 ako CN nije u `card.mtls.allowed-clients` (`acquirer-bank`) ili ako je ime u sertifikatu van `nameConstraints` CA-a.
- **Odlazno (ka banci, 9082):** plugin šalje svoj sertifikat (`CN=card-plugin`). Sertifikat banke mora biti od internog CA-a, za ime hosta i u `nameConstraints` (`ConstrainedTrustManager`). JDK ograničenja root CA-a sam ne proverava, pa to radi `CaNameConstraints` (BouncyCastle).
- Sa `card.mtls.enabled=true` (podrazumevano) aplikacija ne startuje bez SSL bundle-a `plugin`, ni sa `card.bank.base-url` koji nije `https://`.

## Kako radi

1. **Init**: upiše red sa novim STAN-om (sekvenca `card_stan_seq`, 6 cifara) i `pspTimestamp`-om, commituje ga, pa zove `POST /bank/api/payment-requests`. Ponovljen init sa istim `pspTransactionId` šalje banci isti STAN i `pspTimestamp`, pa banka vraća istu formu.
2. **Ishod**: callback banke, povratak kupca, upit Core-a i reconciler samo pokreću proveru `GET /bank/api/transactions`. Status se upisuje atomskim UPDATE-om (`INITIATED`/`PENDING` → završni), pa ga od istovremenih poziva upiše samo jedan, i samo on javlja Core-u. Odgovor banke mora da se poklopi po PAYMENT_ID-u, iznosu i valuti.
3. **Javljanje Core-u**: `POST {core}/api/internal/transactions/{id}/status`, u pozadini, 3 pokušaja (1 s, 2 s). 2xx, 409 i 404 su definitivni (`core_notify_result`). Na povratku kupca jedan pokušaj ide sinhrono, pre preusmerenja.
4. **Reconciler** (`card.reconciler.*`, na 30 s): plaćanja bez ishoda posle isteka forme + 2 min, init-i bez odgovora banke posle 17 min (ako ih banka ne zna, idu u `ERROR`), refundacije u `REFUND_PENDING`, i statusi koje Core nije potvrdio posle 1 min. Za više instanci (KO) treba ShedLock.

5. **Refundacija**: `POST /card/api/payments/{id}/refund` samo za `SUCCESS`. Plugin zove `POST /bank/api/refunds` na 9082. Banka potvrdi → `200 REFUNDED` i javljanje Core-u. Banka nedostupna → `202 REFUND_PENDING`; reconciler ponavlja i kasnije javlja `REFUNDED`. `SUCCESS` se ne pita periodično (banka ne može sama da refundira); `REFUND_PENDING` se i dalje proverava. Bankin `REFUNDED` se mapira eksplicitno i ne sme da se vrati u `SUCCESS` ni u `ERROR`.

Statusi: `INITIATED`, `PENDING`, `SUCCESS` (banka `RESERVED`), `FAILED` (`DECLINED`), `ERROR`, `EXPIRED`, `REFUND_PENDING`, `REFUNDED` (banka `REFUNDED`).

## Testovi

- **H2** + **WireMock** (banka i Core, po jedan server za ceo JVM u `support/WireMockServers`): init, callback, povratak, upit statusa, javljanje Core-u, reconciler. Javljanje ide sinhrono (`TestAsyncConfig`), reconciler se zove ručno.
- **PostgreSQL preko Testcontainers-a**: sekvenca i jedinstveni ključevi, paralelni init sa istim `pspTransactionId`, paralelni callback-ovi i trka callback-a i povratka kupca (Core dobija isti status).
- **mTLS** (sertifikati iz `TestPki`, u memoriji): `PluginMtlsTest` podiže pravi Tomcat sa oba porta. Callback prolazi samo sa sertifikatom banke, a odbijaju se poziv bez sertifikata, sertifikat drugog CA-a, sertifikat našeg CA-a za ime van `nameConstraints`, nedozvoljen CN i putanje na pogrešnom portu. `BankClientMtlsTest` (WireMock sa HTTPS-om i obaveznim klijentskim sertifikatom) pokriva odlazne pozive banci.

## Ručna provera sa bankom

Banka (`acquirer-bank`, dev profil), plugin (dev profil, `CARD_CORE_URL=http://localhost:8090`) i WireMock standalone na 8090 kao Core. Oba modula u `.env` imaju TLS promenljive iz `certs/passwords.env`. Banka i plugin međusobno razgovaraju preko 9082 i 9083; Core i forma kao i ranije:

```bash
curl -X POST localhost:8090/__admin/mappings -d '{"request":{"method":"POST","urlPathPattern":"/api/internal/transactions/.+/status"},"response":{"status":200}}'
curl -X POST localhost:8083/card/api/payments -H 'X-Internal-Token: dev-only-internal-token-0123456789abcdef' \
     -H 'Content-Type: application/json' \
     -d '{"pspTransactionId":"<uuid>","pspMerchantId":"MRC-test","amount":250.00,"currency":"RSD","config":{"acquirerMerchantId":"BANK-MRC-PARKING-01"}}'
# platiti na paymentUrl (forma na :4201) ili POST https://localhost:8082/bank/pay/{paymentId}
# (curl iz Git Bash-a: --ssl-no-revoke --cacert ../certs/ca.crt); zatim:
curl localhost:8090/__admin/requests                      # Core je dobio status
curl -i "localhost:8083/card/return?paymentId=<paymentId>"  # 302 na Core
```

# Plaćanje IPS QR kodom (student 3, KT1)

Po specifikaciji ("Plaćanje QR kodom"), tok je isti kao za karticu, a razlikuje se samo korak 4: umesto forme za karticu kupac vidi IPS QR kod i plaća ga skeniranjem u mobilnoj aplikaciji banke, sa računa sa kog je prijavljen.

## Komponente

| Modul | Port | Uloga |
| --- | --- | --- |
| `qr-plugin` | 8084 | PSP plugin (isti ugovor sa Core-om kao `card-plugin`): QR zahtev u banci, provera statusa, javljanje Core-u |
| `acquirer-bank` | 8082 / 9082 | QR zahtev (iznos u RSD po kursu NBS, IPS sadržaj), stranica sa QR kodom, API mobilne aplikacije, rezervacija sa računa klijenta |
| `bank-payment-form` | 4201 | stranica sa QR kodom, `/qr/:paymentId` |
| `bank-mobile` | 4204 | mobilna aplikacija banke kupca: prijava, skeniranje, plaćanje |
| `psp-backend` | 8443 | nudi QR u checkout-u kad je plugin podešen i klijent pretplaćen (isto kao CARD) |

## Tok

```
parking ──init──▶ PSP ──▶ checkout (4202): kupac bira "Plaćanje QR kodom (IPS)"
PSP ──POST /qr/api/payments──▶ qr-plugin ──POST /bank/api/qr-payment-requests (mTLS)──▶ banka
       banka: iznos u RSD (srednji kurs NBS), poziv na broj (model 97) → PAYMENT_URL
kupac ──▶ stranica banke sa QR kodom (4201/qr/{paymentId}), osvežava status svake 2 s
telefon (bank-mobile) ──prijava──▶ banka; skenira QR ──/qr/preview──▶ banka proveri IPS i nalog
                      ──"Plati" /qr/pay──▶ banka rezerviše iznos sa računa prijavljenog klijenta
qr-plugin ──svakih 5 s GET /bank/api/transactions──▶ banka: RESERVED
qr-plugin ──status (method QR, GLOBAL_TRANSACTION_ID)──▶ PSP ──webhook──▶ parking: sesija ACTIVE
stranica sa QR kodom vidi ishod ──▶ qr-plugin /qr/return ──▶ PSP ──▶ parking /placanje/uspeh
```

## Šta specifikacija traži i kako je urađeno

| Zahtev | Kako |
| --- | --- |
| QR sadrži valutu i iznos, račun primaoca, naziv primaoca itd. | `K:PR\|V:01\|C:1\|R:<račun>\|N:<primalac>\|I:RSD<iznos>\|SF:221\|S:Plaćanje porudžbine\|RO:97…` (`IpsQr`) |
| Generator i validator po uzoru na IPS NBS | `IpsQr.toPayload()` i `IpsQr.parse()`: redosled oznaka, račun (18 cifara, MOD 97), iznos samo RSD sa zarezom, šifra plaćanja, svrha do 35 znakova, poziv na broj model 97. Generisani kod prolazi NBS validator (`https://nbs.rs/QRcode/api/qr/v1/validate` → `OK`) |
| Validan za IPS skeniraj i plati iz bilo koje mBanking aplikacije | `K:PR` (nalog za prenos) i ispravan račun; potvrđeno NBS validatorom |
| Konverzija u RSD po kursu banke / API u realnom vremenu | `NbsExchangeRateProvider`: srednji kurs NBS (keš 1 h), rezerva je tabela iz konfiguracije. Iznos u RSD se fiksira pri kreiranju zahteva, pa je isti na stranici, u QR kodu i u mobilnoj aplikaciji |
| PSP proverava konačan status QR transakcije | banka ne šalje callback; `qr-plugin` na svakih 5 s pita banku za plaćanja koja čekaju uplatu i javlja ishod Core-u. Isto i pri povratku kupca i na upit Core-a |
| Sesija se aktivira tek posle potvrde uplate | isto kao za karticu: webhook PSP-a parkingu |
| Mobilna aplikacija, prijava različitih klijenata, plaćanje sa računa ulogovanog | `bank-mobile` + `/bank/mobile/**`: BCrypt lozinke, JWT, račun se uzima iz tokena, nikad iz zahteva |

Isto kao kod kartice:
- jedan QR = jedna transakcija, sa rokom od 15 min i jednim pokušajem (atomski `claimAttempt`);
- iznos se ne može menjati;
- rezervacija je atomski UPDATE (konkurentna plaćanja sa istog računa).

Izmenjen QR kod (drugi iznos ili račun) ili kod koji nije vezan za zahtev u banci se odbija.

## Pokretanje (uz postojeći tok za karticu)

1. **Sertifikati**: `scripts/mtls/generate-certs.sh` (pravi i sertifikat `qr-plugin`-a; vidi [docker/README.md](../docker/README.md#https-u-celom-sistemu)).
2. **Korenski `.env`**: `QR_DB_PASSWORD`, `QR_INTERNAL_TOKEN` (`openssl rand -hex 24`) i `QR_TLS_KEYSTORE_PASSWORD` / `QR_TLS_TRUSTSTORE_PASSWORD` iz `certs/passwords.env`.
3. **`psp-backend/.env`**: `PSP_QR_PLUGIN_TOKEN` = ista vrednost kao `QR_INTERNAL_TOKEN`. Zatim restart `psp-backend`-a (u logu: `Plugin za QR: https://localhost:8084/qr`).
4. **Baza i servisi**:
   ```bash
   docker compose up -d postgres
   docker compose exec postgres sh /docker-entrypoint-initdb.d/15-qr-plugin.sh   # samo za postojeći volume
   docker compose --profile qr up -d --build --wait acquirer-bank bank-payment-form qr-plugin bank-mobile
   ```
5. **PSP**:
   - Klijent u dashboard-u (klijentski portal) se pretplati na "Plaćanje QR kodom (IPS)" i aktivira ga.
   - Super admin unese bankin MERCHANT_ID za QR, isto kao za karticu:
     ```
     PUT /api/admin/clients/{merchantId}/payment-methods/QR/config   {"acquirerMerchantId":"BANK-MRC-PARKING-01"}
     ```

## Ručni test

Test klijenti banke: `petar` (100.000 RSD), `jelena` (50.000 RSD) i `marko` (100 RSD). Lozinka je `Banka123` (profil `dev` banke).

| # | Koraci | Očekivano |
| --- | --- | --- |
| a | Parking → Plati → na checkout-u "Plaćanje QR kodom (IPS)" | stranica banke sa QR kodom, iznos u RSD (za EUR zonu i kurs), odbrojavanje |
| b | Na https://localhost:4204 prijava kao `petar` → Skeniraj i plati → kamera (ili "Zalepi sadržaj QR koda" iz "Podaci za plaćanje" na stranici banke) → Plati | "Plaćanje je uspešno". Stranica sa QR kodom za 2–3 s pokaže uspeh i vrati kupca u parking aplikaciju, gde je sesija aktivna |
| c | Isti QR kod ponovo (drugi telefon ili `jelena`) | "Plaćanje je već pokušano" |
| d | `marko` plaća 250 RSD | "Plaćanje je odbijeno: nema dovoljno sredstava". Webhook FAILED, nema sesije |
| e | U zalepljenom kodu promeni iznos (`I:RSD…`) | "Podaci u QR kodu se ne poklapaju sa nalogom za plaćanje" |
| f | Ne plaćaj 15 min | stranica: "Rok za plaćanje je istekao"; webhook EXPIRED |
| g | Kupac zatvori stranicu sa QR kodom pre plaćanja, pa klijent plati telefonom | sesija se ipak aktivira: qr-plugin sam sazna uplatu (provera na 5 s) |
| h | Sadržaj QR koda (stranica banke → "Podaci za plaćanje") pošalji NBS validatoru: `curl -X POST https://nbs.rs/QRcode/api/qr/v1/validate -H 'Content-Type: text/plain; charset=utf-8' --data-binary '<sadržaj>'` | `{"s":{"code":0,"desc":"OK."}, …}` |

### Telefon (iPhone/Android)

Mobilna aplikacija je web aplikacija, koja se dodaje na početni ekran ("Dodaj na početni ekran"). Kamera u browser-u radi samo preko HTTPS-a, a telefon pristupa laptopu preko IP adrese. Zato telefon ide preko HTTPS ulaza `mobile-lan` (profil `mobile-lan`, nginx na portu 4443):
- servira aplikaciju i prosleđuje `/bank/mobile/**` banci;
- telefon vidi samo jednu adresu.

Sertifikat izdaje poseban razvojni CA (`SEP Mobile Dev CA`), ograničen na privatne IP adrese, pa ne može da potpiše sertifikat ni za jedan javni sajt.

1. Laptop i telefon su na istoj Wi-Fi mreži.
2. Sertifikat za IP laptopa (CA se pravi samo prvi put; posle promene IP-a samo se ponovi komanda):
   ```bash
   scripts/mobile/lan-https.sh                 # ili: scripts/mobile/lan-https.sh 192.168.x.y
   docker compose --profile qr --profile mobile-lan up -d --wait
   ```
3. CA na telefon (jednom):
   - **iPhone:**
     1. AirDrop `certs/mobile/ca.crt` na telefon.
     2. Podešavanja → "Preuzet profil" → Instaliraj.
     3. Podešavanja → Opšte → O uređaju → Podešavanja poverenja za sertifikate → uključi "SEP Mobile Dev CA".
   - **Android:** Podešavanja → Bezbednost → Instaliraj sertifikat → CA sertifikat.
4. Na telefonu otvori `https://<IP laptopa>:4443` (skripta ga ispiše), prijava `petar` / `Banka123`. Zatim Deli → "Dodaj na početni ekran".
5. Na laptopu pokreni plaćanje (parking → QR), pa telefonom: Skeniraj i plati → Uključi kameru → usmeri na QR kod na ekranu laptopa.

Ako se stranica na telefonu ne otvara, proveri da macOS firewall ne blokira Docker (Podešavanja sistema → Mreža → Firewall).

## Automatski testovi

| Modul | Testovi za QR |
| --- | --- |
| `acquirer-bank` | `IpsQrTest` (format, model 97, validator), `QrPaymentApiTest` (zahtev plugina, stranica, mobilna prijava, provera, plaćanje, drugi pokušaj, nedovoljno sredstava, izmenjen ili tuđ kod, istek, QR nije forma za karticu), `NbsExchangeRateProviderTest` (kurs sa API-ja, keš, rezerva) |
| `qr-plugin` | `QrPaymentFlowTest`, `BankClientMtlsTest`, `InternalTokenRoutingTest` |
| `bank-payment-form` | `QrPaymentPage` (QR, iznos u RSD, povratak posle uplate i isteka) |
| `bank-mobile` | `PayPage` (provera koda, potvrda, plaćanje, greška banke) |

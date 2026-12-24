# bank-mobile

Mobilna aplikacija banke kupca (Angular 20, port **4204**): klijent banke se prijavi, skenira IPS QR kod i plati sa svog računa (spec: "Treba napraviti mobilnu aplikaciju banke kupca koja će da vrši skeniranje"). API je `acquirer-bank` (`/bank/mobile/**`). Ceo tok: [docs/qr-placanje.md](../docs/qr-placanje.md).

```bash
npm ci
npx ng serve                                              # https://localhost:4204
npx ng test --watch=false --browsers=ChromeHeadless
```

Adresa banke je u `public/config.json` (`{"bankApiUrl": "https://localhost:8082"}`). U Docker-u je piše `docker/05-config-json.sh` iz `API_URL`. Banka mora da dozvoli origin aplikacije (`bank.mobile.origins`, podrazumevano `https://localhost:4204`).

Test klijenti (banka, profil `dev`): `petar`, `jelena` i `marko`, lozinka `Banka123`. Marko ima 100 RSD, za test odbijanja.

## Ekrani

| Ruta | Sadržaj |
| --- | --- |
| `/prijava` | prijava klijenta banke |
| `/` | račun: broj, raspoloživo i rezervisano stanje; "Skeniraj i plati" |
| `/plati` | QR kod (kamera, fotografija ili zalepljen tekst) → banka ga proveri → primalac, iznos u RSD, svrha, poziv na broj, sa kog računa → "Plati" → ishod |

## Pravila

- **Provera koda:** kod proverava banka, ne aplikacija (IPS format, račun primaoca, iznos, rok). Iznos se ne unosi i ne može se menjati: plaća se tačno nalog iz QR koda.
- **Račun:** plaća se uvek sa računa prijavljenog klijenta (banka ga uzima iz tokena).
- **Dupli klik:** posle prvog klika dugme "Plati" je zaključano, a banka ionako dozvoljava jedan pokušaj po QR kodu.
- **Prijava:** token (30 min) je u `sessionStorage`, kao u mBanking aplikacijama, pa se briše zatvaranjem.
- **Telefon:** preko HTTPS ulaza `mobile-lan` (`scripts/mobile/lan-https.sh`, port 4443; uputstvo u [docs/qr-placanje.md](../docs/qr-placanje.md#telefon-iphoneandroid)). Aplikacija se u Safariju/Chrome-u dodaje na početni ekran (`manifest.webmanifest`, "Dodaj na početni ekran") i pokreće preko celog ekrana. Kamera u browser-u radi samo preko HTTPS-a (ili `localhost`). Ako nije dostupna, "Fotografiši QR kod" otvara kameru telefona kroz izbor fajla.

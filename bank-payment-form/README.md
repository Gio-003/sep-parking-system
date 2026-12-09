# bank-payment-form

Forma za plaćanje karticom koju servira acquirer banka (Angular 20, port **4201**). Kupac dolazi na `PAYMENT_URL` = `https://localhost:4201/pay/{paymentId}`.

## Pokretanje

```bash
npm install
npm start                                         # ng serve na :4201
npm test                                          # Karma/Jasmine
npx ng test --watch=false --browsers=ChromeHeadless
```

Potreban je pokrenut `acquirer-bank` na `https://localhost:8082`. Adresa se čita pri startu iz `config.json` (`public/config.json`, `{"bankApiUrl": "…"}`), pa isti build radi sa bilo kojom adresom banke. Bez ispravnog `config.json` (samo `http(s)`, bez query-ja i kredencijala) forma prikazuje "Banka trenutno nije dostupna" i ne šalje zahteve. CORS u banci dozvoljava origin `https://localhost:4201`.

Sertifikat banke potpisuje interni CA, pa browser mora da mu veruje. Inače zahtevi ka 8082 tiho padaju i forma prikazuje grešku. CA se dodaje u trust store (i kasnije uklanja) kako je opisano u [acquirer-bank/README.md](../acquirer-bank/README.md#ca-u-windows-trust-store-u-za-formu-u-browseru). Posle dodavanja restartuj browser.

**Ručni test:** napravi zahtev za plaćanje i otvori `paymentUrl` iz odgovora. Najlakše je preko card-plugin-a (`POST /card/api/payments`, vidi [card-plugin/README.md](../card-plugin/README.md#ručna-provera-sa-bankom)), jer `/bank/api/**` traži klijentski sertifikat (mTLS port 9082).

## Ponašanje

- `GET /bank/pay/{id}`: iznos i prodavac se prikazuju kao tekst, uz preostalo vreme do `expiresAt`. Kad rok istekne, forma prelazi na "Rok za plaćanje je istekao" bez slanja zahteva.
- `404` i `410` prikazuju poruku banke bez forme. Uz `410` ide i link "Povratak na prodavca", ako banka pošalje bezbedan `redirectUrl`.
- Validacija je ista kao u banci:
  - Luhn: 13–19 cifara
  - podržani BIN: Visa, Mastercard ili DinaCard, inače greška "Kartica nije podržana"
  - datum `MM/YY`: kartica važi do kraja meseca
  - CVV: 3 cifre
  - ime: `[\p{L} '-]{2,50}`
- Logo-i Visa, Mastercard i DinaCard: prepoznata kartica se ističe po BIN-u dok se kuca.
- Dugme se zaključava posle prvog klika. Posle odgovora banke poruka ostaje 3 s sa odbrojavanjem, pa sledi preusmerenje na `redirectUrl`. Link "Nastavi odmah" je vidljiv sve vreme. Preusmerava se samo na `http(s)` adresu.
- `400` iz banke prikazuje greške polja i otključava dugme, jer pokušaj nije potrošen. Greška mreže ili `5xx` posle slanja ne nudi ponovni pokušaj, jer je pokušaj možda potrošen.

**Status u `redirectUrl` je samo za prikaz.** PSP veruje isključivo callback-u banke ili upitu za status.

## PCI DSS

- PAN i CVV postoje samo u kontrolama forme i u telu `POST` zahteva. Nikad ne idu u `localStorage`/`sessionStorage`, URL ni `console`. Za to postoji i test.
- Forma nema `action`, pa podaci ne mogu da završe u query string-u.
- Posle odgovora banke ili isteka roka PAN i CVV se brišu iz forme.
- Polja koriste `autocomplete="cc-number | cc-exp | cc-csc | cc-name"`. CVV je `type="password"`.

## Logo-i

`public/assets/cards/{visa,mastercard,dinacard}.svg`. **Ovo su verne reprodukcije, ne zvanični fajlovi:** Mastercard je geometrijski tačan, a Visa i DinaCard su približni znakovi. Pre predaje ih zameni zvaničnim acceptance-mark SVG-ovima (Visa Brand Center, Mastercard Brand Center, DinaCard/NBS), pod istim imenima. Kod ne treba menjati.

## Docker

```bash
docker build -t bank-payment-form bank-payment-form                                    # iz korena repoa
docker run --rm -p 4201:8080 -e API_URL=https://localhost:8082 bank-payment-form
```

- Build ide kroz `node:22-alpine`, a statika se servira iz `nginxinc/nginx-unprivileged` (korisnik `nginx`, uid 101, port 8080 u kontejneru).
- `API_URL` (podrazumevano `https://localhost:8082`) se pri startu upisuje u `config.json` (`docker/05-config-json.sh`) i u CSP `connect-src` (`docker/default.conf.template`). Dozvoljen je samo `http(s)` origin, bez putanje i posebnih znakova; inače kontejner ne startuje.
- nginx šalje zaglavlja CSP (`script-src 'self'`, `form-action 'none'`, `frame-ancestors 'none'`), `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy: no-referrer` i `Permissions-Policy`. `index.html` i `config.json` se ne keširaju, a heširani JS i CSS se keširaju godinu dana.
- Production build ne ubacuje kritični CSS inline (`inlineCritical: false`), jer bi njegov `onload` handler blokirao CSP.

## Stranica sa IPS QR kodom (`/qr/:paymentId`)

Za plaćanje QR kodom banka umesto forme prikazuje QR kod (`src/app/qr`). Kupac ga skenira mobilnom aplikacijom banke ([bank-mobile](../bank-mobile)). Stranica ne plaća ništa: na svake 2 s čita stanje sa `GET /bank/qr/{paymentId}`, a kad plaćanje ima ishod, posle 3 s vraća kupca na qr-plugin (pa na PSP i prodavca). Iznos je u RSD, uz originalni iznos i kurs banke kad je plaćanje u drugoj valuti.

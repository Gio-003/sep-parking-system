# bank-payment-form

Forma za plaćanje karticom koju servira acquirer banka (Angular 20, port **4201**). Kupac dolazi na `PAYMENT_URL` = `http://localhost:4201/pay/{paymentId}`.

## Pokretanje

```bash
npm install
npm start                                         # ng serve na :4201
npm test                                          # Karma/Jasmine
npx ng test --watch=false --browsers=ChromeHeadless
```

Potreban je pokrenut `acquirer-bank` na `http://localhost:8082` (adresa je u `src/environments/environment.ts`). CORS u banci dozvoljava origin `http://localhost:4201`.

**Ručni test:** napravi zahtev (`POST /bank/api/payment-requests`, vidi `acquirer-bank/README.md`) i otvori `paymentUrl` iz odgovora.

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

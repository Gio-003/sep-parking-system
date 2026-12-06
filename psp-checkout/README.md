# psp-checkout

Stranica PSP-a na kojoj kupac bira način plaćanja (Angular 20, port **4202**). Prodavac dobija `paymentPageUrl` = `http://localhost:4202/checkout/{pspTransactionId}` iz `POST /api/v1/transactions` i na njega šalje kupca.

## Pokretanje

```bash
npm install
npm start                                         # ng serve na :4202
npm test                                          # Karma/Jasmine
npx ng test --watch=false --browsers=ChromeHeadless
```

Potreban je pokrenut `psp-backend` na `http://localhost:8080`. Adresa se čita pri startu iz `config.json` (`public/config.json`, `{"pspApiUrl": "…"}`), pa isti build radi sa bilo kojom adresom PSP-a. Bez ispravnog `config.json` stranica prikazuje "Servis za plaćanje trenutno nije dostupan" i ne šalje zahteve. CORS za `/checkout/api/**` dozvoljava origin izveden iz `psp.transactions.checkout-url`.

## Ponašanje

- `GET /checkout/api/{id}`: prodavac i iznos se prikazuju kao tekst (`1.464,38 RSD`), uz dugme za svaku ponuđenu metodu i preostalo vreme do `expiresAt`. Kad rok istekne, stranica prelazi na "Rok za plaćanje je istekao" bez slanja zahteva.
- Klik na metodu šalje `POST /checkout/api/{id}/methods/{code}` i zaključava sva dugmad. Posle uspeha kupac odmah ide na `paymentUrl`, i to samo ako je `http(s)`; inače se prikazuje "Plaćanje ovim načinom trenutno nije moguće".
- Greške izbora:
  - `409` (druga metoda već izabrana, plaćanje završeno) i `502` (servis odbio plaćanje): poruka PSP-a i povratak na prodavca, bez ponovnog izbora.
  - `410`: "Rok za plaćanje je istekao".
  - `503`, ostale `5xx` i greška mreže: poruka, dugmad se otključavaju jer je PSP poništio izbor. Ako je rok u međuvremenu istekao, prikazuje se poruka o isteku.
  - `400`: metoda više nije ponuđena; može se izabrati druga.
- `REDIRECTED` (kupac se vratio dugmetom Nazad): "Plaćanje je u toku" sa linkom "Nastavi plaćanje", bez automatskog preusmerenja.
- Završni status (`SUCCESS`, `FAILED`, `ERROR`, `EXPIRED`): poruka i link "Povratak na prodavca".
- Povratak na prodavca uvek ide preko `GET {psp}/checkout/{id}/return`: PSP bira success/failed/error URL prodavca prema statusu, pa ih stranica ne zna.
- Ništa se ne čuva u `localStorage`, `sessionStorage` ni kolačićima (za to postoji test).

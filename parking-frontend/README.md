# parking-frontend

Angular 20 aplikacija parking sistema (port **4203**). API je [parking-backend](../parking-backend) (8085). Struktura i podešavanja su kao u `psp-checkout`-u: standalone komponente, signali, adresa API-ja iz `config.json` pri startu, nginx sa CSP-om u Docker-u.

```bash
npm ci
npx ng serve                                              # https://localhost:4203
npx ng test --watch=false --browsers=ChromeHeadless       # 29 testova
```

Adresa API-ja je u `public/config.json` (`{"parkingApiUrl": "https://localhost:8085"}`). U Docker-u je piše `docker/05-config-json.sh` iz `API_URL`.

## Stranice

| Ruta | Prijava | Sadržaj |
| --- | --- | --- |
| `/prijava`, `/registracija` | ne | nalog |
| `/zone` | ne | zone sa cenovnikom, vremenom naplate, trajanjem i pravilima produženja |
| `/vozila` | da | vozila (registarske oznake) |
| `/profil` | da | `notifyBeforeMinutes` (1–60): koliko minuta pre kraja stiže mejl |
| `/parkiranje?zona=<id>` | da | zona, vozilo, trajanje sa cenom sa servera, pa "Plati" → PSP |
| `/sesije` | da | aktivne sesije sa odbrojavanjem |
| `/sesije/:id` | da | detalji parkiranja: uplata (način plaćanja, PSP transakcija, `globalTransactionId`), trag promena, "Proveri plaćanje kod PSP-a" |
| `/istorija` | da | parkiranja i plaćanja |
| `/placanje/uspeh`, `/placanje/neuspeh`, `/placanje/greska` | da | `successUrl`, `failedUrl`, `errorUrl` u PSP-u |

## Pravila

- **Cena:** prikazuju se samo trajanja i cene koje vrati server (`/api/zones/{id}/quote`), i to kao tekst. Ponuda se osvežava svakog minuta. Pri plaćanju se šalje izabrana cena kao `expectedAmount`: server iznos računa sam, a ako se cena promenila (`409`), ponuda se osvežava i korisnik potvrđuje ponovo.
- **Dupli klik:** posle prvog klika dugme je zaključano, a server za isti zahtev vraća istu porudžbinu.
- **Preusmerenje:** samo na `http(s)` adresu (`safeRedirectUrl`).
- **Stranica rezultata:** status se čita iz backend-a, nikad iz adrese, jer kupac adresu može da izmeni. Dok ishod nije poznat, prikazuje "Plaćanje se obrađuje" i proverava svake 2 s, najviše 3 min. Backend posle 1 min sam pita PSP.
- **Prijava:**
  - Token je u `localStorage`: važi u svim tabovima i posle zatvaranja browser-a, dok ne istekne (60 min) ili do odjave. Tako kupac ostaje prijavljen kad se sa PSP-a i banke vrati na stranicu rezultata.
  - `Authorization` ide samo na adresu parking API-ja.
  - Na `401` sledi odjava i prijava, sa povratkom na istu stranicu (samo na unutrašnju putanju).
- **Preostalo vreme:** odbrojava se od `remainingSeconds` sa servera, pa netačan sat u browser-u ne menja rok.

# acquirer-bank

Simulirana Acquirer banka (Spring Boot, port 8082, baza `bank_db`). Vodi račune kupaca i prodavca, izdaje PAYMENT_URL, validira karticu i rezerviše sredstva.

## Pokretanje

Potrebna je PostgreSQL baza `bank_db` na `localhost:5432`.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # dev: lokalni ključevi i lozinka baze, CVV-ovi u logu
./mvnw test                                             # testovi rade nad H2, baza nije potrebna
```

Tajne se čitaju iz `acquirer-bank/.env`, koji se ne commituje. Šablon je [.env.example](.env.example): kopiraj ga u `.env` i popuni. Ključeve generiši sa `openssl rand -base64 48`. Spring učitava `.env` preko `spring.config.import`, relativno u odnosu na radni direktorijum, pa aplikaciju pokreći iz `acquirer-bank/`. Prave env varijable imaju prednost nad `.env`. Bez `.env` i bez `dev` profila aplikacija neće startovati.

| Varijabla | Značenje |
| --- | --- |
| `BANK_DB_PASSWORD` | lozinka za bazu (`BANK_DB_URL` i `BANK_DB_USERNAME` su opcioni) |
| `BANK_PAN_HMAC_KEY` | ključ za HMAC PAN-a, najmanje 32 karaktera |
| `BANK_CVK` | ključ iz kog se računa CVV, najmanje 32 karaktera, različit od `BANK_PAN_HMAC_KEY` |

## Test podaci (seed)

Seed se pokreće samo nad praznom bazom. Svi računi su u RSD. Brojevi kartica su javni test brojevi.

| Vlasnik | Kartica | Važi do | Stanje |
| --- | --- | --- | --- |
| Parking servis d.o.o. (prodavac, `MERCHANT_ID` = `BANK-MRC-PARKING-01`) | — | — | 0 |
| Petar Petrović | Visa `4111 1111 1111 1111` | 12/29 | 100.000 |
| Petar Petrović | DinaCard `9891 0000 0000 0003` | 06/30 | 100.000 (isti račun) |
| Jelena Jovanović | Mastercard `5555 5555 5555 4444` | 12/29 | 50.000 |
| Marko Marković | Visa `4012 8888 8888 1881` | 12/29 | 100 (za test nedovoljnih sredstava) |

CVV se ne čuva. Izračunava se iz PAN-a i datuma isteka pomoću ključa `BANK_CVK`, pa zavisi od ključa. U dev profilu ga seed ispisuje u log pri prvom pokretanju.

**Promena ključeva:** kartice u bazi su upisane sa HMAC-om starog ključa. Ako promeniš `BANK_PAN_HMAC_KEY` ili `BANK_CVK`, isprazni tabele u `bank_db` (`TRUNCATE bank_transaction, payment_request, card, account RESTART IDENTITY CASCADE`) da bi seed ponovo upisao kartice sa novim ključevima.

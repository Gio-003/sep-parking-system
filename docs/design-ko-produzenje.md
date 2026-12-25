# SEP KO – Produženje parking sesije (dizajn)

Dec 25, 2026 · @Gio

Produženje je nova transakcija vezana za postojeću sesiju; po sesiji može postojati najviše jedno produženje u toku, a uspešno plaćanje započeto pre isteka uvek se primenjuje od starog vremena isteka ili se refundira.

## Pravila pre pokretanja produženja

Parking odbija produženje pre nego što pozove PSP ako bilo koja provera ne prođe; cenu uvek računa server, a isti iznos ide u init ka PSP-u.

| Provera | Odgovor ako ne prođe |
| --- | --- |
| Sesija pripada ulogovanom korisniku | 404 |
| Sesija je ACTIVE (ne EXPIRED, ne GRACE) | 409 „Sesija nije aktivna” |
| Zona dozvoljava produženje | 422 „Produženje nije dozvoljeno u ovoj zoni” |
| `extensionCount < zone.maxExtensions` | 422 „Dostignut maksimalan broj produženja” |
| Traženo trajanje u granicama `minDuration`–`maxDuration` zone | 400 |
| `endAt + trajanje` ne prelazi ukupni maksimum sesije ni kraj radnog vremena naplate | 422, uz najveće dozvoljeno trajanje u odgovoru |
| Nema drugog produženja u toku za istu sesiju | 409 (slučaj 6) |

Cena produženja se računa za interval od starog `endAt` do novog `endAt`, po cenovniku zone za taj vremenski interval. Rezultat (iznos, valuta, novi `endAt`) se upisuje u produženje pre poziva PSP-a, pa korisnik plaća tačno ono što je video.

## Model podataka

Produženje je zaseban entitet sa svojom PSP transakcijom; sesija se menja tek kad produženje uspe, i svaka promena oba entiteta ostavlja red u istoriji.

| Entitet | Ključna polja |
| --- | --- |
| `ParkingSession` (postojeći, dopuna) | `endAt`, `status` (ACTIVE, GRACE, EXPIRED), `extensionCount`, `version` |
| `SessionExtension` (novo) | `id`, `sessionId`, `merchantOrderId` (unique), `pspTransactionId`, `minutes`, `amount` (BigDecimal), `currency`, `baseEndAt` (endAt u trenutku pokretanja), `newEndAt`, `status`, `createdAt`, `decidedAt` |
| `SessionStatusHistory` (novo ili dopuna) | `sessionId`, `extensionId` (nullable), `from`, `to`, `reason`, `at` |

Statusi produženja: `PENDING` (čeka plaćanje) → `APPLIED` (sesija produžena) ili `FAILED` (plaćanje nije uspelo, isteklo ili otkazano), a `REFUND_PENDING` → `REFUNDED` kad je plaćeno, a produženje ne može da se primeni.

Ključno ograničenje u bazi (Postgres): `CREATE UNIQUE INDEX ux_one_pending_ext ON session_extension(session_id) WHERE status = 'PENDING'`. Tako baza, a ne kod, garantuje najviše jedno produženje u toku po sesiji.

## Stanja sesije i produženja

Uvodimo jedno novo stanje sesije, GRACE: sesija je istekla, ali produženje pokrenuto pre isteka još čeka ishod plaćanja. Svaki prelaz upisuje red u `SessionStatusHistory`.

*Diagram: Sesija ulazi u GRACE samo kad istekne dok produženje čeka plaćanje (stanja sesije i produženja)*

+ Sesija
  + ACTIVE (highlighted) · važi do endAt
  + GRACE · čeka produženje 🟡
  + EXPIRED · kraj sesije
+ Produženje
  + PENDING · čeka plaćanje 🟡
  + APPLIED (highlighted) · SUCCESS u roku
  + FAILED · neuspeh ili isteklo
  + REFUND\_PENDING · plaćeno, ne važi
  + REFUNDED · novac vraćen
+ ACTIVE → EXPIRED: endAt prošao, nema produženja u toku
+ ACTIVE → GRACE: endAt + PENDING
+ GRACE → ACTIVE: SUCCESS u roku
+ GRACE → EXPIRED: neuspeh ili rok
+ ACTIVE → ACTIVE: APPLIED: endAt pomeren
+ REFUND\_PENDING → REFUNDED
+ PENDING → APPLIED, FAILED, REFUND\_PENDING

Scheduler koji sesije prebacuje u EXPIRED proverava ima li produženje PENDING: ako ima, sesija ide u GRACE, a ne u EXPIRED. Iz GRACE izlazi kad stigne ishod plaćanja ili kad prođe rok za kasnu potvrdu.

## Specijalni slučaj 6: istovremeno produženje

Drugi zahtev za istu sesiju ne može da napravi novo produženje dok prvo nije završeno; zaštitu daju dva nivoa, pa nijedan redosled stizanja zahteva ne daje dva plaćanja ni duplo produženje.

1. **Pokretanje:** insert u `session_extension` sa statusom PENDING. Parcijalni unique indeks propusti tačno jedan; drugi dobija `DataIntegrityViolationException`, a parking vrati 409 sa podacima o produženju u toku (isti `paymentPageUrl`, ako je isti korisnik), umesto nove transakcije.
2. **Primena:** kad stigne SUCCESS, sesija se menja jednim atomskim upitom: `UPDATE parking_session SET end_at = :newEndAt, extension_count = extension_count + 1, status = 'ACTIVE', version = version + 1 WHERE id = :id AND end_at = :baseEndAt` Ako je ažuriran 0 redova, `endAt` se u međuvremenu promenio, pa produženje ide u REFUND\_PENDING umesto da se primeni na pogrešnu osnovu.
3. **Webhook dvaput:** produženje se iz PENDING u APPLIED prebacuje uslovnim UPDATE-om (`WHERE status = 'PENDING'`), pa ponovljen webhook ne produžava sesiju drugi put.

Test: 10 paralelnih zahteva za produženje iste sesije → tačno jedno produženje PENDING i jedan init ka PSP-u; dva paralelna SUCCESS webhook-a → `endAt` uvećan jednom.

## Specijalni slučaj 7: istek tokom plaćanja produženja

Pravilo: pravo na produženje se zaključava u trenutku pokretanja. Produženje pokrenuto dok je sesija ACTIVE uvek se računa od `baseEndAt`, bez obzira na to da li potvrda stigne pre ili posle isteka; ako stigne posle roka za kasnu potvrdu, novac se vraća.

| Ishod plaćanja | Kada stigne | Sesija | Produženje |
| --- | --- | --- | --- |
| SUCCESS | pre isteka | ostaje ACTIVE, `endAt = baseEndAt + trajanje` | APPLIED |
| SUCCESS | posle isteka, u roku (predlog: 20 min od pokretanja) | GRACE → ACTIVE, `endAt = baseEndAt + trajanje` | APPLIED |
| SUCCESS | posle roka, ili je novi `endAt` već prošao | ostaje EXPIRED | REFUND\_PENDING → REFUNDED |
| FAILED, EXPIRED, otkazano | bilo kad | GRACE → EXPIRED, `endAt` ostaje `baseEndAt` | FAILED |

*Diagram: Kasna potvrda produženja računa se od starog endAt (slučaj 7 · primer: produženje u 10:58, istek u 11:00, potvrda u 11:03)*

+ Korisnik
+ Parking
+ PSP + banka
+ 2 provere, Extension PENDING · baseEndAt = 11:00, iznos upisan
+ 5 u 11:00 endAt prošao, PENDING postoji · sesija ACTIVE → GRACE (upis u istoriju) 🟡
+ &#91;SUCCESS u roku\]
  + endAt = 11:30 (od baseEndAt, bez praznine), GRACE → ACTIVE
  + Extension APPLIED, obaveštenje pomereno na 11:25
  + &#91;SUCCESS posle roka\]
  + sesija ostaje EXPIRED, Extension REFUND\_PENDING
  + refundacija istim načinom plaćanja preko PSP-a
  + &#91;FAILED ili EXPIRED\]
  + GRACE → EXPIRED, endAt ostaje 11:00 (plaćeno vreme netaknuto)
  + Extension FAILED, ništa nije naplaćeno
  + alt
+ Korisnik → Parking: 1 produži 30 min (u 10:58)
+ Parking → PSP + banka: 3 init: iznos za 11:00–11:30
+ Korisnik → PSP + banka: 4 kupac plaća
+ PSP + banka → Parking: 6 webhook SUCCESS (u 11:03)

Zašto ovo pravilo:

- **Konzistentno:** ishod zavisi samo od vremena pokretanja i vremena potvrde, a ne od toga koji događaj (istek ili webhook) stigne prvi.
- **Korisnik dobija ono što je platio:** cena je računata za interval od `baseEndAt`, pa se i produženje primenjuje od `baseEndAt`. Ako to više nema smisla, novac se vraća.
- **Prethodno plaćeno vreme se nikad ne menja** kad plaćanje ne uspe, kako specifikacija traži.
- **Trag svih promena:** svaki prelaz (ACTIVE → GRACE, GRACE → ACTIVE ili EXPIRED, refundacija) upisuje se u `SessionStatusHistory` sa razlogom, a PSP ima svoj audit u `TransactionEvent`.

Rok za kasnu potvrdu pokriva rok forme banke (15 min) i reconciler-e u pluginu i Core-u, koji ishod utvrde najkasnije posle 17–20 min. Kasnije od toga potvrda dolazi samo ako je parking bio nedostupan, i tada je refundacija ispravan ishod.

## Refundacija

Kad je plaćanje uspelo, a produženje (ili prva aktivacija sesije) ne može da se primeni, parking traži refundaciju preko PSP-a, a novac se vraća istim načinom plaćanja.

Kada se refundira:

- SUCCESS stigao posle roka za kasnu potvrdu (slučaj 7);
- `endAt` se promenio između pokretanja i potvrde (atomski UPDATE nije prošao, slučaj 6);
- sesija je u međuvremenu poništena ili zona zatvorena;
- prva kupovina je plaćena, a sesija nije mogla da se aktivira (isti mehanizam, specifikacija ga traži i za taj slučaj).

Tok (svaki korak idempotentan po `pspTransactionId`, sa ponavljanjem):

| Korak | Poziv | Napomena |
| --- | --- | --- |
| 1 | parking → PSP: `POST /api/v1/transactions/{id}/refund` | API ključ; dozvoljeno samo za SUCCESS; ponovljen zahtev vraća isti ishod |
| 2 | Core → plugin: `POST {pluginUrl}/api/payments/{id}/refund` | X-Internal-Token; Core prelazi SUCCESS → REFUND\_PENDING kroz `TransactionTransitions` (audit + outbox) |
| 3 | card-plugin → banka: `POST /bank/api/refunds` (mTLS) | po MERCHANT\_ID + STAN + PSP\_TIMESTAMP ili GLOBAL\_TRANSACTION\_ID |
| 4 | banka | atomski: `reserved_amount -= amount_rsd`, `bank_transaction` RESERVED → REFUNDED; drugi poziv ne menja ništa |
| 5 | plugin → Core → parking | status REFUNDED, webhook ka parkingu; produženje REFUND\_PENDING → REFUNDED |

Pošto se kupovina završava rezervacijom (nema clearing & settlement), refundacija kartice znači otpuštanje rezervacije: kupcu se vraćaju raspoloživa sredstva, a stanje računa se nije ni menjalo.

Ugovor `refund` je generički, pa ga implementira svaki plugin: PayPal preko svog refund API-ja (student 1), kripto povratnom uplatom na testnoj mreži (student 3), QR uplatom nazad na račun kupca u banci.

## Ko šta radi i otvorena pitanja

Veći deo produženja je u parking sistemu (modul studenta 3), a refundacija kroz PSP, plugin i banku je u modulima koje je student 2 već pravio.

| Deo | Modul | Ko |
| --- | --- | --- |
| Pravila, `SessionExtension`, GRACE, primena i istorija | parking-backend | student 2 |
| Dugme i ekran produženja, stanje „produženje u obradi” | parking-frontend | student 2 |
| `POST /api/v1/transactions/{id}/refund` i REFUND\_PENDING/REFUNDED | psp-backend | student 2 |
| `refund` za karticu | card-plugin, acquirer-bank | student 2 |
| `refund` za PayPal, kripto, QR | njihovi pluginovi | student 1, student 3 |

Za tim (odluka pre koda):

- [x] Rok za kasnu potvrdu: predlog 20 min (forma banke 15 min + rezerva), isti rok kao reconciler u Core-u
- [x] Da li se tokom GRACE parking kontroli sesija prikazuje kao važeća (predlog: da, uz oznaku „produženje u obradi”)
- [x] Da li parking dozvoljava pokretanje produženja do same sekunde isteka (predlog: da, GRACE to pokriva)
- [x] Refundacija je uvek puna, bez delimičnih iznosa (predlog: da)
- [x] Da li student 2 radi direktno u parking-backend-u ili student 3 izlaže API (`POST /sessions/{id}/extensions`)

Odlučeno: student 2 radi direktno u parking-backend-u i parking-frontend-u; student 3 pregleda izmene u svom modulu.

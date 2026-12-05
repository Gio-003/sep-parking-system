/**
 * Adresa acquirer-bank servisa: HTTPS port za formu (8082, bez klijentskog sertifikata).
 * CORS u banci dozvoljava origin http://localhost:4201. Browser mora da veruje internom CA-u
 * (vidi acquirer-bank/README.md, "CA u Windows trust store-u"), inače zahtevi tiho padaju.
 */
export const environment = {
  bankApiUrl: 'https://localhost:8082',
};

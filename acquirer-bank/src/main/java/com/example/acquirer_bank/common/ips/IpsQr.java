package com.example.acquirer_bank.common.ips;

import com.example.acquirer_bank.common.util.AccountNumbers;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * IPS QR kod po uzoru na NBS ("IPS skeniraj i plati"): generator ({@link #toPayload()}) i
 * validator ({@link #parse(String)}). Sadržaj je niz oznaka {@code K:vrednost} odvojenih sa
 * {@code |}, u propisanom redosledu, npr.
 * <pre>K:PR|V:01|C:1|R:265000000000000193|N:Parking servis d.o.o.|I:RSD120,00|SF:221|S:Plaćanje porudžbine|RO:97...</pre>
 * <ul>
 *   <li>{@code K} identifikacioni kod: PR (nalog za prenos, čita ga svaka mBanking aplikacija),
 *       PT, PK ili EK</li>
 *   <li>{@code V} verzija {@code 01}, {@code C} znakovni skup {@code 1} (UTF-8)</li>
 *   <li>{@code R} račun primaoca: 18 cifara, kontrolni broj po MOD 97</li>
 *   <li>{@code N} naziv primaoca, najviše 70 znakova</li>
 *   <li>{@code I} valuta i iznos: samo RSD, decimalni zarez, najviše 2 decimale, veći od 0</li>
 *   <li>{@code P} platilac (opciono), {@code SF} šifra plaćanja: 3 cifre, prva 1 ili 2</li>
 *   <li>{@code S} svrha (opciono, najviše 35 znakova), {@code RO} model i poziv na broj
 *       (opciono; za model 97 se proverava kontrolni broj)</li>
 * </ul>
 * Oznake koje banka ne koristi (M, JS, RL, RP) se prihvataju u ispravnom redosledu i ignorišu.
 */
public record IpsQr(
        String code,
        String account,
        String recipient,
        BigDecimal amountRsd,
        String payer,
        String paymentCode,
        String purpose,
        String reference) {

    public static final String CURRENCY = "RSD";
    static final String VERSION = "01";
    static final String CHARSET_UTF8 = "1";
    static final int MAX_LENGTH = 1000;

    /** propisani redosled oznaka */
    private static final List<String> ORDER = List.of("K", "V", "C", "R", "N", "I", "P", "SF", "S", "M", "JS", "RO",
            "RL", "RP");
    private static final List<String> CODES = List.of("PR", "PT", "PK", "EK");
    private static final Pattern AMOUNT = Pattern.compile("^RSD(\\d{1,15}),(\\d{0,2})$");
    private static final Pattern PAYMENT_CODE = Pattern.compile("^[12]\\d{2}$");
    private static final Pattern REFERENCE = Pattern.compile("^\\d{2}[0-9A-Za-z-]{1,23}$");
    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    public IpsQr {
        if (!CODES.contains(code)) {
            throw new IpsQrException("K: identifikacioni kod mora biti PR, PT, PK ili EK");
        }
        if (!AccountNumbers.isValid(account)) {
            throw new IpsQrException("R: račun primaoca mora imati 18 cifara i ispravan kontrolni broj");
        }
        requireText("N", recipient, 70, true);
        if (amountRsd == null || amountRsd.signum() <= 0 || amountRsd.stripTrailingZeros().scale() > 2) {
            throw new IpsQrException("I: iznos mora biti veći od 0, sa najviše 2 decimale");
        }
        amountRsd = amountRsd.setScale(2, RoundingMode.UNNECESSARY);
        requireText("P", payer, 70, false);
        if (paymentCode == null || !PAYMENT_CODE.matcher(paymentCode).matches()) {
            throw new IpsQrException("SF: šifra plaćanja mora imati 3 cifre, prva je 1 ili 2");
        }
        requireText("S", purpose, 35, false);
        if (reference != null) {
            if (!REFERENCE.matcher(reference).matches()) {
                throw new IpsQrException("RO: model (2 cifre) i poziv na broj, najviše 25 znakova");
            }
            if (reference.startsWith("97") && !validModel97(reference.substring(2))) {
                throw new IpsQrException("RO: kontrolni broj poziva na broj (model 97) nije ispravan");
            }
        }
    }

    /** Nalog za prenos (K:PR) za račun u ovoj banci. */
    public static IpsQr transfer(String account, String recipient, BigDecimal amountRsd, String paymentCode,
                                 String purpose, String reference) {
        return new IpsQr("PR", account, recipient, amountRsd, null, paymentCode, purpose, reference);
    }

    /** Tekst koji se kodira u QR kod. */
    public String toPayload() {
        List<String> parts = new ArrayList<>();
        parts.add("K:" + code);
        parts.add("V:" + VERSION);
        parts.add("C:" + CHARSET_UTF8);
        parts.add("R:" + account);
        parts.add("N:" + recipient);
        parts.add("I:" + CURRENCY + amountRsd.toPlainString().replace('.', ','));
        if (payer != null) {
            parts.add("P:" + payer);
        }
        parts.add("SF:" + paymentCode);
        if (purpose != null) {
            parts.add("S:" + purpose);
        }
        if (reference != null) {
            parts.add("RO:" + reference);
        }
        return String.join("|", parts);
    }

    /**
     * Čita i proverava sadržaj IPS QR koda.
     *
     * @throws IpsQrException ako sadržaj ne poštuje format (poruka navodi pravilo)
     */
    public static IpsQr parse(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new IpsQrException("QR kod je prazan");
        }
        if (payload.length() > MAX_LENGTH) {
            throw new IpsQrException("QR kod je predugačak");
        }
        Map<String, String> tags = new LinkedHashMap<>();
        int lastIndex = -1;
        for (String part : payload.split("\\|", -1)) {
            int colon = part.indexOf(':');
            if (colon <= 0) {
                throw new IpsQrException("Neispravan deo \"" + abbreviate(part) + "\" (očekuje se OZNAKA:vrednost)");
            }
            String tag = part.substring(0, colon);
            int index = ORDER.indexOf(tag);
            if (index < 0) {
                throw new IpsQrException("Nepoznata oznaka " + tag);
            }
            if (index <= lastIndex) {
                throw new IpsQrException("Oznaka " + tag + " je ponovljena ili nije u propisanom redosledu");
            }
            lastIndex = index;
            tags.put(tag, part.substring(colon + 1));
        }
        for (String required : List.of("K", "V", "C", "R", "N", "I", "SF")) {
            if (!tags.containsKey(required)) {
                throw new IpsQrException("Nedostaje obavezna oznaka " + required);
            }
        }
        if (!VERSION.equals(tags.get("V"))) {
            throw new IpsQrException("V: podržana je verzija 01");
        }
        if (!CHARSET_UTF8.equals(tags.get("C"))) {
            throw new IpsQrException("C: podržan je znakovni skup 1 (UTF-8)");
        }
        var amount = AMOUNT.matcher(tags.get("I"));
        if (!amount.matches()) {
            throw new IpsQrException("I: iznos mora biti u obliku RSD1234,56 (samo dinari)");
        }
        BigDecimal value = new BigDecimal(amount.group(1) + "." + (amount.group(2).isEmpty() ? "0" : amount.group(2)));
        return new IpsQr(tags.get("K"), tags.get("R"), tags.get("N"), value, tags.get("P"), tags.get("SF"),
                tags.get("S"), tags.get("RO"));
    }

    /** Poziv na broj po modelu 97: "97" + 2 kontrolne cifre + {@code digits}. */
    public static String model97(String digits) {
        if (digits == null || !digits.matches("\\d{1,21}")) {
            throw new IllegalArgumentException("Poziv na broj za model 97: 1–21 cifra");
        }
        int control = 98 - new BigInteger(digits + "00").mod(NINETY_SEVEN).intValue();
        return "97" + String.format("%02d", control) + digits;
    }

    private static boolean validModel97(String controlAndDigits) {
        return controlAndDigits.matches("\\d{3,23}")
                && new BigInteger(controlAndDigits.substring(2) + controlAndDigits.substring(0, 2))
                .mod(NINETY_SEVEN).intValue() == 1;
    }

    private static void requireText(String tag, String value, int max, boolean required) {
        if (value == null) {
            if (required) {
                throw new IpsQrException("Nedostaje obavezna oznaka " + tag);
            }
            return;
        }
        if (value.isBlank() || value.length() > max || value.contains("|")) {
            throw new IpsQrException(tag + ": 1–" + max + " znakova, bez znaka |");
        }
    }

    private static String abbreviate(String s) {
        return s.length() <= 20 ? s : s.substring(0, 20) + "…";
    }
}

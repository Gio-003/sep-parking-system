package com.example.parking_backend.vehicle;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Registarske oznake: normalizacija za poređenje i čitljiv prikaz. */
public final class Registrations {

    /** 2–10 slova ili cifara posle normalizacije (domaće i strane oznake) */
    private static final Pattern VALID = Pattern.compile("^[A-ZČĆŽŠĐ0-9]{2,10}$");
    /** domaća oznaka: grad, 3–5 cifara, 2 slova (npr. BG123AB) */
    private static final Pattern DOMESTIC = Pattern.compile("^([A-ZČĆŽŠĐ]{2})(\\d{3,5})([A-ZČĆŽŠĐ]{2})$");

    private Registrations() {
    }

    /** Velika slova, bez razmaka, crtica i tačaka: "bg 123-ab" → "BG123AB". */
    public static String normalize(String raw) {
        return raw == null ? "" : raw.toUpperCase(Locale.ROOT).replaceAll("[\\s.\\-]", "");
    }

    public static boolean isValid(String normalized) {
        return VALID.matcher(normalized).matches();
    }

    /** "BG123AB" → "BG 123-AB"; ostale oznake ostaju kakve jesu. */
    public static String display(String normalized) {
        Matcher m = DOMESTIC.matcher(normalized);
        return m.matches() ? m.group(1) + " " + m.group(2) + "-" + m.group(3) : normalized;
    }
}

package com.example.acquirer_bank.common.util;

import java.time.Clock;
import java.time.YearMonth;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Datum isteka kartice u formatu MM/YY. Kartica važi do poslednjeg dana navedenog meseca,
 * pa je istekla tek kada tekući mesec bude posle njega.
 */
public record ExpiryDate(int month, int year) {

    /** Isti regex koristi forma na frontu. */
    public static final String REGEX = "^(0[1-9]|1[0-2])/(\\d{2})$";

    private static final Pattern PATTERN = Pattern.compile(REGEX);

    public ExpiryDate {
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("Mesec mora biti 1-12");
        }
    }

    /** @return prazno ako tekst nije tačno u formatu MM/YY */
    public static Optional<ExpiryDate> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher m = PATTERN.matcher(text);
        if (!m.matches()) {
            return Optional.empty();
        }
        return Optional.of(new ExpiryDate(Integer.parseInt(m.group(1)), 2000 + Integer.parseInt(m.group(2))));
    }

    public YearMonth toYearMonth() {
        return YearMonth.of(year, month);
    }

    /** Istekla je tek kada je tekući mesec posle meseca isteka. */
    public boolean isExpired(Clock clock) {
        return YearMonth.now(clock).isAfter(toYearMonth());
    }

    public boolean matches(int expiryMonth, int expiryYear) {
        return month == expiryMonth && year == expiryYear;
    }
}

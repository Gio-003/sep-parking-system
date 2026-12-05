package com.example.acquirer_bank.common.util;

import java.math.BigInteger;

/**
 * Broj računa u formatu koji koriste banke u Srbiji (i IPS QR):
 * 3 cifre šifre banke + 13 cifara partije + 2 kontrolne cifre (ISO 7064, MOD 97-10).
 * Ukupno 18 cifara, bez crtica.
 */
public final class AccountNumbers {

    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    private AccountNumbers() {}

    public static String build(String bankCode, long partyNumber) {
        if (bankCode == null || !bankCode.matches("\\d{3}")) {
            throw new IllegalArgumentException("Šifra banke mora imati 3 cifre");
        }
        if (partyNumber < 0 || partyNumber > 9_999_999_999_999L) {
            throw new IllegalArgumentException("Partija mora imati najviše 13 cifara");
        }
        String base = bankCode + String.format("%013d", partyNumber);
        int control = 98 - new BigInteger(base + "00").mod(NINETY_SEVEN).intValue();
        return base + String.format("%02d", control);
    }

    public static boolean isValid(String accountNumber) {
        return accountNumber != null
                && accountNumber.matches("\\d{18}")
                && new BigInteger(accountNumber).mod(NINETY_SEVEN).intValue() == 1;
    }
}

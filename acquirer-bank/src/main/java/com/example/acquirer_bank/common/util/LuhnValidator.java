package com.example.acquirer_bank.common.util;

/**
 * Provera broja kartice (PAN) Lunovom formulom.
 * PAN mora imati 13–19 cifara; razmaci se uklanjaju pre provere.
 */
public final class LuhnValidator {

    public static final int MIN_LENGTH = 13;
    public static final int MAX_LENGTH = 19;

    private LuhnValidator() {}

    /** Uklanja razmake; vraća null za null ulaz. */
    public static String normalize(String pan) {
        return pan == null ? null : pan.replace(" ", "");
    }

    public static boolean isValid(String pan) {
        String digits = normalize(pan);
        if (digits == null || digits.length() < MIN_LENGTH || digits.length() > MAX_LENGTH
                || !digits.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
}

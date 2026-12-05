package com.example.acquirer_bank.model;

import java.util.Optional;

/** Kartične šeme koje banka prihvata; prepoznaju se po BIN prefiksu. */
public enum CardBrand {
    VISA,
    MASTERCARD,
    DINACARD;

    /**
     * 9891 = DinaCard, 4 = Visa, 51–55 i 2221–2720 = Mastercard.
     * DinaCard se proverava prvi jer je najspecifičniji prefiks.
     */
    public static Optional<CardBrand> detect(String pan) {
        if (pan == null || pan.length() < 4 || !pan.chars().allMatch(Character::isDigit)) {
            return Optional.empty();
        }
        if (pan.startsWith("9891")) {
            return Optional.of(DINACARD);
        }
        if (pan.startsWith("4")) {
            return Optional.of(VISA);
        }
        int first2 = Integer.parseInt(pan.substring(0, 2));
        int first4 = Integer.parseInt(pan.substring(0, 4));
        if ((first2 >= 51 && first2 <= 55) || (first4 >= 2221 && first4 <= 2720)) {
            return Optional.of(MASTERCARD);
        }
        return Optional.empty();
    }
}

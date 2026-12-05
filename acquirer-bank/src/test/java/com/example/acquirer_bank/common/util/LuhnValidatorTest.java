package com.example.acquirer_bank.common.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LuhnValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "4111111111111111",     // Visa
            "5555555555554444",     // Mastercard
            "4012888888881881",     // Visa
            "9891000000000003",     // DinaCard
            "2223000048400011",     // Mastercard 2-serija
            "4222222222222",        // 13 cifara
            "4111 1111 1111 1111"   // razmaci su dozvoljeni
    })
    void acceptsValidPans(String pan) {
        assertThat(LuhnValidator.isValid(pan)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "4111111111111112",     // pogrešna kontrolna cifra
            "5555555555554445",
            "411111111111",         // 12 cifara: prekratko
            "41111111111111111111", // 20 cifara: predugačko
            "4111-1111-1111-1111",  // crtice nisu dozvoljene
            "4111a11111111111"
    })
    void rejectsInvalidPans(String pan) {
        assertThat(LuhnValidator.isValid(pan)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsNullAndEmpty(String pan) {
        assertThat(LuhnValidator.isValid(pan)).isFalse();
    }

    @Test
    void checksOnlyChecksumNotCardExistence() {
        // Luhn proverava samo kontrolnu cifru; da li kartica postoji proverava banka
        assertThat(LuhnValidator.isValid("0000000000000")).isTrue();
    }
}

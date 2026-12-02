package com.example.acquirer_bank.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CardBrandTest {

    @ParameterizedTest
    @CsvSource({
            "4111111111111111, VISA",
            "5100000000000000, MASTERCARD",
            "5555555555554444, MASTERCARD",
            "2221000000000000, MASTERCARD",
            "2720999999999999, MASTERCARD",
            "9891000000000003, DINACARD"
    })
    void detectsBrandByBin(String pan, CardBrand expected) {
        assertThat(CardBrand.detect(pan)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5000000000000000", "5600000000000000", "2220999999999999",
            "2721000000000000", "3714496353984310", "9890000000000000", "411", "abcd1234"})
    void unknownBinsAreNotDetected(String pan) {
        assertThat(CardBrand.detect(pan)).isEmpty();
    }
}

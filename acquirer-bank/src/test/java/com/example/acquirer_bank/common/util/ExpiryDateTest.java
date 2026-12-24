package com.example.acquirer_bank.common.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class ExpiryDateTest {

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }

    // --- format MM/YY ---

    @Test
    void parsesMonthAndFourDigitYear() {
        assertThat(ExpiryDate.parse("01/30")).contains(new ExpiryDate(1, 2030));
        assertThat(ExpiryDate.parse("12/29")).contains(new ExpiryDate(12, 2029));
        assertThat(ExpiryDate.parse("09/00")).contains(new ExpiryDate(9, 2000));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "00/29",    // mesec 0
            "13/29",    // mesec 13
            "1/29",     // mesec bez vodeće nule
            "12/2029",  // četvorocifrena godina
            "12-29",    // pogrešan separator
            "1229",
            " 12/29",
            "12/29 ",
            "ab/cd"
    })
    void rejectsMalformed(String text) {
        assertThat(ExpiryDate.parse(text)).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsNullAndEmpty(String text) {
        assertThat(ExpiryDate.parse(text)).isEmpty();
    }

    // --- istek: kartica važi do poslednjeg dana meseca ---

    @Test
    void validThroughLastMomentOfExpiryMonth() {
        ExpiryDate expiry = ExpiryDate.parse("12/29").orElseThrow();

        assertThat(expiry.isExpired(at("2029-12-01T00:00:00Z"))).isFalse();
        assertThat(expiry.isExpired(at("2029-12-31T23:59:59Z"))).isFalse();
        assertThat(expiry.isExpired(at("2030-01-01T00:00:00Z"))).isTrue(); // prelaz godine
    }

    @Test
    void pastMonthIsExpiredAndFutureIsNot() {
        Clock now = at("2026-12-02T10:00:00Z");

        assertThat(ExpiryDate.parse("11/26").orElseThrow().isExpired(now)).isTrue();
        assertThat(ExpiryDate.parse("12/25").orElseThrow().isExpired(now)).isTrue();
        assertThat(ExpiryDate.parse("12/26").orElseThrow().isExpired(now)).isFalse(); // tekući mesec važi
        assertThat(ExpiryDate.parse("01/27").orElseThrow().isExpired(now)).isFalse();
    }

    @Test
    void comparesWithStoredCardExpiry() {
        ExpiryDate expiry = ExpiryDate.parse("06/30").orElseThrow();

        assertThat(expiry.matches(6, 2030)).isTrue();
        assertThat(expiry.matches(6, 2031)).isFalse();
        assertThat(expiry.matches(7, 2030)).isFalse();
    }
}

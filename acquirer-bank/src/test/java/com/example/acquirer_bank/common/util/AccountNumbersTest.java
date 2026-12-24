package com.example.acquirer_bank.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountNumbersTest {

    @Test
    void buildsEighteenDigitNumberWithMod97Control() {
        String number = AccountNumbers.build("265", 101L);

        assertThat(number).hasSize(18).startsWith("2650000000000101");
        assertThat(AccountNumbers.isValid(number)).isTrue();
    }

    @Test
    void controlDigitsAreZeroPadded() {
        // za svaku partiju kontrolni broj mora biti tačno 2 cifre (02..98)
        for (long party = 0; party < 500; party++) {
            String number = AccountNumbers.build("265", party);
            assertThat(number).hasSize(18);
            assertThat(AccountNumbers.isValid(number)).isTrue();
        }
    }

    @Test
    void detectsWrongControlDigits() {
        String number = AccountNumbers.build("265", 101L);
        String tampered = number.substring(0, 16) + (number.endsWith("00") ? "01" : "00");

        assertThat(AccountNumbers.isValid(tampered)).isFalse();
    }

    @Test
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> AccountNumbers.build("26", 1L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AccountNumbers.build("265", 10_000_000_000_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(AccountNumbers.isValid("265-0000000000101-12")).isFalse();
    }
}

package com.example.acquirer_bank.common.crypto;

import com.example.acquirer_bank.config.BankSecurityProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardCryptoTest {

    private static final String PAN = "4111111111111111";
    private static final BankSecurityProperties KEYS = new BankSecurityProperties(
            "test-pan-hmac-key-0123456789abcdef0123", "test-card-verification-key-0123456789ab");

    private final PanHasher hasher = new PanHasher(KEYS);
    private final CvvCalculator cvv = new CvvCalculator(KEYS);

    @Test
    void panHashIsDeterministicHexAndIgnoresSpaces() {
        String hash = hasher.hash(PAN);

        assertThat(hash).hasSize(64).matches("[0-9a-f]+").doesNotContain(PAN);
        assertThat(hasher.hash("4111 1111 1111 1111")).isEqualTo(hash);
        assertThat(hasher.hash("5555555555554444")).isNotEqualTo(hash);
    }

    @Test
    void panHashDependsOnKey() {
        PanHasher other = new PanHasher(new BankSecurityProperties(
                "another-pan-hmac-key-0123456789abcdef", KEYS.cvk()));

        assertThat(other.hash(PAN)).isNotEqualTo(hasher.hash(PAN));
    }

    @Test
    void cvvIsThreeDigitsAndDeterministic() {
        String value = cvv.compute(PAN, 12, 2029);

        assertThat(value).matches("\\d{3}");
        assertThat(cvv.compute(PAN, 12, 2029)).isEqualTo(value);
        // dvocifrena i četvorocifrena godina daju isti CVV
        assertThat(cvv.compute(PAN, 12, 29)).isEqualTo(value);
        assertThat(cvv.matches(PAN, 12, 2029, value)).isTrue();
    }

    @Test
    void cvvDependsOnPanExpiryAndKey() {
        CvvCalculator otherKey = new CvvCalculator(new BankSecurityProperties(
                KEYS.panHmacKey(), "another-card-verification-key-01234567"));

        // pojedinačna podudaranja su moguća (1000 vrednosti), pa se proverava više kombinacija
        long differing = java.util.stream.IntStream.rangeClosed(1, 12)
                .filter(m -> !cvv.compute(PAN, m, 2029).equals(otherKey.compute(PAN, m, 2029)))
                .count();
        assertThat(differing).isGreaterThan(6);
        assertThat(java.util.stream.IntStream.rangeClosed(1, 12)
                .mapToObj(m -> cvv.compute(PAN, m, 2029)).distinct().count()).isGreaterThan(6);
    }

    @Test
    void cvvMatchRejectsWrongOrMalformedValues() {
        String value = cvv.compute(PAN, 12, 2029);
        String wrong = String.format("%03d", (Integer.parseInt(value) + 1) % 1000);

        assertThat(cvv.matches(PAN, 12, 2029, wrong)).isFalse();
        assertThat(cvv.matches(PAN, 12, 2029, null)).isFalse();
        assertThat(cvv.matches(PAN, 12, 2029, "12")).isFalse();
        assertThat(cvv.matches(PAN, 12, 2029, "1234")).isFalse();
        assertThat(cvv.matches(PAN, 12, 2029, "abc")).isFalse();
    }

    @Test
    void keysMustBeSetLongAndDifferent() {
        String good = "x".repeat(32);
        assertThatThrownBy(() -> new BankSecurityProperties(null, good)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new BankSecurityProperties(good, " ")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new BankSecurityProperties("short", good)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new BankSecurityProperties(good, good)).isInstanceOf(IllegalStateException.class);
        assertThat(KEYS.toString()).doesNotContain(KEYS.panHmacKey()).doesNotContain(KEYS.cvk());
    }
}

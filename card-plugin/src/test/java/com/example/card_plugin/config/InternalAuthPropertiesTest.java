package com.example.card_plugin.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InternalAuthPropertiesTest {

    @Test
    void odbijaPrazanToken() {
        assertThatThrownBy(() -> new InternalAuthProperties(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PSP_INTERNAL_TOKEN");
        assertThatThrownBy(() -> new InternalAuthProperties("   "))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void odbijaKratakToken() {
        assertThatThrownBy(() -> new InternalAuthProperties("a".repeat(31)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32");
    }

    @Test
    void prihvataTokenOd32KarakteraINePrikazujeGaUToString() {
        String token = "x".repeat(32);
        InternalAuthProperties properties = new InternalAuthProperties(token);
        assertThat(properties.internalToken()).isEqualTo(token);
        assertThat(properties.toString()).doesNotContain(token);
    }
}

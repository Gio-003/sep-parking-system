package com.example.psp_backend.payment.security;

import com.example.psp_backend.payment.plugin.PspPluginProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PspPluginPropertiesTokenTest {

    @Test
    void prekratakTokenSeOdbija() {
        assertThatThrownBy(() -> new PspPluginProperties(Map.of("card",
                new PspPluginProperties.Plugin("http://localhost:8083/card", "kratak"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("psp.plugins.card.token");
    }

    @Test
    void tokenJeOpcion() {
        PspPluginProperties props = new PspPluginProperties(Map.of("card",
                new PspPluginProperties.Plugin("http://localhost:8083/card", "")));

        assertThat(props.plugins().get("CARD").hasToken()).isFalse();
    }
}

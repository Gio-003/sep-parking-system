package com.example.psp_backend.payment.plugin;

import com.example.psp_backend.model.PaymentMethod;
import com.example.psp_backend.repository.PaymentMethodRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class PluginUrlSynchronizerTest {

    @Autowired
    private PaymentMethodRepository paymentMethods;
    @Autowired
    private PluginUrlSynchronizer synchronizer;

    @Test
    void pluginUrlIzKonfiguracijeSeUpisujePriStartu() {
        assertThat(paymentMethods.findByCode("CARD")).get()
                .extracting(PaymentMethod::getPluginUrl).isEqualTo("http://card-plugin.test/card");
        // metoda bez podešenog plugin-a ostaje bez URL-a
        assertThat(paymentMethods.findByCode("QR")).get()
                .extracting(PaymentMethod::getPluginUrl).isNull();
    }

    @Test
    void promenjenUrlUBaziSeVracaNaKonfiguraciju() {
        PaymentMethod card = paymentMethods.findByCode("CARD").orElseThrow();
        card.setPluginUrl("http://stari.test/card");
        paymentMethods.save(card);

        synchronizer.synchronize();

        assertThat(paymentMethods.findByCode("CARD")).get()
                .extracting(PaymentMethod::getPluginUrl).isEqualTo("http://card-plugin.test/card");
    }

    @Test
    void kodMetodeJeNezavisanOdVelicineSlova() {
        PspPluginProperties props = new PspPluginProperties(
                Map.of("card", new PspPluginProperties.Plugin("https://localhost:8083/card", null)));

        assertThat(props.plugins()).containsOnlyKeys("CARD");
    }

    @Test
    void neispravanUrlSeOdbija() {
        assertThatThrownBy(() -> new PspPluginProperties(
                Map.of("card", new PspPluginProperties.Plugin("localhost:8083/card", null))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("psp.plugins.card.url");
        assertThatThrownBy(() -> new PspPluginProperties(
                Map.of("card", new PspPluginProperties.Plugin(null, null))))
                .isInstanceOf(IllegalStateException.class);
    }
}

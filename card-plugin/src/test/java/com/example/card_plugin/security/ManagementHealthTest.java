package com.example.card_plugin.security;

import com.example.card_plugin.support.TestPki;
import com.example.card_plugin.support.TestPki.Identity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static com.example.card_plugin.support.TestPki.PKI;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Health za Docker healthcheck: poseban management port na 127.0.0.1 (kao u profilu docker),
 * samo {@code {"status":"UP"}}. Ni jedan drugi actuator endpoint ne postoji, a na glavnim
 * portovima (Core/browser i mTLS) /actuator ne postoji uopšte.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ManagementHealthTest {

    @DynamicPropertySource
    static void mtls(DynamicPropertyRegistry registry) {
        registry.add("management.server.port", () -> "0");
        registry.add("management.server.address", () -> "127.0.0.1");
        registry.add("card.mtls.enabled", () -> "true");
        registry.add("card.mtls.port", () -> "0");
        registry.add("card.mtls.bundle", () -> "plugin");
        registry.add("card.mtls.allowed-clients", () -> "acquirer-bank");
        registry.add("spring.ssl.bundle.jks.plugin.key.alias", () -> "card-plugin");
        registry.add("spring.ssl.bundle.jks.plugin.keystore.location", () -> PKI.plugin().file().toUri().toString());
        registry.add("spring.ssl.bundle.jks.plugin.keystore.password", () -> TestPki.PASSWORD);
        registry.add("spring.ssl.bundle.jks.plugin.keystore.type", () -> "PKCS12");
        registry.add("spring.ssl.bundle.jks.plugin.truststore.location", () -> PKI.trustStoreFile().toUri().toString());
        registry.add("spring.ssl.bundle.jks.plugin.truststore.password", () -> TestPki.PASSWORD);
        registry.add("spring.ssl.bundle.jks.plugin.truststore.type", () -> "PKCS12");
        registry.add("card.bank.base-url", () -> "https://localhost:1");
    }

    @LocalManagementPort int managementPort;
    @LocalServerPort int mainPort;
    @Autowired MtlsConnector mtlsConnector;

    @Test
    void healthNaManagementPortuBezDetalja() throws Exception {
        HttpResponse<String> response = get("http", managementPort, "/actuator/health", null);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    void ostaliActuatorEndpointiNePostoje() throws Exception {
        for (String path : new String[]{"/actuator", "/actuator/env", "/actuator/info", "/actuator/beans",
                "/actuator/configprops", "/actuator/heapdump", "/actuator/health/db"}) {
            assertThat(get("http", managementPort, path, null).statusCode()).as(path).isEqualTo(404);
        }
    }

    @Test
    void naGlavnimPortovimaNemaActuatora() throws Exception {
        assertThat(get("http", mainPort, "/actuator/health", null).statusCode()).isEqualTo(404);
        assertThat(get("https", mtlsConnector.port(), "/actuator/health", PKI.bank()).statusCode()).isEqualTo(404);
    }

    private static HttpResponse<String> get(String scheme, int port, String path, Identity client) throws Exception {
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
        if (scheme.equals("https")) {
            builder.sslContext(TestPki.clientContext(client));
        }
        // management sluša samo na 127.0.0.1; TLS port se proverava po imenu localhost
        String host = scheme.equals("https") ? "localhost" : "127.0.0.1";
        return builder.build().send(
                HttpRequest.newBuilder(URI.create(scheme + "://" + host + ":" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}

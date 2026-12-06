package com.example.acquirer_bank.security;

import com.example.acquirer_bank.service.PspCallbackClient;
import com.example.acquirer_bank.support.TestPki;
import com.example.acquirer_bank.support.TestPki.Identity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static com.example.acquirer_bank.support.TestPki.PKI;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Health za Docker healthcheck: poseban management port (kao u profilu docker), običan HTTP
 * na 127.0.0.1, samo {@code {"status":"UP"}}. Ni jedan drugi actuator endpoint ne postoji, a
 * na glavnim portovima (forma i mTLS) /actuator ne postoji uopšte.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ManagementHealthTest {

    @DynamicPropertySource
    static void tls(DynamicPropertyRegistry registry) {
        registry.add("management.server.port", () -> "0");
        registry.add("management.server.address", () -> "127.0.0.1");
        registry.add("bank.mtls.enabled", () -> "true");
        registry.add("bank.mtls.port", () -> "0");
        registry.add("bank.mtls.bundle", () -> "bank");
        registry.add("bank.mtls.allowed-clients", () -> "card-plugin");
        registry.add("server.ssl.bundle", () -> "bank");
        registry.add("server.ssl.client-auth", () -> "none");
        registry.add("spring.ssl.bundle.jks.bank.key.alias", () -> "acquirer-bank");
        registry.add("spring.ssl.bundle.jks.bank.keystore.location", () -> PKI.bank().file().toUri().toString());
        registry.add("spring.ssl.bundle.jks.bank.keystore.password", () -> TestPki.PASSWORD);
        registry.add("spring.ssl.bundle.jks.bank.keystore.type", () -> "PKCS12");
        registry.add("spring.ssl.bundle.jks.bank.truststore.location", () -> PKI.trustStoreFile().toUri().toString());
        registry.add("spring.ssl.bundle.jks.bank.truststore.password", () -> TestPki.PASSWORD);
        registry.add("spring.ssl.bundle.jks.bank.truststore.type", () -> "PKCS12");
        registry.add("bank.psp.callback-url", () -> "https://localhost:1/card/callbacks/bank");
    }

    @MockitoBean PspCallbackClient callbackClient;

    @LocalManagementPort int managementPort;
    @LocalServerPort int formPort;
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
        assertThat(get("https", formPort, "/actuator/health", null).statusCode()).isEqualTo(404);
        assertThat(get("https", mtlsConnector.port(), "/actuator/health", PKI.plugin()).statusCode()).isEqualTo(404);
    }

    private static HttpResponse<String> get(String scheme, int port, String path, Identity client) throws Exception {
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
        if (scheme.equals("https")) {
            builder.sslContext(TestPki.clientContext(client));
        }
        // management sluša samo na 127.0.0.1; TLS portovi se proveravaju po imenu localhost
        String host = scheme.equals("https") ? "localhost" : "127.0.0.1";
        return builder.build().send(
                HttpRequest.newBuilder(URI.create(scheme + "://" + host + ":" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}

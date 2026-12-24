package com.example.card_plugin.security;

import com.example.card_plugin.support.TestPki;
import com.example.card_plugin.support.TestPki.Identity;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static com.example.card_plugin.support.TestPki.PKI;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * mTLS na pravom Tomcat-u: glavni port (HTTP, Core i browser) i mTLS port
 * ({@code /card/callbacks/**}, client-auth=need), sa sertifikatima iz {@link TestPki}.
 * <p>
 * Callback za nepoznato plaćanje dobija aplikacijski 404 "Plaćanje nije pronađeno": to znači da
 * je zahtev prošao mTLS i stigao do kontrolera. Odbijanje po portu je 404 "Ne postoji".
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PluginMtlsTest {

    private static final String CALLBACK = "/card/callbacks/bank";
    private static final String NOT_FOUND_IN_APP = "Plaćanje nije pronađeno";
    private static final String NOT_ON_THIS_PORT = "Ne postoji";

    @DynamicPropertySource
    static void mtls(DynamicPropertyRegistry registry) {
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
        // banka se u ovim testovima ne zove (callback za nepoznato plaćanje staje pre upita)
        registry.add("card.bank.base-url", () -> "https://localhost:1");
    }

    @LocalServerPort int mainPort;
    @Autowired MtlsConnector mtlsConnector;

    @Test
    void callbackWithBankCertificateReachesController() throws Exception {
        HttpResponse<String> response = callback(PKI.bank());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(message(response)).isEqualTo(NOT_FOUND_IN_APP);
    }

    @Test
    void callbackWithoutClientCertificateFailsInHandshake() {
        assertThatThrownBy(() -> callback(null)).isInstanceOf(IOException.class);
    }

    @Test
    void callbackWithCertificateFromOtherCaFailsInHandshake() {
        // isti CN i SAN kao prava banka, ali drugi CA
        assertThatThrownBy(() -> callback(PKI.foreign())).isInstanceOf(IOException.class);
    }

    @Test
    void certificateForOtherNameSignedByOurCaIsRejected() throws Exception {
        // lanac je ispravan i CN je acquirer-bank, ali ime (evil.example.com) je van nameConstraints CA-a
        HttpResponse<String> response = callback(PKI.evil());

        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    void ourCertificateWithCnThatIsNotAllowedIsRejected() throws Exception {
        // sertifikat samog plugina: naš CA, ispravno ime, ali CN card-plugin nije dozvoljen klijent
        HttpResponse<String> response = callback(PKI.plugin());

        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    void callbackIsNotAvailableOnMainPort() throws Exception {
        HttpResponse<String> response = send("http", mainPort, "POST", CALLBACK, callbackBody(), null);

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(message(response)).isEqualTo(NOT_ON_THIS_PORT);
    }

    @Test
    void callbackCannotBeReachedOnMainPortThroughDotSegments() throws Exception {
        HttpResponse<String> response = send("http", mainPort, "POST", "/card/return/../callbacks/bank",
                callbackBody(), null);

        assertThat(response.statusCode()).isIn(400, 404);
    }

    @Test
    void customerReturnIsNotAvailableOnMtlsPort() throws Exception {
        HttpResponse<String> response = send("https", mtlsConnector.port(), "GET",
                "/card/return?paymentId=" + UUID.randomUUID(), null, PKI.bank());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(message(response)).isEqualTo(NOT_ON_THIS_PORT);
    }

    @Test
    void coreApiIsNotAvailableOnMtlsPort() throws Exception {
        HttpResponse<String> response = send("https", mtlsConnector.port(), "GET",
                "/card/api/payments/" + UUID.randomUUID(), null, PKI.bank());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(message(response)).isEqualTo(NOT_ON_THIS_PORT);
    }

    private HttpResponse<String> callback(Identity client) throws IOException, InterruptedException {
        return send("https", mtlsConnector.port(), "POST", CALLBACK, callbackBody(), client);
    }

    private static String callbackBody() {
        return """
                {"merchantId":"BANK-MRC-PARKING-01","stan":"999999","pspTimestamp":"2026-01-01T00:00:00Z",\
                "paymentId":"%s","status":"RESERVED"}""".formatted(UUID.randomUUID());
    }

    private static String message(HttpResponse<String> response) {
        return JsonPath.read(response.body(), "$.message");
    }

    private static HttpResponse<String> send(String scheme, int port, String method, String path, String body,
                                             Identity client) throws IOException, InterruptedException {
        HttpClient.Builder http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5));
        if (scheme.equals("https")) {
            SSLContext context = TestPki.clientContext(client);
            http.sslContext(context);
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(scheme + "://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return http.build().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}

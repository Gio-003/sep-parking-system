package com.example.acquirer_bank.security;

import com.example.acquirer_bank.service.PspCallbackClient;
import com.example.acquirer_bank.support.TestPki;
import com.example.acquirer_bank.support.TestPki.Identity;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

import static com.example.acquirer_bank.support.TestPki.PKI;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * mTLS na pravom Tomcat-u: glavni port (forma, bez klijentskog sertifikata) i mTLS port
 * ({@code /bank/api/**}, client-auth=need), sa sertifikatima iz {@link TestPki}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BankMtlsTest {

    private static final AtomicLong NEXT_STAN = new AtomicLong(700_000);

    @DynamicPropertySource
    static void mtls(DynamicPropertyRegistry registry) {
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

    /** Callback se ne šalje stvarno (njegov mTLS proverava PspCallbackClientMtlsTest). */
    @MockitoBean PspCallbackClient callbackClient;

    @LocalServerPort int formPort;
    @Autowired MtlsConnector mtlsConnector;

    @Test
    void apiWithPluginCertificateWorks() throws Exception {
        HttpResponse<String> response = createPaymentRequest(PKI.plugin());

        assertThat(response.statusCode()).isEqualTo(201);
    }

    @Test
    void apiWithoutClientCertificateFailsInHandshake() {
        assertThatThrownBy(() -> createPaymentRequest(null)).isInstanceOf(IOException.class);
    }

    @Test
    void apiWithCertificateFromOtherCaFailsInHandshake() {
        // isti CN i SAN kao pravi plugin, ali drugi CA
        assertThatThrownBy(() -> createPaymentRequest(PKI.foreign())).isInstanceOf(IOException.class);
    }

    @Test
    void certificateForOtherNameSignedByOurCaIsRejected() throws Exception {
        // lanac je ispravan i CN je card-plugin, ali ime (evil.example.com) je van nameConstraints CA-a
        HttpResponse<String> response = createPaymentRequest(PKI.evil());

        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    void ourCertificateWithCnThatIsNotAllowedIsRejected() throws Exception {
        // sertifikat same banke: naš CA, ispravno ime, ali CN acquirer-bank nije dozvoljen klijent
        HttpResponse<String> response = createPaymentRequest(PKI.bank());

        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    void refundsAreNotAvailableOnFormPort() throws Exception {
        HttpResponse<String> response = send(formPort, "POST", "/bank/api/refunds",
                "{\"globalTransactionId\":\"" + java.util.UUID.randomUUID() + "\"}", PKI.plugin());

        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void refundsOnMtlsPortRequirePluginCertificate() throws Exception {
        HttpResponse<String> withPlugin = send(mtlsConnector.port(), "POST", "/bank/api/refunds",
                "{\"globalTransactionId\":\"" + java.util.UUID.randomUUID() + "\"}", PKI.plugin());
        assertThat(withPlugin.statusCode()).isEqualTo(404);

        HttpResponse<String> withBankCert = send(mtlsConnector.port(), "POST", "/bank/api/refunds",
                "{\"globalTransactionId\":\"" + java.util.UUID.randomUUID() + "\"}", PKI.bank());
        assertThat(withBankCert.statusCode()).isEqualTo(403);
    }

    @Test
    void apiIsNotAvailableOnFormPort() throws Exception {
        HttpResponse<String> response = send(formPort, "GET",
                "/bank/api/transactions?merchantId=BANK-MRC-PARKING-01&stan=1&pspTimestamp=2026-01-01T00:00:00Z",
                null, null);

        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void apiCannotBeReachedOnFormPortThroughDotSegments() throws Exception {
        HttpResponse<String> response = send(formPort, "POST", "/bank/pay/../api/payment-requests",
                paymentRequestBody(), null);

        assertThat(response.statusCode()).isIn(400, 404);
    }

    @Test
    void formWorksOnFormPortWithoutClientCertificate() throws Exception {
        String paymentId = JsonPath.read(createPaymentRequest(PKI.plugin()).body(), "$.paymentId");

        HttpResponse<String> response = send(formPort, "GET", "/bank/pay/" + paymentId, null, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(response.body(), "$.paymentId")).isEqualTo(paymentId);
    }

    @Test
    void formIsNotAvailableOnMtlsPort() throws Exception {
        String paymentId = JsonPath.read(createPaymentRequest(PKI.plugin()).body(), "$.paymentId");

        HttpResponse<String> response = send(mtlsConnector.port(), "GET", "/bank/pay/" + paymentId, null,
                PKI.plugin());

        assertThat(response.statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> createPaymentRequest(Identity client) throws IOException, InterruptedException {
        return send(mtlsConnector.port(), "POST", "/bank/api/payment-requests", paymentRequestBody(), client);
    }

    private static String paymentRequestBody() {
        return """
                {"merchantId":"BANK-MRC-PARKING-01","amount":250.00,"currency":"RSD","stan":"%d","pspTimestamp":"%s"}"""
                .formatted(NEXT_STAN.incrementAndGet(), Instant.now());
    }

    private static HttpResponse<String> send(int port, String method, String path, String body, Identity client)
            throws IOException, InterruptedException {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .sslContext(TestPki.clientContext(client))
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("https://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}

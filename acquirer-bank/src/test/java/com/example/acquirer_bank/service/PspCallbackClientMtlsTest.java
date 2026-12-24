package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.PspProperties;
import com.example.acquirer_bank.dto.BankCallback;
import com.example.acquirer_bank.dto.PaymentStatus;
import com.example.acquirer_bank.security.CaNameConstraints;
import com.example.acquirer_bank.security.MtlsClientContext;
import com.example.acquirer_bank.support.TestPki;
import com.example.acquirer_bank.support.TestPki.Identity;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslStoreBundle;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.example.acquirer_bank.support.TestPki.PKI;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Callback banke ka PSP-u preko mTLS-a. PSP glumi WireMock sa HTTPS-om i obaveznim klijentskim
 * sertifikatom ({@code needClientAuth}), pa primljen zahtev znači da je banka poslala svoj sertifikat.
 * Klijent se zove direktno (bez Spring proxy-ja), pa {@code send} radi sinhrono.
 */
class PspCallbackClientMtlsTest {

    private static final String PATH = "/card/callbacks/bank";

    private WireMockServer psp;

    @AfterEach
    void stop() {
        if (psp != null) {
            psp.stop();
        }
    }

    @Test
    void callbackIsDeliveredWithBankCertificate() {
        startPsp(PKI.plugin());

        client(PKI.bank()).send(callback());

        psp.verify(1, postRequestedFor(urlEqualTo(PATH)));
    }

    @Test
    void callbackWithoutClientCertificateIsRefusedByPsp() {
        startPsp(PKI.plugin());

        client(null).send(callback());

        psp.verify(0, postRequestedFor(urlEqualTo(PATH)));
    }

    @Test
    void pspWithCertificateFromOtherCaIsNotTrusted() {
        startPsp(PKI.foreign());

        client(PKI.bank()).send(callback());

        psp.verify(0, postRequestedFor(urlEqualTo(PATH)));
    }

    @Test
    void pspCertificateOutsideCaNameConstraintsIsRejected() {
        // naš CA i SAN sadrži localhost (ime hosta se poklapa), ali i evil.example.com,
        // koje je van nameConstraints; JDK bi ga sam prihvatio
        startPsp(PKI.evilServer());

        client(PKI.bank()).send(callback());

        psp.verify(0, postRequestedFor(urlEqualTo(PATH)));
    }

    @Test
    void plainHttpCallbackUrlIsRefusedWithMtls() {
        PspProperties properties = new PspProperties("http://localhost:9083" + PATH, "http://localhost:8083/card/return",
                1, Duration.ofMillis(10), Duration.ofSeconds(2));

        assertThatThrownBy(() -> new PspCallbackClient(properties, mtlsContext(PKI.bank())))
                .isInstanceOf(IllegalStateException.class);
    }

    private void startPsp(Identity serverIdentity) {
        psp = new WireMockServer(options()
                .httpDisabled(true)
                .dynamicHttpsPort()
                .keystorePath(serverIdentity.file().toString())
                .keystorePassword(TestPki.PASSWORD)
                .keyManagerPassword(TestPki.PASSWORD)
                .keystoreType("PKCS12")
                .needClientAuth(true)
                .trustStorePath(PKI.trustStoreFile().toString())
                .trustStorePassword(TestPki.PASSWORD)
                .trustStoreType("PKCS12"));
        psp.start();
        psp.stubFor(post(urlEqualTo(PATH)).willReturn(aResponse().withStatus(200)));
    }

    private PspCallbackClient client(Identity bankIdentity) {
        PspProperties properties = new PspProperties("https://localhost:" + psp.httpsPort() + PATH,
                "http://localhost:8083/card/return", 1, Duration.ofMillis(10), Duration.ofSeconds(2));
        return new PspCallbackClient(properties, mtlsContext(bankIdentity));
    }

    private static MtlsClientContext mtlsContext(Identity identity) {
        SslBundle bundle = SslBundle.of(SslStoreBundle.of(
                identity == null ? null : identity.keyStore(), TestPki.PASSWORD, PKI.trustStore()));
        return MtlsClientContext.from(bundle, CaNameConstraints.fromTrustStore(PKI.trustStore()));
    }

    private static BankCallback callback() {
        return new BankCallback("BANK-MRC-PARKING-01", "000001", Instant.now(), UUID.randomUUID(),
                PaymentStatus.RESERVED, UUID.randomUUID(), Instant.now());
    }
}

package com.example.card_plugin.service.bank;

import com.example.card_plugin.config.BankProperties;
import com.example.card_plugin.security.CaNameConstraints;
import com.example.card_plugin.security.MtlsClientContext;
import com.example.card_plugin.support.TestPki;
import com.example.card_plugin.support.TestPki.Identity;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslStoreBundle;

import java.time.Duration;
import java.time.Instant;

import static com.example.card_plugin.support.TestPki.PKI;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pozivi banci preko mTLS-a. Banku glumi WireMock sa HTTPS-om i obaveznim klijentskim
 * sertifikatom ({@code needClientAuth}), pa odgovor znači da je plugin poslao svoj sertifikat.
 */
class BankClientMtlsTest {

    private static final String STATUS_PATH = "/bank/api/transactions";

    private WireMockServer bank;

    @AfterEach
    void stop() {
        if (bank != null) {
            bank.stop();
        }
    }

    @Test
    void requestIsSentWithPluginCertificate() {
        startBank(PKI.bank());

        // 404 od banke = "ne zna za zahtev"; bitno je da je zahtev prošao mTLS
        assertThat(client(PKI.plugin()).getTransactionStatus("BANK-MRC-PARKING-01", "000001", Instant.now()))
                .isEmpty();
        bank.verify(1, getRequestedFor(urlPathEqualTo(STATUS_PATH)));
    }

    @Test
    void requestWithoutClientCertificateIsRefusedByBank() {
        startBank(PKI.bank());

        assertThatThrownBy(() -> client(null).getTransactionStatus("BANK-MRC-PARKING-01", "000001", Instant.now()))
                .isInstanceOf(BankUnavailableException.class);
        bank.verify(0, getRequestedFor(urlPathEqualTo(STATUS_PATH)));
    }

    @Test
    void bankWithCertificateFromOtherCaIsNotTrusted() {
        startBank(PKI.foreign());

        assertThatThrownBy(() -> client(PKI.plugin()).getTransactionStatus("BANK-MRC-PARKING-01", "000001",
                Instant.now())).isInstanceOf(BankUnavailableException.class)
                .rootCause().hasMessageContaining("certification path");
        bank.verify(0, getRequestedFor(urlPathEqualTo(STATUS_PATH)));
    }

    @Test
    void bankCertificateOutsideCaNameConstraintsIsRejected() {
        // naš CA i SAN sadrži localhost (ime hosta se poklapa), ali i evil.example.com,
        // koje je van nameConstraints; JDK bi ga sam prihvatio
        startBank(PKI.evilServer());

        assertThatThrownBy(() -> client(PKI.plugin()).getTransactionStatus("BANK-MRC-PARKING-01", "000001",
                Instant.now())).isInstanceOf(BankUnavailableException.class)
                .rootCause().hasMessageContaining("van ograničenja");
        bank.verify(0, getRequestedFor(urlPathEqualTo(STATUS_PATH)));
    }

    @Test
    void plainHttpBankUrlIsRefusedWithMtls() {
        BankProperties properties = new BankProperties("http://localhost:9082", Duration.ofSeconds(1),
                Duration.ofSeconds(1));

        assertThatThrownBy(() -> new BankClient(properties, mtlsContext(PKI.plugin())))
                .isInstanceOf(IllegalStateException.class);
    }

    private void startBank(Identity serverIdentity) {
        bank = new WireMockServer(options()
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
        bank.start();
        bank.stubFor(get(urlPathEqualTo(STATUS_PATH)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"status\":404,\"message\":\"Transakcija nije pronađena\"}")));
    }

    private BankClient client(Identity pluginIdentity) {
        BankProperties properties = new BankProperties("https://localhost:" + bank.httpsPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(2));
        return new BankClient(properties, mtlsContext(pluginIdentity));
    }

    private static MtlsClientContext mtlsContext(Identity identity) {
        SslBundle bundle = SslBundle.of(SslStoreBundle.of(
                identity == null ? null : identity.keyStore(), TestPki.PASSWORD, PKI.trustStore()));
        return MtlsClientContext.from(bundle, CaNameConstraints.fromTrustStore(PKI.trustStore()));
    }
}

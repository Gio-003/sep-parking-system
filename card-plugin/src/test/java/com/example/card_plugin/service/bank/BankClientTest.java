package com.example.card_plugin.service.bank;

import com.example.card_plugin.dto.bank.BankPaymentStatus;
import com.example.card_plugin.dto.bank.BankTransactionStatus;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.WireMockServers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Upit za status u banci (koristi ga callback, povratak kupca i reconciler). */
class BankClientTest extends ApiTestBase {

    private static final Instant PSP_TS = Instant.parse("2026-12-02T10:00:00.123456Z");

    @Autowired
    private BankClient bankClient;

    @Test
    void citaStatusISaljeParametreUpita() {
        UUID paymentId = UUID.randomUUID();
        UUID gtid = UUID.randomUUID();
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(aResponse()
                .withStatus(200).withHeader("Content-Type", "application/json")
                .withBody("""
                        {"paymentId":"%s","merchantId":"BANK-MRC-PARKING-01","stan":"000042",
                         "pspTimestamp":"2026-12-02T10:00:00.123456Z","amount":250.00,"currency":"RSD",
                         "status":"RESERVED","globalTransactionId":"%s",
                         "acquirerTimestamp":"2026-12-02T10:01:05.5Z"}
                        """.formatted(paymentId, gtid))));

        Optional<BankTransactionStatus> status =
                bankClient.getTransactionStatus("BANK-MRC-PARKING-01", "000042", PSP_TS);

        assertThat(status).get().satisfies(s -> {
            assertThat(s.status()).isEqualTo(BankPaymentStatus.RESERVED);
            assertThat(s.paymentId()).isEqualTo(paymentId);
            assertThat(s.globalTransactionId()).isEqualTo(gtid);
            assertThat(s.acquirerTimestamp()).isEqualTo(Instant.parse("2026-12-02T10:01:05.5Z"));
        });
        WireMockServers.BANK.verify(getRequestedFor(urlPathEqualTo(BANK_STATUS_PATH))
                .withQueryParam("merchantId", equalTo("BANK-MRC-PARKING-01"))
                .withQueryParam("stan", equalTo("000042"))
                .withQueryParam("pspTimestamp", equalTo("2026-12-02T10:00:00.123456Z")));
    }

    @Test
    void nepoznatZahtevJePrazno() {
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(bankError(404, "Ne postoji")));
        assertThat(bankClient.getTransactionStatus("BANK-MRC-PARKING-01", "000001", PSP_TS)).isEmpty();
    }

    @Test
    void greskaBankeJeNedostupnost() {
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(aResponse().withStatus(500)));
        assertThatThrownBy(() -> bankClient.getTransactionStatus("BANK-MRC-PARKING-01", "000001", PSP_TS))
                .isInstanceOf(BankUnavailableException.class);

        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(aResponse()
                .withStatus(200).withHeader("Content-Type", "application/json").withBody("{\"status\":null}")));
        assertThatThrownBy(() -> bankClient.getTransactionStatus("BANK-MRC-PARKING-01", "000001", PSP_TS))
                .isInstanceOf(BankUnavailableException.class);
    }

    @Test
    void bankaNedostupnaJeNedostupnost() {
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(aResponse()
                .withFault(com.github.tomakehurst.wiremock.http.Fault.CONNECTION_RESET_BY_PEER)));
        assertThatThrownBy(() -> bankClient.getTransactionStatus("BANK-MRC-PARKING-01", "000001", PSP_TS))
                .isInstanceOf(BankUnavailableException.class);
    }

    @Test
    void ostali4xxJeOdbijanje() {
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(bankError(400, "Neispravan parametar")));
        assertThatThrownBy(() -> bankClient.getTransactionStatus("BANK-MRC-PARKING-01", "x", PSP_TS))
                .isInstanceOf(BankRejectedException.class)
                .satisfies(e -> assertThat(((BankRejectedException) e).getBankMessage()).isEqualTo("Neispravan parametar"));
    }
}

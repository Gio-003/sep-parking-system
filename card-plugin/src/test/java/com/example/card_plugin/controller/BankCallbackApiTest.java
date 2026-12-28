package com.example.card_plugin.controller;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.model.CoreNotifyResult;
import com.example.card_plugin.security.InternalTokenFilter;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.WireMockServers;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BankCallbackApiTest extends ApiTestBase {

    @Test
    void callbackPotvrdjenUpitomBankeUpisujeStatusIJavljaCoreu() throws Exception {
        CardPayment p = initPending("250.00");
        stubBankStatus(p, "RESERVED");
        stubCoreAccepts();

        callback(p, "RESERVED").andExpect(status().isOk());

        CardPayment stored = reload(p);
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.SUCCESS);
        assertThat(stored.getGlobalTransactionId()).isEqualTo(GTID);
        assertThat(stored.getAcquirerTimestamp()).isEqualTo(Instant.parse("2026-12-02T10:05:00Z"));
        assertThat(stored.getCoreNotifiedAt()).isNotNull();
        assertThat(stored.getCoreNotifyResult()).isEqualTo(CoreNotifyResult.ACCEPTED);
        assertThat(stored.getCoreNotifyAttempts()).isEqualTo(1);

        WireMockServers.BANK.verify(1, getRequestedFor(urlPathEqualTo(BANK_STATUS_PATH)));
        LoggedRequest core = singleCoreCall(p);
        assertThat(core.getHeader(InternalTokenFilter.HEADER)).isEqualTo(TOKEN);
        String body = core.getBodyAsString();
        assertThat((String) JsonPath.read(body, "$.method")).isEqualTo("CARD");
        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("SUCCESS");
        assertThat((String) JsonPath.read(body, "$.paymentId")).isEqualTo(p.getPaymentId().toString());
        assertThat((String) JsonPath.read(body, "$.stan")).isEqualTo(p.getStan());
        assertThat((String) JsonPath.read(body, "$.pspTimestamp")).isEqualTo("2026-12-02T10:00:00Z");
        assertThat((String) JsonPath.read(body, "$.globalTransactionId")).isEqualTo(GTID.toString());
        assertThat((String) JsonPath.read(body, "$.acquirerTimestamp")).isEqualTo("2026-12-02T10:05:00Z");
    }

    @ParameterizedTest
    @CsvSource({"RESERVED,SUCCESS", "DECLINED,FAILED", "ERROR,ERROR", "EXPIRED,EXPIRED", "REFUNDED,REFUNDED"})
    void mapiranjeStatusaBankeNaStatusZaCore(String bankStatus, CardPaymentStatus expected) throws Exception {
        CardPayment p = initPending("100.00");
        stubBankStatus(p, bankStatus);
        stubCoreAccepts();

        callback(p, bankStatus).andExpect(status().isOk());

        assertThat(reload(p).getStatus()).isEqualTo(expected);
        assertThat((String) JsonPath.read(singleCoreCall(p).getBodyAsString(), "$.status"))
                .isEqualTo(expected.name());
        if (expected == CardPaymentStatus.EXPIRED) {
            assertThat((Object) JsonPath.read(singleCoreCall(p).getBodyAsString(), "$.globalTransactionId")).isNull();
        }
    }

    @Test
    void lazniCallbackNeMenjaIshod_vaziOnoStoKazeBanka() throws Exception {
        CardPayment p = initPending("250.00");
        stubBankStatus(p, "DECLINED");
        stubCoreAccepts();

        callback(p, "RESERVED").andExpect(status().isOk());

        assertThat(reload(p).getStatus()).isEqualTo(CardPaymentStatus.FAILED);
        assertThat((String) JsonPath.read(singleCoreCall(p).getBodyAsString(), "$.status")).isEqualTo("FAILED");
    }

    @Test
    void akoBankaJosNemaIshodStatusOstajePending() throws Exception {
        CardPayment p = initPending("250.00");
        stubBankStatus(p, "PENDING");

        callback(p, "RESERVED").andExpect(status().isOk());

        assertThat(reload(p).getStatus()).isEqualTo(CardPaymentStatus.PENDING);
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathMatching(".*")));
    }

    @Test
    void ponovljenCallbackPosleSuccessPitaBankuAliNeVracaIshod() throws Exception {
        CardPayment p = initPending("250.00");
        stubBankStatus(p, "RESERVED");
        stubCoreAccepts();
        callback(p, "RESERVED").andExpect(status().isOk());

        callback(p, "RESERVED").andExpect(status().isOk());
        callback(p, "DECLINED").andExpect(status().isOk());

        assertThat(reload(p).getStatus()).isEqualTo(CardPaymentStatus.SUCCESS);
        // SUCCESS se i dalje pita zbog refundacije; RESERVED/DECLINED ne menjaju SUCCESS
        WireMockServers.BANK.verify(3, getRequestedFor(urlPathEqualTo(BANK_STATUS_PATH)));
        singleCoreCall(p);
    }

    @Test
    void nepoznatZahtevIliDrugiPaymentIdJe404() throws Exception {
        CardPayment p = initPending("250.00");

        callback(p.getAcquirerMerchantId(), "999999", p.getPspTimestamp(), p.getPaymentId(), "RESERVED")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Plaćanje nije pronađeno"));
        callback(p.getAcquirerMerchantId(), p.getStan(), p.getPspTimestamp().plusMillis(1), p.getPaymentId(), "RESERVED")
                .andExpect(status().isNotFound());
        callback(p.getAcquirerMerchantId(), p.getStan(), p.getPspTimestamp(), UUID.randomUUID(), "RESERVED")
                .andExpect(status().isNotFound());

        WireMockServers.BANK.verify(0, getRequestedFor(urlPathEqualTo(BANK_STATUS_PATH)));
        assertThat(reload(p).getStatus()).isEqualTo(CardPaymentStatus.PENDING);
    }

    @Test
    void callbackBezKljucaJe400() throws Exception {
        mockMvc.perform(post("/card/callbacks/bank").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stan\":\"000001\",\"status\":\"RESERVED\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/card/callbacks/bank").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"merchantId\":\"M\",\"stan\":\"1\",\"pspTimestamp\":\"2026-12-02T10:00:00Z\",\"status\":\"NEPOSTOJI\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bankaNedostupnaPriProveriJe503IStatusOstaje() throws Exception {
        CardPayment p = initPending("250.00");
        WireMockServers.BANK.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathEqualTo(BANK_STATUS_PATH))
                .willReturn(aResponse().withStatus(500)));

        callback(p, "RESERVED").andExpect(status().isServiceUnavailable());

        assertThat(reload(p).getStatus()).isEqualTo(CardPaymentStatus.PENDING);
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathMatching(".*")));
    }

    @Test
    void odgovorBankeKojiSeNePoklapaSeNeUpisuje() throws Exception {
        CardPayment p = initPending("250.00");
        CardPayment drugiIznos = CardPayment.builder().paymentId(p.getPaymentId())
                .acquirerMerchantId(p.getAcquirerMerchantId()).stan(p.getStan()).pspTimestamp(p.getPspTimestamp())
                .amount(new java.math.BigDecimal("1.00")).currency(p.getCurrency()).build();
        stubBankStatus(drugiIznos, "RESERVED");

        callback(p, "RESERVED").andExpect(status().isOk());

        assertThat(reload(p).getStatus()).isEqualTo(CardPaymentStatus.PENDING);
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathMatching(".*")));
    }

    private ResultActions callback(CardPayment p, String status) throws Exception {
        return callback(p.getAcquirerMerchantId(), p.getStan(), p.getPspTimestamp(), p.getPaymentId(), status);
    }

    private ResultActions callback(String merchantId, String stan, Instant pspTimestamp, UUID paymentId,
                                   String status) throws Exception {
        return mockMvc.perform(post("/card/callbacks/bank").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"merchantId":"%s","stan":"%s","pspTimestamp":"%s","paymentId":"%s","status":"%s",
                         "globalTransactionId":"%s","acquirerTimestamp":"2026-12-02T10:05:00Z"}
                        """.formatted(merchantId, stan, pspTimestamp, paymentId, status, UUID.randomUUID())));
    }

    private CardPayment reload(CardPayment p) {
        return repository.findById(p.getId()).orElseThrow();
    }

    private static LoggedRequest singleCoreCall(CardPayment p) {
        List<LoggedRequest> calls = WireMockServers.CORE.findAll(
                postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
        assertThat(calls).hasSize(1);
        return calls.get(0);
    }
}

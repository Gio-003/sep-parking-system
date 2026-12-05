package com.example.card_plugin.controller;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.model.CoreNotifyResult;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.WireMockServers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** (c) Povratak kupca posle forme banke. */
class ReturnApiTest extends ApiTestBase {

    @Test
    void statusIzUrlaSeIgnorise_vaziStatusIzBankeICoreGaZnaPrePreusmerenja() throws Exception {
        CardPayment p = initPending("250.00");
        stubBankStatus(p, "DECLINED");
        stubCoreAccepts();

        customerReturn(p.getPaymentId().toString(), "RESERVED")
                .andExpect(status().isFound())
                .andExpect(header().string("Location",
                        "http://psp.test/api/v1/transactions/" + p.getPspTransactionId() + "/return"));

        CardPayment stored = repository.findById(p.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.FAILED);
        assertThat(stored.getCoreNotifyResult()).isEqualTo(CoreNotifyResult.ACCEPTED);
        String coreBody = WireMockServers.CORE.findAll(postRequestedFor(
                urlPathEqualTo(coreStatusPath(p.getPspTransactionId())))).get(0).getBodyAsString();
        assertThat((String) JsonPath.read(coreBody, "$.status")).isEqualTo("FAILED");
    }

    @Test
    void akoJeCallbackVecUpisaoStatusBankaSeNePitaPonovo() throws Exception {
        CardPayment p = initPending("250.00");
        repository.applyFinalStatus(p.getId(), CardPaymentStatus.SUCCESS, p.getPaymentId(), GTID,
                Instant.parse("2026-12-02T10:05:00Z"), clock.instant());
        repository.markCoreNotified(p.getId(), CoreNotifyResult.ACCEPTED, clock.instant());

        customerReturn(p.getPaymentId().toString(), "DECLINED").andExpect(status().isFound());

        WireMockServers.BANK.verify(0, getRequestedFor(urlPathMatching(".*")));
        WireMockServers.CORE.verify(0, postRequestedFor(urlPathMatching(".*")));
    }

    @Test
    void zavrsenStatusKojiCoreJosNijePotvrdioSeSaljeJednomPrePreusmerenja() throws Exception {
        CardPayment p = initPending("250.00");
        repository.applyFinalStatus(p.getId(), CardPaymentStatus.SUCCESS, p.getPaymentId(), GTID,
                Instant.parse("2026-12-02T10:05:00Z"), clock.instant());
        stubCoreAccepts();

        customerReturn(p.getPaymentId().toString(), "RESERVED").andExpect(status().isFound());

        WireMockServers.CORE.verify(1, postRequestedFor(urlPathEqualTo(coreStatusPath(p.getPspTransactionId()))));
        assertThat(repository.findById(p.getId()).orElseThrow().getCoreNotifiedAt()).isNotNull();
    }

    @Test
    void bankaJosNemaIshodIliNijeDostupna_kupacIpakIdeNaCore() throws Exception {
        CardPayment pending = initPending("250.00");
        stubBankStatus(pending, "PENDING");
        customerReturn(pending.getPaymentId().toString(), "RESERVED").andExpect(status().isFound());
        assertThat(repository.findStatus(pending.getPspTransactionId())).contains(CardPaymentStatus.PENDING);

        CardPayment down = initPending("100.00");
        WireMockServers.BANK.stubFor(get(urlPathEqualTo(BANK_STATUS_PATH)).willReturn(aResponse().withStatus(503)));
        customerReturn(down.getPaymentId().toString(), "RESERVED")
                .andExpect(status().isFound())
                .andExpect(header().string("Location", containsString(down.getPspTransactionId().toString())));
        assertThat(repository.findStatus(down.getPspTransactionId())).contains(CardPaymentStatus.PENDING);

        WireMockServers.CORE.verify(0, postRequestedFor(urlPathMatching(".*")));
    }

    @Test
    void nepoznatIliNeispravanPaymentIdJeStranica404BezPreusmerenja() throws Exception {
        String injected = "<script>alert(1)</script>";
        for (String paymentId : new String[]{UUID.randomUUID().toString(), "nije-uuid", injected}) {
            customerReturn(paymentId, "RESERVED")
                    .andExpect(status().isNotFound())
                    .andExpect(header().doesNotExist("Location"))
                    .andExpect(content().contentTypeCompatibleWith("text/html"))
                    .andExpect(content().string(containsString("Plaćanje nije pronađeno")))
                    .andExpect(content().string(not(containsString(injected))));
        }
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/card/return"))
                .andExpect(status().isNotFound());
    }

    private ResultActions customerReturn(String paymentId, String status) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/card/return").param("paymentId", paymentId).param("status", status));
    }
}

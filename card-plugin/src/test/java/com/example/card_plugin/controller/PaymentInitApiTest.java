package com.example.card_plugin.controller;

import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.support.ApiTestBase;
import com.example.card_plugin.support.TestPayments;
import com.example.card_plugin.support.WireMockServers;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentInitApiTest extends ApiTestBase {

    @Test
    void novInitTraziFormuOdBankeIVraca201() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        UUID paymentId = stubBankCreates(201);

        postInit(initJson(pspTransactionId, "250.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pspTransactionId").value(pspTransactionId.toString()))
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.paymentUrl").value(PAYMENT_URL_BASE + paymentId))
                .andExpect(jsonPath("$.stan").value(org.hamcrest.Matchers.matchesPattern("\\d{6}")))
                .andExpect(jsonPath("$.pspTimestamp").value("2026-12-02T10:00:00Z"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-02T10:15:00Z"));

        String bankBody = singleBankCreate().getBodyAsString();
        assertThat((String) JsonPath.read(bankBody, "$.merchantId")).isEqualTo(TestPayments.ACQUIRER_MERCHANT_ID);
        assertThat(new BigDecimal(JsonPath.read(bankBody, "$.amount").toString())).isEqualByComparingTo("250.00");
        assertThat((String) JsonPath.read(bankBody, "$.currency")).isEqualTo("RSD");
        assertThat((String) JsonPath.read(bankBody, "$.stan")).matches("\\d{6}");
        assertThat((String) JsonPath.read(bankBody, "$.pspTimestamp")).isEqualTo("2026-12-02T10:00:00Z");

        CardPayment stored = repository.findByPspTransactionId(pspTransactionId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.PENDING);
        assertThat(stored.getPaymentId()).isEqualTo(paymentId);
        assertThat(stored.getPspMerchantId()).isEqualTo(TestPayments.PSP_MERCHANT_ID);
        assertThat(stored.getCoreNotifiedAt()).isNull();
    }

    @Test
    void ponovljenInitVraca200IstuFormuBezNovogPozivaBanci() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        UUID paymentId = stubBankCreates(201);
        String first = postInit(initJson(pspTransactionId, "250.00"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        clock.advance(Duration.ofSeconds(30));
        String second = postInit(initJson(pspTransactionId, "250")) // isti iznos, drugačiji zapis
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        WireMockServers.BANK.verify(1, postRequestedFor(urlPathEqualTo(BANK_CREATE_PATH)));
    }

    @Test
    void posleNedostupneBankePonovljenInitSaljeIstiStanITimestamp() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        stubBankCreate(aResponse().withStatus(503));

        postInit(initJson(pspTransactionId, "99.90"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("Banka trenutno nije dostupna"));
        assertThat(repository.findStatus(pspTransactionId)).contains(CardPaymentStatus.INITIATED);

        WireMockServers.BANK.resetAll();
        UUID paymentId = stubBankCreates(200); // banka: isti ključ, ista forma
        clock.advance(Duration.ofSeconds(10));
        postInit(initJson(pspTransactionId, "99.90"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.pspTimestamp").value("2026-12-02T10:00:00Z"));

        CardPayment stored = repository.findByPspTransactionId(pspTransactionId).orElseThrow();
        String bankBody = singleBankCreate().getBodyAsString();
        assertThat((String) JsonPath.read(bankBody, "$.stan")).isEqualTo(stored.getStan());
        assertThat((String) JsonPath.read(bankBody, "$.pspTimestamp")).isEqualTo("2026-12-02T10:00:00Z");
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.PENDING);
    }

    @Test
    void timeoutBankeJe502() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        stubBankCreate(aResponse().withStatus(201).withFixedDelay(1500));

        postInit(initJson(pspTransactionId, "10.00")).andExpect(status().isBadGateway());
        assertThat(repository.findStatus(pspTransactionId)).contains(CardPaymentStatus.INITIATED);
    }

    @Test
    void neispravanOdgovorBankeJe502() throws Exception {
        stubBankCreate(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                .withBody("{\"paymentId\":\"nije-uuid\"}"));
        postInit(initJson(UUID.randomUUID(), "10.00")).andExpect(status().isBadGateway());

        stubBankCreate(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                .withBody("{}"));
        postInit(initJson(UUID.randomUUID(), "10.00")).andExpect(status().isBadGateway());
    }

    @Test
    void istiPspTransactionIdSaDrugacijimPodacimaJe409() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        stubBankCreates(201);
        postInit(initJson(pspTransactionId, "250.00")).andExpect(status().isCreated());

        postInit(initJson(pspTransactionId, "250.01")).andExpect(status().isConflict());
        postInit(initJson(pspTransactionId, "250.00", "EUR", TestPayments.ACQUIRER_MERCHANT_ID))
                .andExpect(status().isConflict());
        postInit(initJson(pspTransactionId, "250.00", "RSD", "BANK-MRC-DRUGI"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(
                        "Isti pspTransactionId je već poslat sa drugačijim iznosom, valutom ili prodavcem"));
        WireMockServers.BANK.verify(1, postRequestedFor(urlPathEqualTo(BANK_CREATE_PATH)));
    }

    @Test
    void nepoznatProdavacUBanciJe422IRedIdeUError() throws Exception {
        UUID pspTransactionId = UUID.randomUUID();
        stubBankCreate(bankError(404, "Nepoznat prodavac"));

        postInit(initJson(pspTransactionId, "250.00", "RSD", "BANK-MRC-NEPOSTOJI"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value("Banka ne poznaje prodavca (config.acquirerMerchantId)"));

        CardPayment stored = repository.findByPspTransactionId(pspTransactionId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CardPaymentStatus.ERROR);
        assertThat(stored.getCoreNotifiedAt()).as("Core je saznao iz odgovora na init").isNotNull();

        postInit(initJson(pspTransactionId, "250.00", "RSD", "BANK-MRC-NEPOSTOJI"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Plaćanje je već završeno sa statusom ERROR"));
        WireMockServers.BANK.verify(1, postRequestedFor(urlPathEqualTo(BANK_CREATE_PATH)));
    }

    @Test
    void bankaOdbijaValutuJe400SaPorukomBanke() throws Exception {
        stubBankCreate(bankError(400, "Valuta nije podržana"));

        postInit(initJson(UUID.randomUUID(), "10.00", "GBP", TestPayments.ACQUIRER_MERCHANT_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Banka je odbila zahtev: Valuta nije podržana"));
    }

    @Test
    void neocekivan4xxBankeJe502() throws Exception {
        stubBankCreate(bankError(409, "Konflikt"));
        postInit(initJson(UUID.randomUUID(), "10.00")).andExpect(status().isBadGateway());
    }

    @Test
    void neispravanZahtevJe400BezPozivaBanci() throws Exception {
        postInit(initJson(UUID.randomUUID(), "0")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
        postInit(initJson(UUID.randomUUID(), "10.001")).andExpect(status().isBadRequest());
        postInit(initJson(UUID.randomUUID(), "10.00", "rsd", TestPayments.ACQUIRER_MERCHANT_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("currency"));
        postInit(initJson(UUID.randomUUID(), "10.00", "RSD", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("config.acquirerMerchantId"));
        postInit("""
                {"pspTransactionId":"%s","pspMerchantId":"MRC-1","amount":10,"currency":"RSD"}
                """.formatted(UUID.randomUUID()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("config"));
        postInit("{\"pspTransactionId\":\"nije-uuid\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Neispravan format zahteva"));

        WireMockServers.BANK.verify(0, postRequestedFor(urlPathEqualTo(BANK_CREATE_PATH)));
    }

    private static LoggedRequest singleBankCreate() {
        List<LoggedRequest> requests = WireMockServers.BANK.findAll(postRequestedFor(urlPathEqualTo(BANK_CREATE_PATH)));
        assertThat(requests).hasSize(1);
        return requests.get(0);
    }
}

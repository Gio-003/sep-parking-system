package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.model.PaymentRequestStatus;
import com.example.acquirer_bank.support.ApiTestBase;
import com.example.acquirer_bank.support.TestCards;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /bank/api/payment-requests i GET /bank/api/transactions (status). */
class PaymentRequestApiTest extends ApiTestBase {

    // --- kreiranje ---

    @Test
    void createReturnsPaymentIdUrlAndExpiryIn15Minutes() throws Exception {
        String body = postCreate(createJson(MERCHANT_ID, "250.00", "RSD", nextStan(), clock.instant()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expiresAt").value(clock.instant().plus(Duration.ofMinutes(15)).toString()))
                .andReturn().getResponse().getContentAsString();

        UUID paymentId = UUID.fromString(JsonPath.read(body, "$.paymentId"));
        assertThat((String) JsonPath.read(body, "$.paymentUrl"))
                .isEqualTo("http://localhost:4201/pay/" + paymentId);
        PaymentRequest saved = paymentRequestRepository.findByPaymentId(paymentId).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(PaymentRequestStatus.CREATED);
        assertThat(saved.isAttemptUsed()).isFalse();
        assertThat(saved.getAmount()).isEqualByComparingTo("250.00");
    }

    @Test
    void repeatedIdenticalRequestReturnsSamePaymentId() throws Exception {
        String json = createJson(MERCHANT_ID, "99.90", "RSD", nextStan(), clock.instant());
        String first = postCreate(json).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String second = postCreate(json).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(second, "$.paymentId")).isEqualTo(JsonPath.read(first, "$.paymentId"));
    }

    @Test
    void sameKeyWithDifferentAmountIsConflict() throws Exception {
        String stan = nextStan();
        postCreate(createJson(MERCHANT_ID, "100.00", "RSD", stan, clock.instant())).andExpect(status().isCreated());

        postCreate(createJson(MERCHANT_ID, "100.01", "RSD", stan, clock.instant()))
                .andExpect(status().isConflict());
        postCreate(createJson(MERCHANT_ID, "100.00", "EUR", stan, clock.instant()))
                .andExpect(status().isConflict());
    }

    @Test
    void unknownMerchantIsNotFound() throws Exception {
        postCreate(createJson("NEPOSTOJECI", "100.00", "RSD", nextStan(), clock.instant()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Nepoznat MERCHANT_ID"));
    }

    @Test
    void unsupportedCurrencyIsRejectedAtCreation() throws Exception {
        postCreate(createJson(MERCHANT_ID, "100.00", "JPY", nextStan(), clock.instant()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidFieldsAreReportedWithoutValues() throws Exception {
        postCreate(createJson(MERCHANT_ID, "0", "rsd", "12AB", clock.instant()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("amount", "currency", "stan")))
                .andExpect(jsonPath("$.fieldErrors[*].message", everyItem(not(containsString("12AB")))));

        postCreate(createJson(MERCHANT_ID, "10.001", "RSD", nextStan(), clock.instant()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
    }

    // --- status ---

    private org.springframework.test.web.servlet.ResultActions getStatus(String stan, Instant pspTimestamp)
            throws Exception {
        return mockMvc.perform(get("/bank/api/transactions")
                .param("merchantId", MERCHANT_ID)
                .param("stan", stan)
                .param("pspTimestamp", pspTimestamp.toString()));
    }

    @Test
    void statusIsPendingThenExpiredAfterTtl() throws Exception {
        String stan = nextStan();
        Instant ts = clock.instant();
        postCreate(createJson(MERCHANT_ID, "100.00", "RSD", stan, ts)).andExpect(status().isCreated());

        getStatus(stan, ts).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.globalTransactionId").value(nullValue()));

        clock.advance(Duration.ofMinutes(15));
        getStatus(stan, ts).andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    void statusAfterSuccessfulPaymentIsReservedWithGlobalTransactionId() throws Exception {
        String stan = nextStan();
        Instant ts = clock.instant();
        String body = postCreate(createJson(MERCHANT_ID, "100.00", "RSD", stan, ts))
                .andReturn().getResponse().getContentAsString();
        UUID paymentId = UUID.fromString(JsonPath.read(body, "$.paymentId"));
        paySeedCard(paymentId, TestCards.PETAR_VISA, 12, 2029).andExpect(jsonPath("$.status").value("RESERVED"));

        getStatus(stan, ts)
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.globalTransactionId").value(notNullValue()))
                .andExpect(jsonPath("$.acquirerTimestamp").value(notNullValue()));
    }

    @Test
    void usedAttemptWithoutOutcomeIsPendingFor2MinutesThenError() throws Exception {
        String stan = nextStan();
        Instant ts = clock.instant();
        String body = postCreate(createJson(MERCHANT_ID, "100.00", "RSD", stan, ts))
                .andReturn().getResponse().getContentAsString();
        UUID paymentId = UUID.fromString(JsonPath.read(body, "$.paymentId"));

        // pokušaj je potrošen, ali obrada nikad nije upisala BankTransaction (npr. pad servera)
        assertThat(paymentRequestRepository.claimAttempt(paymentId, clock.instant())).isTrue();

        clock.advance(Duration.ofSeconds(119));
        getStatus(stan, ts).andExpect(jsonPath("$.status").value("PENDING"));

        clock.advance(Duration.ofSeconds(1));
        getStatus(stan, ts).andExpect(jsonPath("$.status").value("ERROR"));
    }

    @Test
    void statusLookupMatchesTimestampWithNanoseconds() throws Exception {
        // Postgres čuva mikrosekunde; banka skraćuje i pri upisu i pri upitu
        String stan = nextStan();
        Instant ts = Instant.parse("2026-12-02T09:59:59.123456789Z");
        postCreate(createJson(MERCHANT_ID, "100.00", "RSD", stan, ts)).andExpect(status().isCreated());

        getStatus(stan, ts).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void unknownTransactionIsNotFound() throws Exception {
        getStatus("999999999", clock.instant()).andExpect(status().isNotFound());
    }

    @Test
    void missingOrMalformedParametersAreBadRequest() throws Exception {
        mockMvc.perform(get("/bank/api/transactions").param("merchantId", MERCHANT_ID).param("stan", "1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/bank/api/transactions").param("merchantId", MERCHANT_ID).param("stan", "1")
                        .param("pspTimestamp", "juče"))
                .andExpect(status().isBadRequest());
    }
}

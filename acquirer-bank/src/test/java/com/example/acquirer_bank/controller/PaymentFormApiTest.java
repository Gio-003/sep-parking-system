package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.dto.BankCallback;
import com.example.acquirer_bank.dto.PaymentStatus;
import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.BankTransactionStatus;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.model.PaymentRequestStatus;
import com.example.acquirer_bank.support.ApiTestBase;
import com.example.acquirer_bank.support.TestCards;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET i POST /bank/pay/{paymentId}: prikaz forme, validacija, jedan pokušaj, ishod i callback. */
class PaymentFormApiTest extends ApiTestBase {

    private static final String PETAR = TestCards.PETAR_VISA;
    private static final String MARKO = TestCards.MARKO_VISA;

    private BankTransaction transactionOf(UUID paymentId) {
        PaymentRequest pr = paymentRequestRepository.findByPaymentId(paymentId).orElseThrow();
        return bankTransactionRepository.findByPaymentRequestId(pr.getId()).orElseThrow();
    }

    private PaymentRequest requestOf(UUID paymentId) {
        return paymentRequestRepository.findByPaymentId(paymentId).orElseThrow();
    }

    /** Rezervisano na računu vlasnika seed kartice (Petar ili Marko). */
    private BigDecimal reservedOf(String pan) {
        String owner = pan.equals(PETAR) ? "Petar Petrović" : "Marko Marković";
        return accountRepository.findAll().stream().filter(a -> a.getOwnerName().equals(owner))
                .findFirst().map(Account::getReservedAmount).orElseThrow();
    }

    private BankCallback lastCallback() {
        ArgumentCaptor<BankCallback> captor = ArgumentCaptor.forClass(BankCallback.class);
        verify(callbackClient, atLeastOnce()).send(captor.capture());
        return captor.getValue();
    }

    // --- GET forme ---

    @Test
    void formShowsAmountCurrencyAndMerchantName() throws Exception {
        UUID paymentId = createPayment("350.50", "RSD");

        getForm(paymentId).andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.amount").value(350.50))
                .andExpect(jsonPath("$.currency").value("RSD"))
                .andExpect(jsonPath("$.merchantName").value("Parking servis d.o.o."));
    }

    @Test
    void unknownPaymentIdIsNotFound() throws Exception {
        getForm(UUID.randomUUID()).andExpect(status().isNotFound());
        paySeedCard(UUID.randomUUID(), PETAR, 12, 2029).andExpect(status().isNotFound());
    }

    @Test
    void malformedPaymentIdIsBadRequest() throws Exception {
        mockMvc.perform(get("/bank/pay/nije-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void expiredFormIsGoneAndPspIsNotifiedOnce() throws Exception {
        UUID paymentId = createPayment("100.00", "RSD");
        clock.advance(Duration.ofMinutes(15));

        getForm(paymentId).andExpect(status().isGone())
                .andExpect(jsonPath("$.message").value("Rok za plaćanje je istekao"))
                .andExpect(jsonPath("$.redirectUrl", containsString("status=EXPIRED")));
        getForm(paymentId).andExpect(status().isGone());

        assertThat(requestOf(paymentId).getStatus()).isEqualTo(PaymentRequestStatus.EXPIRED);
        verify(callbackClient, times(1)).send(argThat(cb ->
                cb.paymentId().equals(paymentId) && cb.status() == PaymentStatus.EXPIRED
                        && cb.globalTransactionId() == null));
    }

    @Test
    void formIsValidUntilJustBeforeExpiry() throws Exception {
        UUID paymentId = createPayment("100.00", "RSD");
        clock.advance(Duration.ofMinutes(15).minusSeconds(1));

        getForm(paymentId).andExpect(status().isOk());
    }

    // --- uspešno plaćanje ---

    @Test
    void successfulPaymentReservesFundsAndNotifiesPsp() throws Exception {
        BigDecimal reservedBefore = reservedOf(PETAR);
        UUID paymentId = createPayment("1200.00", "RSD");

        paySeedCard(paymentId, PETAR, 12, 2029)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.message").value("Plaćanje je uspešno"))
                .andExpect(jsonPath("$.redirectUrl").value(
                        "http://localhost:8083/psp/payments/return?paymentId=" + paymentId + "&status=RESERVED"));

        BankTransaction tx = transactionOf(paymentId);
        assertThat(tx.getStatus()).isEqualTo(BankTransactionStatus.RESERVED);
        assertThat(tx.getOriginalAmount()).isEqualByComparingTo("1200.00");
        assertThat(tx.getOriginalCurrency()).isEqualTo("RSD");
        assertThat(tx.getAmountRsd()).isEqualByComparingTo("1200.00");
        assertThat(tx.getExchangeRate()).isEqualByComparingTo("1");
        assertThat(tx.getPanLast4()).isEqualTo("1111");
        assertThat(tx.getDeclineReason()).isNull();
        assertThat(tx.getAcquirerTimestamp()).isEqualTo(clock.instant());
        assertThat(reservedOf(PETAR)).isEqualByComparingTo(reservedBefore.add(new BigDecimal("1200.00")));

        PaymentRequest pr = requestOf(paymentId);
        assertThat(pr.isAttemptUsed()).isTrue();
        assertThat(pr.getStatus()).isEqualTo(PaymentRequestStatus.USED);
        assertThat(pr.getUsedAt()).isEqualTo(clock.instant());

        BankCallback cb = lastCallback();
        assertThat(cb.paymentId()).isEqualTo(paymentId);
        assertThat(cb.status()).isEqualTo(PaymentStatus.RESERVED);
        assertThat(cb.globalTransactionId()).isEqualTo(tx.getGlobalTransactionId());
        assertThat(cb.acquirerTimestamp()).isEqualTo(tx.getAcquirerTimestamp());
        assertThat(cb.stan()).isEqualTo(pr.getStan());
        assertThat(cb.merchantId()).isEqualTo(MERCHANT_ID);
    }

    @Test
    void foreignCurrencyIsConvertedAndRateIsStored() throws Exception {
        BigDecimal reservedBefore = reservedOf(PETAR);
        UUID paymentId = createPayment("2.50", "EUR");

        paySeedCard(paymentId, PETAR, 12, 2029).andExpect(jsonPath("$.status").value("RESERVED"));

        BankTransaction tx = transactionOf(paymentId);
        assertThat(tx.getOriginalAmount()).isEqualByComparingTo("2.50");
        assertThat(tx.getOriginalCurrency()).isEqualTo("EUR");
        assertThat(tx.getExchangeRate()).isEqualByComparingTo("117.15");
        assertThat(tx.getAmountRsd()).isEqualByComparingTo("292.88"); // 2.50 * 117.15 = 292.875 -> HALF_UP
        assertThat(reservedOf(PETAR)).isEqualByComparingTo(reservedBefore.add(new BigDecimal("292.88")));
    }

    @Test
    void panWithSpacesIsAccepted() throws Exception {
        UUID paymentId = createPayment("10.00", "RSD");

        pay(paymentId, "4111 1111 1111 1111", cvvCalculator.compute(PETAR, 12, 2029), "Petar Petrović", "12/29")
                .andExpect(jsonPath("$.status").value("RESERVED"));
    }

    // --- jedan pokušaj ---

    @Test
    void secondAttemptIsRejectedAndDoesNotChargeAgain() throws Exception {
        UUID paymentId = createPayment("500.00", "RSD");
        paySeedCard(paymentId, PETAR, 12, 2029).andExpect(jsonPath("$.status").value("RESERVED"));
        BigDecimal reservedAfterFirst = reservedOf(PETAR);

        paySeedCard(paymentId, PETAR, 12, 2029)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message").value("Plaćanje je već pokušano"))
                .andExpect(jsonPath("$.redirectUrl", containsString("status=RESERVED")));

        assertThat(reservedOf(PETAR)).isEqualByComparingTo(reservedAfterFirst);
        assertThat(bankTransactionRepository.findAll())
                .filteredOn(t -> t.getPaymentRequest().getId().equals(requestOf(paymentId).getId()))
                .hasSize(1);
        verify(callbackClient, times(1)).send(any());
        getForm(paymentId).andExpect(status().isGone());
    }

    @Test
    void declinedAttemptAlsoUsesTheOnlyAttempt() throws Exception {
        UUID paymentId = createPayment("50.00", "RSD");
        pay(paymentId, PETAR, wrongCvv(PETAR, 12, 2029), "Petar Petrović", "12/29")
                .andExpect(jsonPath("$.status").value("DECLINED"));

        // ni ispravni podaci posle toga ne prolaze
        paySeedCard(paymentId, PETAR, 12, 2029).andExpect(status().isGone())
                .andExpect(jsonPath("$.redirectUrl", containsString("status=DECLINED")));
    }

    @Test
    void postOnExpiredFormIsGoneWithoutUsingAttempt() throws Exception {
        UUID paymentId = createPayment("50.00", "RSD");
        clock.advance(Duration.ofMinutes(20));

        paySeedCard(paymentId, PETAR, 12, 2029)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.message").value("Rok za plaćanje je istekao"));

        PaymentRequest pr = requestOf(paymentId);
        assertThat(pr.isAttemptUsed()).isFalse();
        assertThat(pr.getStatus()).isEqualTo(PaymentRequestStatus.EXPIRED);
        assertThat(bankTransactionRepository.findByPaymentRequestId(pr.getId())).isEmpty();
        verify(callbackClient).send(argThat(cb -> cb.status() == PaymentStatus.EXPIRED));
    }

    // --- validacija formata: 400, pokušaj se NE troši ---

    @Test
    void luhnInvalidPanIsBadRequestAndAttemptIsKept() throws Exception {
        UUID paymentId = createPayment("10.00", "RSD");

        pay(paymentId, "4111111111111112", "123", "Petar Petrović", "12/29")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("pan"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Broj kartice nije ispravan"))
                // ni odgovor ni poruke ne sadrže uneti PAN
                .andExpect(content -> assertThat(content.getResponse().getContentAsString())
                        .doesNotContain("4111111111111112"));

        assertThat(requestOf(paymentId).isAttemptUsed()).isFalse();
        verifyNoInteractions(callbackClient);

        paySeedCard(paymentId, PETAR, 12, 2029).andExpect(jsonPath("$.status").value("RESERVED"));
    }

    @Test
    void unsupportedCardBrandIsBadRequestAndAttemptIsKept() throws Exception {
        UUID paymentId = createPayment("10.00", "RSD");

        // Luhn prolazi, ali BIN nije Visa/Mastercard/DinaCard
        for (String pan : new String[]{"6011111111111117", "378282246310005", "3530111333300000"}) {
            pay(paymentId, pan, "123", "Petar Petrović", "12/29")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.length()").value(1))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("pan"))
                    .andExpect(jsonPath("$.fieldErrors[0].message").value("Kartica nije podržana"))
                    .andExpect(content -> assertThat(content.getResponse().getContentAsString())
                            .doesNotContain(pan));
        }

        PaymentRequest pr = requestOf(paymentId);
        assertThat(pr.isAttemptUsed()).isFalse();
        assertThat(bankTransactionRepository.findByPaymentRequestId(pr.getId())).isEmpty();
        verifyNoInteractions(callbackClient);

        paySeedCard(paymentId, PETAR, 12, 2029).andExpect(jsonPath("$.status").value("RESERVED"));
    }

    @Test
    void supportedBrandsPassFormatValidation() throws Exception {
        // ni jedna od ovih kartica ne postoji u banci: DECLINED (ne 400) znači da je format prošao
        String[] pans = {
                TestCards.withCheckDigit("400000000000123"),   // Visa
                TestCards.withCheckDigit("510000000000123"),   // Mastercard 51
                TestCards.withCheckDigit("272000000000123"),   // Mastercard 2720
                TestCards.withCheckDigit("989100000000123")};  // DinaCard
        for (String pan : pans) {
            UUID paymentId = createPayment("10.00", "RSD");
            pay(paymentId, pan, "123", "Petar Petrović", "12/29")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DECLINED"));
            assertThat(transactionOf(paymentId).getDeclineReason()).isEqualTo("CARD_NOT_FOUND");
        }
    }

    @Test
    void malformedExpiryCvvAndNameAreBadRequest() throws Exception {
        UUID paymentId = createPayment("10.00", "RSD");
        String cvv = cvvCalculator.compute(PETAR, 12, 2029);

        for (String expiry : new String[]{"13/29", "00/29", "1/29", "12/2029", "12-29", ""}) {
            pay(paymentId, PETAR, cvv, "Petar Petrović", expiry)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("expiry")));
        }
        for (String badCvv : new String[]{"12", "1234", "12a"}) {
            pay(paymentId, PETAR, badCvv, "Petar Petrović", "12/29")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("securityCode")));
        }
        for (String name : new String[]{"P", "Petar2", "<script>"}) {
            pay(paymentId, PETAR, cvv, name, "12/29")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("cardHolderName")));
        }

        assertThat(requestOf(paymentId).isAttemptUsed()).isFalse();
        pay(paymentId, PETAR, cvv, "Đorđe O'Neil-Šarić", "12/29").andExpect(jsonPath("$.status").value("RESERVED"));
    }

    // --- odbijanja: troše pokušaj, ne rezervišu ---

    @Test
    void wrongCvvIsDeclined() throws Exception {
        BigDecimal reservedBefore = reservedOf(PETAR);
        UUID paymentId = createPayment("10.00", "RSD");

        pay(paymentId, PETAR, wrongCvv(PETAR, 12, 2029), "Petar Petrović", "12/29")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                // kupac ne saznaje koji podatak je pogrešan
                .andExpect(jsonPath("$.message", not(containsStringIgnoringCase("cvv"))));

        BankTransaction tx = transactionOf(paymentId);
        assertThat(tx.getStatus()).isEqualTo(BankTransactionStatus.DECLINED);
        assertThat(tx.getDeclineReason()).isEqualTo("INVALID_CVV");
        assertThat(reservedOf(PETAR)).isEqualByComparingTo(reservedBefore);
        assertThat(lastCallback().status()).isEqualTo(PaymentStatus.DECLINED);
        assertThat(lastCallback().globalTransactionId()).isEqualTo(tx.getGlobalTransactionId());
    }

    @Test
    void expiryThatDoesNotMatchCardIsDeclined() throws Exception {
        UUID paymentId = createPayment("10.00", "RSD");

        pay(paymentId, PETAR, cvvCalculator.compute(PETAR, 11, 2029), "Petar Petrović", "11/29")
                .andExpect(jsonPath("$.status").value("DECLINED"));
        assertThat(transactionOf(paymentId).getDeclineReason()).isEqualTo("EXPIRY_MISMATCH");
    }

    @Test
    void cardIsValidThroughLastDayOfExpiryMonthAndDeclinedAfter() throws Exception {
        // Petrova Visa važi do 12/29
        clock.set(Instant.parse("2029-12-31T23:59:00Z"));
        UUID lastDay = createPayment("10.00", "RSD");
        paySeedCard(lastDay, PETAR, 12, 2029).andExpect(jsonPath("$.status").value("RESERVED"));

        clock.set(Instant.parse("2030-01-01T00:00:00Z"));
        UUID nextMonth = createPayment("10.00", "RSD");
        paySeedCard(nextMonth, PETAR, 12, 2029).andExpect(jsonPath("$.status").value("DECLINED"));
        assertThat(transactionOf(nextMonth).getDeclineReason()).isEqualTo("CARD_EXPIRED");
    }

    @Test
    void unknownCardIsDeclined() throws Exception {
        UUID paymentId = createPayment("10.00", "RSD");
        String unknownPan = TestCards.newPan();

        pay(paymentId, unknownPan, "123", "Nepoznat Kupac", "12/29")
                .andExpect(jsonPath("$.status").value("DECLINED"));

        BankTransaction tx = transactionOf(paymentId);
        assertThat(tx.getDeclineReason()).isEqualTo("CARD_NOT_FOUND");
        assertThat(tx.getPayerAccount()).isNull();
        assertThat(tx.getPanLast4()).isEqualTo(unknownPan.substring(12));
    }

    @Test
    void insufficientFundsIsDeclinedAndNothingIsReserved() throws Exception {
        // Marko ima 100 RSD (isti scenario se proverava i nad PostgreSQL-om u CardPaymentPostgresTest)
        BigDecimal reservedBefore = reservedOf(MARKO);
        UUID paymentId = createPayment("100.01", "RSD");

        paySeedCard(paymentId, MARKO, 12, 2029).andExpect(jsonPath("$.status").value("DECLINED"));

        assertThat(transactionOf(paymentId).getDeclineReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(transactionOf(paymentId).getPayerAccount()).isNotNull();
        assertThat(reservedOf(MARKO)).isEqualByComparingTo(reservedBefore);
    }

    // --- tehnička greška ---

    @Test
    void processingFailureIsRecordedAsErrorAndNothingIsReserved() throws Exception {
        BigDecimal reservedBefore = reservedOf(PETAR);
        UUID paymentId = createPayment("10.00", "RSD");
        doThrow(new IllegalStateException("kursna lista nedostupna")).when(exchangeRateProvider).rateFor("RSD");

        paySeedCard(paymentId, PETAR, 12, 2029)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ERROR"))
                .andExpect(jsonPath("$.redirectUrl", containsString("status=ERROR")));

        BankTransaction tx = transactionOf(paymentId);
        assertThat(tx.getStatus()).isEqualTo(BankTransactionStatus.ERROR);
        assertThat(tx.getAmountRsd()).isNull();
        assertThat(tx.getOriginalAmount()).isEqualByComparingTo("10.00");
        assertThat(reservedOf(PETAR)).isEqualByComparingTo(reservedBefore);
        assertThat(lastCallback().status()).isEqualTo(PaymentStatus.ERROR);
        assertThat(lastCallback().globalTransactionId()).isEqualTo(tx.getGlobalTransactionId());
    }
}

package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.BankTransactionStatus;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.support.ApiTestBase;
import com.example.acquirer_bank.support.TestCards;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /bank/api/refunds: samo RESERVED, idempotentno. */
class RefundApiTest extends ApiTestBase {

    @Test
    void reservedRefundReleasesReservationOnce() throws Exception {
        BigDecimal reservedBefore = petarReserved();
        Paid paid = payReserved("25.00");
        assertThat(petarReserved()).isEqualByComparingTo(reservedBefore.add(new BigDecimal("25.00")));

        postRefund(byGtid(paid.gtid))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.globalTransactionId").value(paid.gtid.toString()));
        postRefund(byGtid(paid.gtid))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.globalTransactionId").value(paid.gtid.toString()));

        assertThat(tx(paid.paymentId).getStatus()).isEqualTo(BankTransactionStatus.REFUNDED);
        assertThat(petarReserved()).isEqualByComparingTo(reservedBefore);

        PaymentRequest pr = paymentRequestRepository.findByPaymentId(paid.paymentId).orElseThrow();
        mockMvc.perform(get("/bank/api/transactions")
                        .param("merchantId", pr.getMerchantId())
                        .param("stan", pr.getStan())
                        .param("pspTimestamp", pr.getPspTimestamp().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
    }

    @Test
    void merchantKeyRefundsTheSameReservedTransaction() throws Exception {
        Paid paid = payReserved("15.00");
        PaymentRequest pr = paymentRequestRepository.findByPaymentId(paid.paymentId).orElseThrow();

        postRefund("""
                {"merchantId":"%s","stan":"%s","pspTimestamp":"%s"}
                """.formatted(pr.getMerchantId(), pr.getStan(), pr.getPspTimestamp()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.paymentId").value(paid.paymentId.toString()));
    }

    @Test
    void declinedAndErrorCannotBeRefunded() throws Exception {
        UUID declined = createPayment("10.00", "RSD");
        pay(declined, TestCards.PETAR_VISA, wrongCvv(TestCards.PETAR_VISA, 12, 2029), "TEST KUPAC", "12/29")
                .andExpect(jsonPath("$.status").value("DECLINED"));
        postRefund(byGtid(tx(declined).getGlobalTransactionId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Refundacija je moguća samo za RESERVED"));
        assertThat(tx(declined).getStatus()).isEqualTo(BankTransactionStatus.DECLINED);

        UUID errorPay = createPayment("10.00", "RSD");
        doThrow(new IllegalStateException("kursna lista nedostupna")).when(exchangeRateProvider).rateFor("RSD");
        try {
            paySeedCard(errorPay, TestCards.PETAR_VISA, 12, 2029).andExpect(jsonPath("$.status").value("ERROR"));
        } finally {
            doCallRealMethod().when(exchangeRateProvider).rateFor("RSD");
        }
        postRefund(byGtid(tx(errorPay).getGlobalTransactionId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Refundacija je moguća samo za RESERVED"));
        assertThat(tx(errorPay).getStatus()).isEqualTo(BankTransactionStatus.ERROR);
    }

    @Test
    void unknownTransactionIsNotFound() throws Exception {
        postRefund(byGtid(UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Transakcija nije pronađena"));
    }

    @Test
    void missingIdentifiersAreRejected() throws Exception {
        postRefund("{}").andExpect(status().isBadRequest());
    }

    private Paid payReserved(String amount) throws Exception {
        UUID paymentId = createPayment(amount, "RSD");
        paySeedCard(paymentId, TestCards.PETAR_VISA, 12, 2029)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESERVED"));
        return new Paid(paymentId, tx(paymentId).getGlobalTransactionId());
    }

    private ResultActions postRefund(String json) throws Exception {
        return mockMvc.perform(post("/bank/api/refunds").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String byGtid(UUID gtid) {
        return "{\"globalTransactionId\":\"" + gtid + "\"}";
    }

    private BankTransaction tx(UUID paymentId) {
        PaymentRequest pr = paymentRequestRepository.findByPaymentId(paymentId).orElseThrow();
        return bankTransactionRepository.findByPaymentRequestId(pr.getId()).orElseThrow();
    }

    private BigDecimal petarReserved() {
        return accountRepository.findAll().stream()
                .filter(a -> "Petar Petrović".equals(a.getOwnerName()))
                .findFirst().orElseThrow()
                .getReservedAmount();
    }

    private record Paid(UUID paymentId, UUID gtid) {
    }
}

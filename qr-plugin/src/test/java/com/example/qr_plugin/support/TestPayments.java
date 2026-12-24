package com.example.qr_plugin.support;

import com.example.qr_plugin.model.QrPayment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Pomoćne metode za pravljenje redova u testovima. */
public final class TestPayments {

    public static final String ACQUIRER_MERCHANT_ID = "BANK-MRC-PARKING-01";
    public static final String PSP_MERCHANT_ID = "MRC-8f3a1c92d4e7a1b2";

    private TestPayments() {
    }

    public static QrPayment.QrPaymentBuilder payment(String stan, Instant pspTimestamp) {
        return QrPayment.builder()
                .pspTransactionId(UUID.randomUUID())
                .pspMerchantId(PSP_MERCHANT_ID)
                .acquirerMerchantId(ACQUIRER_MERCHANT_ID)
                .amount(new BigDecimal("250.00"))
                .currency("RSD")
                .stan(stan)
                .pspTimestamp(pspTimestamp)
                .createdAt(pspTimestamp)
                .updatedAt(pspTimestamp);
    }
}

package com.example.psp_backend.payment.merchant;

import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/** Odgovor POST /api/v1/transactions (201 nova, 200 ponovljena). */
public record InitTransactionResponse(UUID pspTransactionId, String merchantOrderId, TransactionStatus status,
                                      BigDecimal amount, String currency, String paymentPageUrl,
                                      Instant expiresAt) {

    static InitTransactionResponse of(PspTransaction t, String paymentPageUrl) {
        return new InitTransactionResponse(t.getPspTransactionId(), t.getMerchantOrderId(), t.getStatus(),
                t.getAmount().setScale(2, RoundingMode.UNNECESSARY), t.getCurrency(), paymentPageUrl,
                t.getExpiresAt());
    }
}

package com.example.acquirer_bank.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Stranica banke sa IPS QR kodom (bank-payment-form, /qr/:paymentId). Iznos, račun i naziv
 * primaoca su samo za prikaz; plaća se skeniranjem u mobilnoj aplikaciji banke.
 *
 * @param qrImage     PNG kao data URI; null kad QR više ne može da se plati
 * @param redirectUrl kuda stranica vraća kupca kad plaćanje ima ishod (null dok čeka)
 */
public record QrPageResponse(
        UUID paymentId,
        String merchantName,
        String merchantAccount,
        BigDecimal amount,
        String currency,
        BigDecimal amountRsd,
        BigDecimal exchangeRate,
        String payload,
        String qrImage,
        Instant expiresAt,
        PaymentStatus status,
        String redirectUrl) {
}

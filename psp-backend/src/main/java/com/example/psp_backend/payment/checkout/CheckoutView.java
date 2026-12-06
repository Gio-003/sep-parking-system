package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.payment.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Šta psp-checkout prikazuje kupcu. Javno (bez prijave), pa nosi samo ono što kupac ionako
 * vidi: ime prodavca, iznos, status, rok i ponuđene metode. Bez merchantId-a, ID porudžbine
 * i podataka plugina. {@code paymentUrl} postoji samo u REDIRECTED; {@code methods} je prazna
 * kad izbor više nije moguć.
 */
public record CheckoutView(UUID pspTransactionId, String merchantName, BigDecimal amount, String currency,
                           TransactionStatus status, Instant expiresAt, String paymentMethod, String paymentUrl,
                           List<MethodView> methods) {

    public record MethodView(String code, String name) {
    }
}

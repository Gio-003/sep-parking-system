package com.example.paypal_plugin.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "paypal_payment")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PayPalPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "psp_transaction_id", nullable = false, unique = true, updatable = false)
    private UUID pspTransactionId;

    @Column(name = "psp_merchant_id", nullable = false, length = 64, updatable = false)
    private String pspMerchantId;

    /** PayPal merchant ID prodavca; null znači nalog vlasnika REST aplikacije */
    @Column(name = "payee_merchant_id", length = 32, updatable = false)
    private String payeeMerchantId;

    /** iznos i valuta iz PSP-a */
    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    /** iznos i valuta koji idu PayPal-u (posle konverzije) */
    @Column(name = "pay_amount", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal payAmount;

    @Column(name = "pay_currency", nullable = false, length = 3, updatable = false)
    private String payCurrency;

    @Column(name = "exchange_rate", precision = 19, scale = 6, updatable = false)
    private BigDecimal exchangeRate;

    @Column(name = "order_id", unique = true, length = 64)
    private String orderId;

    @Column(name = "payment_url", length = 500)
    private String paymentUrl;

    @Column(name = "capture_id", length = 64)
    private String captureId;

    @Column(name = "captured_at")
    private Instant capturedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PayPalPaymentStatus status = PayPalPaymentStatus.INITIATED;

    @Column(name = "core_notified_at")
    private Instant coreNotifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "core_notify_result", length = 20)
    private CoreNotifyResult coreNotifyResult;

    @Builder.Default
    @Column(name = "core_notify_attempts", nullable = false)
    private int coreNotifyAttempts = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;
}

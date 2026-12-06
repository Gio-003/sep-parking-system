package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.model.Client;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Jedno plaćanje koje je prodavac pokrenuo preko POST /api/v1/transactions.
 * <p>
 * Ključ idempotencije je {@code client + merchantOrderId} (jedinstven u bazi). Podatke
 * {@code paymentId}, {@code stan}, {@code pspTimestamp}, {@code globalTransactionId} i
 * {@code acquirerTimestamp} upisuje plugin izabranog načina plaćanja. PSP nikad ne vidi
 * podatke kartice.
 */
@Entity
@Table(name = "psp_transaction",
        uniqueConstraints = @UniqueConstraint(name = "uk_psp_tx_client_order",
                columnNames = {"client_id", "merchant_order_id"}),
        indexes = @Index(name = "ix_psp_tx_global_tx", columnList = "global_transaction_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PspTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** javni ID transakcije (u URL-ovima i prema plugin-ima); nepogodiv */
    @Column(name = "psp_transaction_id", nullable = false, unique = true, updatable = false)
    private UUID pspTransactionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_id", nullable = false, updatable = false)
    private Client client;

    @Column(name = "merchant_order_id", nullable = false, length = 64, updatable = false)
    private String merchantOrderId;

    @Column(name = "merchant_timestamp", nullable = false, updatable = false)
    private Instant merchantTimestamp;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    /** kod izabranog načina plaćanja (CARD, QR, …); null dok kupac ne izabere */
    @Column(name = "payment_method", length = 20)
    private String paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransactionStatus status;

    @Column(name = "payment_id", length = 64)
    private String paymentId;

    @Column(name = "payment_url", length = 500)
    private String paymentUrl;

    @Column(length = 32)
    private String stan;

    @Column(name = "psp_timestamp")
    private Instant pspTimestamp;

    @Column(name = "global_transaction_id", length = 64)
    private String globalTransactionId;

    @Column(name = "acquirer_timestamp")
    private Instant acquirerTimestamp;

    /** rok da kupac izabere način plaćanja; posle njega transakcija prelazi u EXPIRED */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** kada je Core poslednji put sam pitao plugin za status (PluginStatusReconciler) */
    @Column(name = "plugin_checked_at")
    private Instant pluginCheckedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;
}

package com.example.card_plugin.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Jedno plaćanje karticom: veza između transakcije PSP Core-a ({@code pspTransactionId}) i
 * zahteva u banci ({@code acquirerMerchantId} + {@code stan} + {@code pspTimestamp}, pa
 * {@code paymentId}). PAN i CVV plugin nikad ne vidi.
 * <p>
 * Završni status se upisuje atomskim UPDATE-om (vidi {@code CardPaymentRepository}), pa callback,
 * povratak kupca i reconciler mogu da se preklope, a status se upiše samo jednom.
 */
@Entity
@Table(name = "card_payment",
        uniqueConstraints = @UniqueConstraint(name = "uk_card_payment_merchant_stan_ts",
                columnNames = {"acquirer_merchant_id", "stan", "psp_timestamp"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CardPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ID transakcije u PSP Core-u; ključ idempotencije za init. */
    @Column(name = "psp_transaction_id", nullable = false, unique = true, updatable = false)
    private UUID pspTransactionId;

    /** MERCHANT_ID prodavca u PSP-u (MRC-...); samo za log i audit. */
    @Column(name = "psp_merchant_id", nullable = false, length = 64, updatable = false)
    private String pspMerchantId;

    /** Bankin MERCHANT_ID prodavca (iz configJson u Core-u). */
    @Column(name = "acquirer_merchant_id", nullable = false, length = 64, updatable = false)
    private String acquirerMerchantId;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(nullable = false, length = 32, updatable = false)
    private String stan;

    @Column(name = "psp_timestamp", nullable = false, updatable = false)
    private Instant pspTimestamp;

    /** PAYMENT_ID iz banke; null dok banka ne odgovori na init. */
    @Column(name = "payment_id", unique = true)
    private UUID paymentId;

    @Column(name = "payment_url", length = 500)
    private String paymentUrl;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CardPaymentStatus status = CardPaymentStatus.INITIATED;

    @Column(name = "global_transaction_id")
    private UUID globalTransactionId;

    @Column(name = "acquirer_timestamp")
    private Instant acquirerTimestamp;

    /**
     * Kada je Core definitivno odgovorio na završni status (vidi {@link #coreNotifyResult});
     * null dok to ne uradi, i tada reconciler šalje status ponovo.
     */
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

    /** Servis postavlja vremena iz injektovanog sata; ovo je samo zaštita ako ih ne postavi. */
    @PrePersist
    void fillTimestamps() {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }
}

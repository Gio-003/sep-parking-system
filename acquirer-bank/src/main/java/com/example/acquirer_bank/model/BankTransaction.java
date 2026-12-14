package com.example.acquirer_bank.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Ishod jednog pokušaja plaćanja. Nastaje tačno jedna po PaymentRequest-u
 * (jedan dozvoljeni pokušaj), i za uspešno i za odbijeno plaćanje.
 */
@Entity
@Table(name = "bank_transaction")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = {"paymentRequest", "payerAccount", "merchantAccount"})
public class BankTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Globalni identifikator transakcije. PSP/parking njime kasnije proveravaju status*/
    @Builder.Default
    @Column(name = "global_transaction_id", nullable = false, unique = true, updatable = false)
    private UUID globalTransactionId = UUID.randomUUID();

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_request_id", nullable = false, unique = true)
    private PaymentRequest paymentRequest;

    /** Null kada kartica nije pronađena (odbijeno pre nego što je poznat račun). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payer_account_id")
    private Account payerAccount;

    /** Račun prodavca. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "merchant_account_id", nullable = false)
    private Account merchantAccount;

    /** Iznos iz zahteva PSP-a, u originalnoj valuti. */
    @Column(name = "original_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal originalAmount;

    @Column(name = "original_currency", nullable = false, length = 3)
    private String originalCurrency;

    /**
     * Iznos u valuti računa (RSD) posle konverzije; ovoliko je rezervisano.
     * Null samo kod ERROR ishoda nastalog pre nego što je kurs poznat.
     */
    @Column(name = "amount_rsd", precision = 19, scale = 4)
    private BigDecimal amountRsd;

    /** Kurs primenjen pri konverziji (1 za RSD); čuva se zbog kasnije provere obračuna. */
    @Column(name = "exchange_rate", precision = 19, scale = 6)
    private BigDecimal exchangeRate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BankTransactionStatus status;

    @Column(name = "decline_reason", length = 100)
    private String declineReason;

    /** Samo poslednje 4 cifre; pun PAN se nigde ne čuva. */
    @Column(name = "pan_last4", length = 4)
    private String panLast4;

    @Builder.Default
    @Column(name = "acquirer_timestamp", nullable = false)
    private Instant acquirerTimestamp = Instant.now();
}

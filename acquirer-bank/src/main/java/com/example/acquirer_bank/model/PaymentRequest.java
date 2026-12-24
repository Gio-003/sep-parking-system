package com.example.acquirer_bank.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Zahtev PSP-a za plaćanje (Tabela 2) i forma koja mu pripada (PAYMENT_ID / PAYMENT_URL).
 * Jedna forma = jedna transakcija, ograničeno trajanje ({@code expiresAt}) i samo jedan
 * pokušaj ({@code attemptUsed}, postavlja se atomskim UPDATE-om u koraku 2).
 * <p>
 * Kombinacija merchantId + STAN + PSP_TIMESTAMP je jedinstvena: po njoj PSP proverava
 * status ako ne dobije odgovor banke, i ona sprečava da isti zahtev napravi dve forme.
 */
@Entity
@Table(name = "payment_request",
        uniqueConstraints = @UniqueConstraint(name = "uk_payment_request_merchant_stan_ts",
                columnNames = {"merchant_id", "stan", "psp_timestamp"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** PAYMENT_ID: javni, nepredvidiv identifikator forme. */
    @Builder.Default
    @Column(name = "payment_id", nullable = false, unique = true, updatable = false)
    private UUID paymentId = UUID.randomUUID();

    /** Bankin MERCHANT_ID prodavca. */
    @Column(name = "merchant_id", nullable = false, length = 64)
    private String merchantId;

    @Column(nullable = false, length = 32)
    private String stan;

    @Column(name = "psp_timestamp", nullable = false)
    private Instant pspTimestamp;

    /** Iznos u valuti iz zahteva PSP-a; konverzija u RSD se radi pri rezervaciji. */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentRequestStatus status = PaymentRequestStatus.CREATED;

    @Builder.Default
    @Column(name = "attempt_used", nullable = false)
    private boolean attemptUsed = false;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /**
     * Trenutak kada je pokušaj iskorišćen (postavlja ga isti atomski UPDATE kao i
     * {@code attemptUsed}). Ako posle njega dugo nema BankTransaction-a, obrada je pukla
     * i upit za status vraća ERROR.
     */
    @Column(name = "used_at")
    private Instant usedAt;

    @Builder.Default
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * Kartica (forma) ili IPS QR. Kolona dozvoljava null zbog redova napravljenih pre QR-a:
     * null znači CARD (vidi {@link #isQr()}).
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(length = 8, updatable = false)
    private PaymentMethod method = PaymentMethod.CARD;

    /**
     * Samo QR: iznos u RSD i kurs, utvrđeni pri kreiranju, jer IPS QR nosi iznos u dinarima i
     * kupac u mobilnoj aplikaciji potvrđuje baš taj iznos.
     */
    @Column(name = "amount_rsd", precision = 19, scale = 4, updatable = false)
    private BigDecimal amountRsd;

    @Column(name = "exchange_rate", precision = 19, scale = 6, updatable = false)
    private BigDecimal exchangeRate;

    /** Samo QR: poziv na broj (model 97) iz QR koda; po njemu banka nalazi zahtev pri skeniranju. */
    @Column(name = "qr_reference", unique = true, length = 25, updatable = false)
    private String qrReference;

    public boolean isQr() {
        return method == PaymentMethod.QR;
    }
}

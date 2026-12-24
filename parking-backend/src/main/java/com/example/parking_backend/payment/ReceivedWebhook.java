package com.example.parking_backend.payment;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Primljen webhook (po {@code eventId}): isti događaj može stići više puta, a obrađuje se jednom.
 * Upisuje se u istoj DB transakciji kao i obrada, pa ponovljen ili istovremeni prijem istog
 * događaja ne menja ništa (jedinstven ključ).
 */
@Entity
@Table(name = "received_webhook")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReceivedWebhook {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, length = 64, updatable = false)
    private String eventId;

    @Column(name = "merchant_order_id", length = 64, updatable = false)
    private String merchantOrderId;

    @Column(length = 16, updatable = false)
    private String status;

    /** ishod obrade (PaymentOutcome.Result) */
    @Column(nullable = false, length = 24, updatable = false)
    private String result;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;
}

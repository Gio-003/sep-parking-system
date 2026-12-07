package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.model.Client;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Webhook prodavca: kuda PSP javlja ishod plaćanja i tajna kojom potpisuje poruke
 * (HMAC-SHA256, vidi docs/parking-psp-api.md). Zasebna tabela, da se {@link Client} ne menja.
 * <p>
 * Tajna se čuva šifrovana ({@code secretEnc}), ne kao heš, jer PSP njome potpisuje svaku
 * poruku. Prodavcu se prikazuje samo jednom, pri rotaciji.
 */
@Entity
@Table(name = "client_webhook")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ClientWebhook {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_id", nullable = false, unique = true, updatable = false)
    private Client client;

    /** null dok ga prodavac ne podesi */
    @Column(length = 500)
    private String url;

    /** šifrovana tajna za potpis; null dok je prodavac prvi put ne generiše */
    @Column(name = "secret_enc", length = 512)
    private String secretEnc;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** poslednja rotacija tajne */
    @Column(name = "rotated_at")
    private Instant rotatedAt;
}

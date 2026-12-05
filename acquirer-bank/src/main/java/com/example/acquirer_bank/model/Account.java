package com.example.acquirer_bank.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Račun kupca ili prodavca. Račun prodavca ima popunjen {@code merchantId}
 * (bankin MERCHANT_ID, Tabela 2 specifikacije).
 * <p>
 * Raspoloživo stanje = balance − reservedAmount. Rezervacija se NE radi preko
 * {@code @Version} nego atomskim UPDATE-om u {@code AccountRepository.reserve}.
 */
@Entity
@Table(name = "account")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_number", nullable = false, unique = true, length = 18)
    private String accountNumber;

    @Column(name = "owner_name", nullable = false, length = 150)
    private String ownerName;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    @Builder.Default
    @Column(name = "reserved_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal reservedAmount = BigDecimal.ZERO;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "merchant_id", unique = true, length = 64)
    private String merchantId;

    @Version
    private Long version;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public boolean isMerchant() {
        return merchantId != null;
    }

    public BigDecimal availableBalance() {
        return balance.subtract(reservedAmount);
    }
}

package com.example.acquirer_bank.model;

import jakarta.persistence.*;
import lombok.*;

/**
 * Platna kartica. PAN se čuva samo kao HMAC (za pretragu) i poslednje 4 cifre (za prikaz).
 * CVV se ne čuva: računa se iz PAN-a i datuma isteka ključem CVK (vidi CvvCalculator).
 */
@Entity
@Table(name = "card")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "account")
public class Card {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    /** HMAC-SHA256(PAN) u hex zapisu. */
    @Column(name = "pan_hmac", nullable = false, unique = true, length = 64)
    private String panHmac;

    @Column(name = "pan_last4", nullable = false, length = 4)
    private String panLast4;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CardBrand brand;

    @Column(name = "cardholder_name", nullable = false, length = 50)
    private String cardholderName;

    @Column(name = "expiry_month", nullable = false)
    private int expiryMonth;

    /** Četvorocifrena godina, npr. 2029. */
    @Column(name = "expiry_year", nullable = false)
    private int expiryYear;

    @Builder.Default
    @Column(nullable = false)
    private boolean active = true;
}

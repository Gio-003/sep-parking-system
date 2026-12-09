package com.example.acquirer_bank.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Klijent banke u mobilnoj aplikaciji. Plaćanje QR kodom uvek ide sa njegovog računa
 * ({@code account}); lozinka se čuva samo kao BCrypt heš.
 */
@Entity
@Table(name = "bank_user")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = {"passwordHash", "account"})
public class BankUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Builder.Default
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}

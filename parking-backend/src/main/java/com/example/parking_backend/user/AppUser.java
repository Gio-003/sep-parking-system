package com.example.parking_backend.user;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Korisnik parkinga. Lozinka se čuva samo kao BCrypt heš. {@code notifyBeforeMinutes} je
 * podešavanje za obaveštenje pred istek sesije (KO), podrazumevano 5 min.
 */
@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AppUser {

    public static final int DEFAULT_NOTIFY_BEFORE_MINUTES = 5;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** uvek malim slovima; jedinstven */
    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Builder.Default
    @Column(name = "notify_before_minutes", nullable = false)
    private int notifyBeforeMinutes = DEFAULT_NOTIFY_BEFORE_MINUTES;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}

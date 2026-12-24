package com.example.parking_backend.vehicle;

import com.example.parking_backend.user.AppUser;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Vozilo korisnika. {@code registration} je normalizovana oznaka (velika slova, bez razmaka i
 * crtica), pa "BG 123-AB" i "bg123ab" daju isto vozilo. Uklonjeno vozilo se samo deaktivira,
 * jer na njega pokazuju porudžbine i sesije iz istorije; ponovni unos ga aktivira.
 */
@Entity
@Table(name = "vehicle",
        uniqueConstraints = @UniqueConstraint(name = "uk_vehicle_owner_registration",
                columnNames = {"owner_id", "registration"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Vehicle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private AppUser owner;

    @Column(nullable = false, length = 12, updatable = false)
    private String registration;

    /** opcioni naziv, npr. "Porodični Golf" */
    @Column(length = 40)
    private String label;

    @Builder.Default
    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}

package com.example.psp_backend.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "payment_method")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder

public class PaymentMethod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Builder.Default
    @Column(nullable = false)
    private boolean available = true;

    // adresa plugin-a za ovu metodu (npr. http://localhost:8083/card); upisuje je
    // payment.plugin.PluginUrlSynchronizer iz psp.plugins.<kod>.url pri startu
    @Column(name = "plugin_url", length = 500)
    private String pluginUrl;
}



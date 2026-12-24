package com.example.parking_backend.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Telo POST /api/auth/register. */
public record RegisterRequest(
        @NotBlank(message = "Obavezno polje")
        @Email(message = "Neispravna email adresa")
        @Size(max = 254, message = "Email je predugačak")
        String email,

        @NotBlank(message = "Obavezno polje")
        @Size(min = 2, max = 100, message = "Ime i prezime: 2–100 znakova")
        String fullName,

        /* BCrypt koristi najviše 72 bajta, pa je gornja granica 72 */
        @NotBlank(message = "Obavezno polje")
        @Size(min = 8, max = 72, message = "Lozinka mora imati 8–72 znaka")
        @Pattern(regexp = "^(?=.*\\p{L})(?=.*\\d).*$", message = "Lozinka mora sadržati bar jedno slovo i jednu cifru")
        String password) {
}

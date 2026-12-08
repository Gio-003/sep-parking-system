package com.example.parking_backend.security;

/** Prijavljeni korisnik iz JWT-a ({@code @AuthenticationPrincipal AuthUser user}). */
public record AuthUser(Long id, String email) {
}

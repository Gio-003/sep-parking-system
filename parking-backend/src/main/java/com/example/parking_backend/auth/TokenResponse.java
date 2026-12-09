package com.example.parking_backend.auth;

import java.time.Instant;

/** Odgovor na prijavu i registraciju: JWT za {@code Authorization: Bearer} i podaci korisnika. */
public record TokenResponse(String accessToken, Instant expiresAt, UserView user) {
}

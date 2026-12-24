package com.example.parking_backend.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ograničava neuspele prijave po ključu (IP adresa i email posebno), po uzoru na psp-backend:
 * posle {@value #MAX_ATTEMPTS} neuspeha u prozoru od 1 min prijava se odbija sa 429.
 * Stanje je u memoriji jedne instance (dovoljno za KT1).
 */
@Component
public class LoginRateLimiter {

    static final int MAX_ATTEMPTS = 5;
    static final Duration WINDOW = Duration.ofMinutes(1);

    private record Attempts(int count, Instant firstAt) {
    }

    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public boolean isBlocked(String key) {
        Attempts a = attempts.get(key);
        if (a == null) {
            return false;
        }
        if (expired(a)) {
            attempts.remove(key, a);
            return false;
        }
        return a.count() >= MAX_ATTEMPTS;
    }

    public void failed(String key) {
        attempts.compute(key, (k, a) -> a == null || expired(a)
                ? new Attempts(1, clock.instant())
                : new Attempts(a.count() + 1, a.firstAt()));
    }

    public void succeeded(String key) {
        attempts.remove(key);
    }

    private boolean expired(Attempts a) {
        return a.firstAt().plus(WINDOW).isBefore(clock.instant());
    }
}

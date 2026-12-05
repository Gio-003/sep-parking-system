package com.example.acquirer_bank.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

/** Odgovor sa greškom iz filtera, u istom obliku kao {@code ApiError}. */
final class SecurityErrors {

    private SecurityErrors() {
    }

    /** JSON se sastavlja ručno: sve vrednosti su fiksne, ništa ne dolazi iz zahteva. */
    static void write(HttpServletResponse response, int status, String error, String message, Clock clock)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("""
                {"timestamp":"%s","status":%d,"error":"%s","message":"%s","fieldErrors":[],"redirectUrl":null}"""
                .formatted(clock.instant(), status, error, message));
    }
}

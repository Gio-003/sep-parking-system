package com.example.card_plugin.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;

/**
 * Proverava {@code X-Internal-Token} na {@code /card/api/**} (pozivi PSP Core-a). Registruje se
 * u {@code SecurityConfig} samo za tu putanju: callback banke i povratak kupca ga ne prolaze.
 * <p>
 * Poređenje je u konstantnom vremenu, i to SHA-256 otisaka, da ni dužina tokena ne curi kroz
 * vreme odgovora. Odbijeni zahtev dobija 401 bez ikakvih detalja.
 */
@Slf4j
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Internal-Token";

    private final byte[] expectedDigest;
    private final Clock clock;

    public InternalTokenFilter(String expectedToken, Clock clock) {
        this.expectedDigest = sha256(expectedToken);
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String token = request.getHeader(HEADER);
        if (token != null && MessageDigest.isEqual(expectedDigest, sha256(token))) {
            chain.doFilter(request, response);
            return;
        }
        log.warn("Odbijen interni poziv {} {} sa {}: {} X-Internal-Token", request.getMethod(),
                request.getRequestURI(), request.getRemoteAddr(), token == null ? "nedostaje" : "pogrešan");
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        // ručno sastavljen JSON: sve vrednosti su fiksne, ništa ne dolazi iz zahteva
        response.getWriter().write("""
                {"timestamp":"%s","status":401,"error":"Unauthorized","message":"Neispravan ili nedostaje X-Internal-Token","fieldErrors":[]}"""
                .formatted(clock.instant()));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 nije dostupan", e);
        }
    }
}

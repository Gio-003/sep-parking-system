package com.example.parking_backend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

/**
 * Izdaje i proverava JWT korisnika (HS512). {@code sub} je ID korisnika, {@code email} samo za
 * prikaz. Token se ne loguje.
 */
@Component
public class JwtService {

    private static final String EMAIL_CLAIM = "email";

    private final JwtProperties properties;
    private final SecretKey key;
    private final Clock clock;

    public JwtService(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }

    public IssuedToken issue(Long userId, String email) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.validity());
        String token = Jwts.builder()
                .setIssuer(properties.issuer())
                .setSubject(String.valueOf(userId))
                .claim(EMAIL_CLAIM, email)
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(expiresAt))
                .signWith(key, SignatureAlgorithm.HS512)
                .compact();
        return new IssuedToken(token, expiresAt);
    }

    /** Korisnik iz ispravnog, neisteklog tokena ovog izdavaoca; inače prazno. */
    public Optional<AuthUser> verify(String token) {
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(key)
                    .requireIssuer(properties.issuer())
                    .setClock(() -> Date.from(clock.instant()))
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            return Optional.of(new AuthUser(Long.valueOf(claims.getSubject()), claims.get(EMAIL_CLAIM, String.class)));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}

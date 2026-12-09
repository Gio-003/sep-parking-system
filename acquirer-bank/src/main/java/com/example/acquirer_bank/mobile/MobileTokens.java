package com.example.acquirer_bank.mobile;

import com.example.acquirer_bank.config.MobileProperties;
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

/** JWT klijenata mobilne aplikacije (HS256); {@code sub} je ID klijenta. Token se ne loguje. */
@Component
public class MobileTokens {

    static final String ISSUER = "acquirer-bank-mobile";

    private final MobileProperties properties;
    private final SecretKey key;
    private final Clock clock;

    public MobileTokens(MobileProperties properties, Clock clock) {
        this.properties = properties;
        this.key = properties.loginEnabled()
                ? Keys.hmacShaKeyFor(properties.jwtSecret().getBytes(StandardCharsets.UTF_8)) : null;
        this.clock = clock;
    }

    public boolean enabled() {
        return key != null;
    }

    public record Issued(String token, Instant expiresAt) {
    }

    public Issued issue(Long userId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.tokenValidity());
        String token = Jwts.builder()
                .setIssuer(ISSUER)
                .setSubject(String.valueOf(userId))
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(expiresAt))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
        return new Issued(token, expiresAt);
    }

    /** ID klijenta iz ispravnog, neisteklog tokena; inače prazno. */
    public Optional<Long> verify(String token) {
        if (key == null) {
            return Optional.empty();
        }
        try {
            String subject = Jwts.parserBuilder()
                    .setSigningKey(key)
                    .requireIssuer(ISSUER)
                    .setClock(() -> Date.from(clock.instant()))
                    .build()
                    .parseClaimsJws(token)
                    .getBody()
                    .getSubject();
            return Optional.of(Long.valueOf(subject));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}

package com.example.parking_backend.auth;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.security.JwtService;
import com.example.parking_backend.security.LoginRateLimiter;
import com.example.parking_backend.user.AppUser;
import com.example.parking_backend.user.AppUserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Locale;

/**
 * Registracija i prijava korisnika parkinga. Pogrešan email i pogrešna lozinka daju istu poruku,
 * a za nepostojeći email se ipak radi BCrypt provera, da se po vremenu odgovora ne vidi koji
 * nalozi postoje.
 */
@Slf4j
@Service
public class AuthService {

    static final String BAD_CREDENTIALS = "Pogrešan email ili lozinka";
    static final String TOO_MANY_ATTEMPTS = "Previše neuspelih pokušaja prijave. Pokušajte ponovo za minut.";

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwt;
    private final LoginRateLimiter rateLimiter;
    private final Clock clock;
    /** heš nasumične lozinke, za proveru kad korisnik ne postoji */
    private final String dummyHash;

    public AuthService(AppUserRepository users, PasswordEncoder passwordEncoder, JwtService jwt,
                       LoginRateLimiter rateLimiter, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwt = jwt;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(java.util.UUID.randomUUID().toString());
    }

    @Transactional
    public TokenResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw ParkingException.conflict("Nalog sa ovom email adresom već postoji");
        }
        AppUser user = AppUser.builder()
                .email(email)
                .fullName(request.fullName().trim())
                .passwordHash(passwordEncoder.encode(request.password()))
                .createdAt(clock.instant())
                .build();
        try {
            user = users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // dve istovremene registracije sa istim email-om
            throw ParkingException.conflict("Nalog sa ovom email adresom već postoji");
        }
        log.info("Registrovan korisnik {}", user.getId());
        return token(user);
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request, String clientIp) {
        String email = normalizeEmail(request.email());
        String ipKey = "ip:" + clientIp;
        String emailKey = "email:" + email;
        if (rateLimiter.isBlocked(ipKey) || rateLimiter.isBlocked(emailKey)) {
            throw new ParkingException(HttpStatus.TOO_MANY_REQUESTS, TOO_MANY_ATTEMPTS);
        }
        AppUser user = users.findByEmail(email).orElse(null);
        boolean matches = passwordEncoder.matches(request.password(), user != null ? user.getPasswordHash() : dummyHash);
        if (user == null || !matches) {
            rateLimiter.failed(ipKey);
            rateLimiter.failed(emailKey);
            log.info("Neuspela prijava sa {}", clientIp);
            throw new ParkingException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
        }
        rateLimiter.succeeded(ipKey);
        rateLimiter.succeeded(emailKey);
        log.info("Prijava korisnika {}", user.getId());
        return token(user);
    }

    private TokenResponse token(AppUser user) {
        JwtService.IssuedToken issued = jwt.issue(user.getId(), user.getEmail());
        return new TokenResponse(issued.token(), issued.expiresAt(), UserView.from(user));
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}

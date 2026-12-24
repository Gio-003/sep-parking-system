package com.example.acquirer_bank.mobile;

import com.example.acquirer_bank.exception.BankException;
import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.BankUser;
import com.example.acquirer_bank.repository.BankUserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Prijava klijenata u mobilnu aplikaciju i podaci o njihovom računu. Pogrešno korisničko ime i
 * pogrešna lozinka daju istu poruku; posle {@value #MAX_FAILURES} neuspeha u minuti prijava za to
 * korisničko ime se privremeno odbija (429).
 */
@Slf4j
@Service
public class MobileService {

    static final String BAD_CREDENTIALS = "Pogrešno korisničko ime ili lozinka";
    static final int MAX_FAILURES = 5;
    private static final long WINDOW_SECONDS = 60;

    public record LoginResponse(String token, Instant expiresAt, String fullName) {
    }

    public record AccountResponse(String fullName, String accountNumber, BigDecimal balance, BigDecimal reserved,
                                  BigDecimal available, String currency) {
    }

    private record Failures(int count, Instant firstAt) {
    }

    private final BankUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final MobileTokens tokens;
    private final Clock clock;
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();
    private final String dummyHash;

    public MobileService(BankUserRepository users, PasswordEncoder passwordEncoder, MobileTokens tokens, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional(readOnly = true)
    public LoginResponse login(String username, String password) {
        if (!tokens.enabled()) {
            throw new BankException(HttpStatus.SERVICE_UNAVAILABLE, "Mobilno bankarstvo nije podešeno");
        }
        String key = username.trim().toLowerCase(Locale.ROOT);
        Instant now = clock.instant();
        Failures f = failures.get(key);
        if (f != null && f.count() >= MAX_FAILURES && f.firstAt().plusSeconds(WINDOW_SECONDS).isAfter(now)) {
            throw new BankException(HttpStatus.TOO_MANY_REQUESTS,
                    "Previše neuspelih pokušaja prijave. Pokušajte ponovo za minut.");
        }
        BankUser user = users.findByUsername(key).orElse(null);
        boolean ok = passwordEncoder.matches(password, user != null ? user.getPasswordHash() : dummyHash);
        if (user == null || !ok) {
            failures.compute(key, (k, old) -> old == null || !old.firstAt().plusSeconds(WINDOW_SECONDS).isAfter(now)
                    ? new Failures(1, now) : new Failures(old.count() + 1, old.firstAt()));
            log.info("Neuspela prijava u mobilnu aplikaciju");
            throw new BankException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
        }
        failures.remove(key);
        MobileTokens.Issued issued = tokens.issue(user.getId());
        log.info("Prijava klijenta {} u mobilnu aplikaciju", user.getId());
        return new LoginResponse(issued.token(), issued.expiresAt(), user.getAccount().getOwnerName());
    }

    /** Račun prijavljenog klijenta (iz tokena), sa kog se plaća. */
    @Transactional(readOnly = true)
    public Account account(Long userId) {
        return users.findWithAccountById(userId).map(BankUser::getAccount)
                .orElseThrow(() -> new BankException(HttpStatus.UNAUTHORIZED, "Potrebna je prijava"));
    }

    public AccountResponse accountView(Long userId) {
        Account a = account(userId);
        return new AccountResponse(a.getOwnerName(), a.getAccountNumber(), a.getBalance(), a.getReservedAmount(),
                a.availableBalance(), a.getCurrency());
    }
}

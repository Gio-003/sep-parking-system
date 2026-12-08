package com.example.acquirer_bank.config;

import com.example.acquirer_bank.common.util.AccountNumbers;
import com.example.acquirer_bank.model.BankUser;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * Test klijenti mobilne aplikacije za račune kupaca iz {@link BankDataSeeder} (posle njega).
 * Pravi ih samo ako je podešena {@code bank.mobile.seed-password} i ako klijenata još nema, pa
 * radi i nad bazom napravljenom pre mobilne aplikacije.
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class MobileUserSeeder implements CommandLineRunner {

    /** korisničko ime → partija računa iz BankDataSeeder.CUSTOMERS */
    static final Map<String, Long> USERS = Map.of("petar", 101L, "jelena", 102L, "marko", 103L);

    private final BankUserRepository users;
    private final AccountRepository accounts;
    private final BankProperties bank;
    private final MobileProperties mobile;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(String... args) {
        if (mobile.seedPassword() == null || mobile.seedPassword().isBlank() || users.count() > 0) {
            return;
        }
        String hash = passwordEncoder.encode(mobile.seedPassword());
        USERS.forEach((username, party) -> accounts.findByAccountNumber(AccountNumbers.build(bank.code(), party))
                .ifPresent(account -> {
                    users.save(BankUser.builder().username(username).passwordHash(hash).account(account).build());
                    log.info("Seed: klijent mobilne aplikacije {} ({}, račun {})", username, account.getOwnerName(),
                            account.getAccountNumber());
                }));
    }
}

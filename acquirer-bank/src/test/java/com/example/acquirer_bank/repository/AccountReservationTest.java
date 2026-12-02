package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.Account;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Atomska rezervacija nad pravim PostgreSQL-om (Testcontainers), jer se proverava kako baza
 * zaključava red kod konkurentnih UPDATE-a. Bez Dockera se test preskače (ne pada).
 * <p>
 * ddl-auto=create (bez drop-a): kontejner se gasi posle klase, a keširani kontekst se zatvara
 * tek na kraju JVM-a, pa bi drop šeme čekao na konekciju do mrtve baze.
 */
@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@Testcontainers(disabledWithoutDocker = true)
class AccountReservationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired AccountRepository accountRepository;

    private static final java.util.concurrent.atomic.AtomicLong NEXT_NUMBER = new java.util.concurrent.atomic.AtomicLong(900_000);

    private final List<Long> created = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        accountRepository.deleteAllById(created);
    }

    private Account newAccount(String balance) {
        Account account = accountRepository.save(Account.builder()
                .accountNumber(String.format("%018d", NEXT_NUMBER.incrementAndGet()))
                .ownerName("Test")
                .balance(new BigDecimal(balance))
                .currency("RSD")
                .build());
        created.add(account.getId());
        return account;
    }

    private Account reload(Account account) {
        return accountRepository.findById(account.getId()).orElseThrow();
    }

    @Test
    void reservesWhenFundsAreAvailable() {
        Account account = newAccount("1000.00");

        assertThat(accountRepository.reserve(account.getId(), new BigDecimal("400.00"))).isTrue();
        assertThat(accountRepository.reserve(account.getId(), new BigDecimal("600.00"))).isTrue();

        Account after = reload(account);
        assertThat(after.getReservedAmount()).isEqualByComparingTo("1000.00");
        assertThat(after.getBalance()).isEqualByComparingTo("1000.00");
        assertThat(after.availableBalance()).isEqualByComparingTo("0");
    }

    @Test
    void insufficientFundsUpdatesNoRows() {
        Account account = newAccount("100.00");

        assertThat(accountRepository.reserve(account.getId(), new BigDecimal("100.01"))).isFalse();
        assertThat(reload(account).getReservedAmount()).isEqualByComparingTo("0");
    }

    @Test
    void nonPositiveAmountIsRejected() {
        Account account = newAccount("100.00");

        // Spring Data proxy prevodi IllegalArgumentException u InvalidDataAccessApiUsageException
        assertThatThrownBy(() -> accountRepository.reserve(account.getId(), BigDecimal.ZERO))
                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> accountRepository.reserve(account.getId(), new BigDecimal("-5")))
                .isInstanceOf(InvalidDataAccessApiUsageException.class);
        assertThat(reload(account).getReservedAmount()).isEqualByComparingTo("0");
    }

    @Test
    void unknownAccountIsNotReserved() {
        assertThat(accountRepository.reserve(-1L, BigDecimal.ONE)).isFalse();
    }

    @Test
    void reservationTouchesOnlyPayerAccount() {
        Account merchant = accountRepository.findByMerchantId("BANK-MRC-PARKING-01").orElseThrow();
        Account payer = newAccount("500.00");

        accountRepository.reserve(payer.getId(), new BigDecimal("200.00"));

        Account merchantAfter = reload(merchant);
        assertThat(merchantAfter.getBalance()).isEqualByComparingTo(merchant.getBalance());
        assertThat(merchantAfter.getReservedAmount()).isEqualByComparingTo(merchant.getReservedAmount());
        assertThat(merchantAfter.getVersion()).isEqualTo(merchant.getVersion());
    }

    @Test
    void reservationBumpsVersionSoStaleEntityCannotOverwriteIt() {
        Account stale = newAccount("500.00");

        accountRepository.reserve(stale.getId(), new BigDecimal("200.00"));

        stale.setOwnerName("Izmena sa zastarelom kopijom");
        assertThatThrownBy(() -> accountRepository.save(stale))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(reload(stale).getReservedAmount()).isEqualByComparingTo("200.00");
    }

    @Test
    void concurrentReservationsNeverOverdraw() throws Exception {
        // 100 RSD, 20 paralelnih pokušaja po 30 RSD: tačno 3 smeju da uspeju
        Account account = newAccount("100.00");
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                if (accountRepository.reserve(account.getId(), new BigDecimal("30.00"))) {
                    successes.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(successes.get()).isEqualTo(3);
        assertThat(reload(account).getReservedAmount()).isEqualByComparingTo("90.00");
    }
}

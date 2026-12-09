package com.example.acquirer_bank.config;

import com.example.acquirer_bank.common.crypto.CvvCalculator;
import com.example.acquirer_bank.common.crypto.PanHasher;
import com.example.acquirer_bank.common.util.AccountNumbers;
import com.example.acquirer_bank.common.util.LuhnValidator;
import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.Card;
import com.example.acquirer_bank.model.CardBrand;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.CardRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Test podaci: račun prodavca (parking servis) i 3 računa kupaca sa karticama.
 * Pokreće se samo nad praznom bazom. PAN-ovi su javni test brojevi i prolaze Luhn proveru.
 * CVV-ovi se ispisuju u log isključivo u dev profilu; pun PAN se ne ispisuje nikad.
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class BankDataSeeder implements CommandLineRunner {

    /** Kartice iz seed-a (package-private da bi testovi mogli da ih koriste). */
    record SeedCard(String pan, String holder, int expiryMonth, int expiryYear) {}

    record SeedCustomer(long party, String owner, BigDecimal balance, List<SeedCard> cards) {}

    static final long MERCHANT_PARTY = 1L;

    static final List<SeedCustomer> CUSTOMERS = List.of(
            new SeedCustomer(101L, "Petar Petrović", new BigDecimal("100000.00"), List.of(
                    new SeedCard("4111111111111111", "PETAR PETROVIC", 12, 2029),
                    new SeedCard("9891000000000003", "PETAR PETROVIC", 6, 2030))),
            new SeedCustomer(102L, "Jelena Jovanović", new BigDecimal("50000.00"), List.of(
                    new SeedCard("5555555555554444", "JELENA JOVANOVIC", 12, 2029))),
            // malo stanje: za test odbijanja zbog nedovoljno sredstava
            new SeedCustomer(103L, "Marko Marković", new BigDecimal("100.00"), List.of(
                    new SeedCard("4012888888881881", "MARKO MARKOVIC", 12, 2029)))
    );

    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;
    private final PanHasher panHasher;
    private final CvvCalculator cvvCalculator;
    private final BankProperties bankProperties;
    private final SeedProperties seedProperties;
    private final Environment environment;

    @Override
    @Transactional
    public void run(String... args) {
        if (accountRepository.count() > 0) {
            return;
        }
        boolean printCvv = environment.matchesProfiles("dev");

        Account merchant = accountRepository.save(Account.builder()
                .accountNumber(AccountNumbers.build(bankProperties.code(), MERCHANT_PARTY))
                .ownerName("Parking servis d.o.o.")
                .balance(BigDecimal.ZERO)
                .currency(bankProperties.currency())
                .merchantId(seedProperties.merchantId())
                .build());
        log.info("Seed: račun prodavca {} (MERCHANT_ID {})",
                merchant.getAccountNumber(), merchant.getMerchantId());

        for (SeedCustomer customer : CUSTOMERS) {
            Account account = accountRepository.save(Account.builder()
                    .accountNumber(AccountNumbers.build(bankProperties.code(), customer.party()))
                    .ownerName(customer.owner())
                    .balance(customer.balance())
                    .currency(bankProperties.currency())
                    .build());

            for (SeedCard seedCard : customer.cards()) {
                Card card = cardRepository.save(toCard(seedCard, account));
                if (printCvv) {
                    log.info("Seed [dev]: {} | {} ****{} | važi do {}/{} | CVV {} | stanje {} {}",
                            customer.owner(), card.getBrand(), card.getPanLast4(),
                            String.format("%02d", card.getExpiryMonth()), card.getExpiryYear() % 100,
                            cvvCalculator.compute(seedCard.pan(), seedCard.expiryMonth(), seedCard.expiryYear()),
                            account.getBalance(), account.getCurrency());
                }
            }
        }
        log.info("Seed: kreiran 1 račun prodavca i {} računa kupaca", CUSTOMERS.size());
    }

    private Card toCard(SeedCard seedCard, Account account) {
        String pan = seedCard.pan();
        if (!LuhnValidator.isValid(pan)) {
            // ne ispisuje se PAN, samo poslednje cifre
            throw new IllegalStateException("Seed kartica ****" + last4(pan) + " ne prolazi Luhn proveru");
        }
        CardBrand brand = CardBrand.detect(pan).orElseThrow(() ->
                new IllegalStateException("Nepoznat brend za seed karticu ****" + last4(pan)));
        return Card.builder()
                .account(account)
                .panHmac(panHasher.hash(pan))
                .panLast4(last4(pan))
                .brand(brand)
                .cardholderName(seedCard.holder())
                .expiryMonth(seedCard.expiryMonth())
                .expiryYear(seedCard.expiryYear())
                .build();
    }

    private static String last4(String pan) {
        return pan.substring(pan.length() - 4);
    }
}

package com.example.acquirer_bank.support;

import com.example.acquirer_bank.common.crypto.PanHasher;
import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.Card;
import com.example.acquirer_bank.model.CardBrand;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.CardRepository;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

/** Pravi sveže račune i kartice za testove, da testovi ne dele stanje seed računa. */
public final class TestCards {

    private static final AtomicLong NEXT = new AtomicLong(700_000_000L);

    private TestCards() {}

    /** Seed kartice (vidi BankDataSeeder / README). */
    public static final String PETAR_VISA = "4111111111111111";     // 12/29, 100.000 RSD
    public static final String MARKO_VISA = "4012888888881881";     // 12/29, 100 RSD

    /** Novi jedinstven Visa PAN sa ispravnom Luhn kontrolnom cifrom. */
    public static String newPan() {
        return withCheckDigit("4" + String.format("%014d", NEXT.incrementAndGet()));
    }

    /** Dodaje Luhn kontrolnu cifru na PAN bez nje. */
    public static String withCheckDigit(String partial) {
        int sum = 0;
        boolean doubleIt = true; // cifra levo od buduće kontrolne se duplira
        for (int i = partial.length() - 1; i >= 0; i--) {
            int d = partial.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return partial + (10 - sum % 10) % 10;
    }

    public record TestCard(String pan, int expiryMonth, int expiryYear, Account account) {
        public String expiry() {
            return String.format("%02d/%02d", expiryMonth, expiryYear % 100);
        }
    }

    /** Novi račun kupca sa datim stanjem (RSD) i jednom karticom koja važi do 12/2030. */
    public static TestCard newCard(AccountRepository accounts, CardRepository cards, PanHasher hasher,
                                   String balance) {
        Account account = accounts.save(Account.builder()
                .accountNumber(String.format("%018d", NEXT.incrementAndGet()))
                .ownerName("Test kupac")
                .balance(new BigDecimal(balance))
                .currency("RSD")
                .build());
        String pan = newPan();
        cards.save(Card.builder()
                .account(account)
                .panHmac(hasher.hash(pan))
                .panLast4(pan.substring(pan.length() - 4))
                .brand(CardBrand.VISA)
                .cardholderName("TEST KUPAC")
                .expiryMonth(12)
                .expiryYear(2030)
                .build());
        return new TestCard(pan, 12, 2030, account);
    }
}

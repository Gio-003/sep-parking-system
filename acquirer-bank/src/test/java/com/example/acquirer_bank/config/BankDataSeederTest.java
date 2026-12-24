package com.example.acquirer_bank.config;

import com.example.acquirer_bank.common.crypto.PanHasher;
import com.example.acquirer_bank.common.util.AccountNumbers;
import com.example.acquirer_bank.common.util.LuhnValidator;
import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.Card;
import com.example.acquirer_bank.model.CardBrand;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.CardRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class BankDataSeederTest {

    @Autowired AccountRepository accountRepository;
    @Autowired CardRepository cardRepository;
    @Autowired PanHasher panHasher;
    @Autowired BankDataSeeder seeder;

    @Test
    void seedsMerchantAndThreeCustomers() {
        List<Account> accounts = accountRepository.findAll();

        assertThat(accounts).hasSize(4);
        assertThat(accounts).filteredOn(Account::isMerchant).singleElement()
                .satisfies(m -> assertThat(m.getMerchantId()).isEqualTo("BANK-MRC-PARKING-01"));
        assertThat(accounts).allSatisfy(a -> {
            assertThat(a.getCurrency()).isEqualTo("RSD");
            assertThat(AccountNumbers.isValid(a.getAccountNumber())).isTrue();
        });
    }

    @Test
    void allSeedPansPassLuhnAndAllBrandsArePresent() {
        List<String> pans = BankDataSeeder.CUSTOMERS.stream()
                .flatMap(c -> c.cards().stream()).map(BankDataSeeder.SeedCard::pan).toList();

        assertThat(pans).allMatch(LuhnValidator::isValid);
        assertThat(pans.stream().map(p -> CardBrand.detect(p).orElseThrow()).distinct())
                .containsExactlyInAnyOrder(CardBrand.VISA, CardBrand.MASTERCARD, CardBrand.DINACARD);
    }

    @Test
    void cardsAreStoredOnlyAsHmacAndLast4() {
        List<Card> cards = cardRepository.findAll();
        assertThat(cards).hasSize(4);

        Card visa = cardRepository.findByPanHmac(panHasher.hash("4111111111111111")).orElseThrow();
        assertThat(visa.getPanLast4()).isEqualTo("1111");
        assertThat(visa.getBrand()).isEqualTo(CardBrand.VISA);
        assertThat(cards).allSatisfy(c -> assertThat(c.getPanHmac()).hasSize(64).matches("[0-9a-f]+"));
        assertThat(cardRepository.findByPanHmac(panHasher.hash("9891000000000003")))
                .get().extracting(Card::getBrand).isEqualTo(CardBrand.DINACARD);
    }

    @Test
    void secondRunDoesNotDuplicateData() {
        seeder.run();

        assertThat(accountRepository.count()).isEqualTo(4);
        assertThat(cardRepository.count()).isEqualTo(4);
    }
}

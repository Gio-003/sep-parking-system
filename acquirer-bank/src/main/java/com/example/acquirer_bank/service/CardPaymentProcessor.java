package com.example.acquirer_bank.service;

import com.example.acquirer_bank.common.crypto.CvvCalculator;
import com.example.acquirer_bank.common.crypto.PanHasher;
import com.example.acquirer_bank.common.util.ExpiryDate;
import com.example.acquirer_bank.dto.CardPaymentRequest;
import com.example.acquirer_bank.model.*;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankTransactionRepository;
import com.example.acquirer_bank.repository.CardRepository;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;

/**
 * Obrada kartice posle iskorišćenog pokušaja: provera kartice, rezervacija i upis ishoda
 * (BankTransaction) u jednoj transakciji. Ako bilo šta pukne, rezervacija se poništava zajedno
 * sa ostatkom, a {@link #recordError} u novoj transakciji upisuje ERROR ishod.
 */
@Service
@RequiredArgsConstructor
public class CardPaymentProcessor {

    private final PaymentRequestRepository paymentRequestRepository;
    private final BankTransactionRepository bankTransactionRepository;
    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;
    private final PanHasher panHasher;
    private final CvvCalculator cvvCalculator;
    private final ExchangeRateProvider exchangeRateProvider;
    private final Clock clock;

    @Transactional
    public BankTransaction process(Long paymentRequestId, CardPaymentRequest cardData) {
        PaymentRequest pr = paymentRequestRepository.findById(paymentRequestId).orElseThrow();
        Account merchant = requireMerchant(pr);
        BigDecimal rate = exchangeRateProvider.rateFor(pr.getCurrency());
        BigDecimal amountRsd = ExchangeRateProvider.convert(pr.getAmount(), rate);

        BankTransaction.BankTransactionBuilder tx = BankTransaction.builder()
                .paymentRequest(pr)
                .merchantAccount(merchant)
                .originalAmount(pr.getAmount())
                .originalCurrency(pr.getCurrency())
                .amountRsd(amountRsd)
                .exchangeRate(rate)
                .panLast4(cardData.panLast4())
                .acquirerTimestamp(clock.instant());

        Optional<Card> card = cardRepository.findByPanHmac(panHasher.hash(cardData.pan()));
        DeclineReason decline = card.isPresent() ? checkCard(card.get(), cardData) : DeclineReason.CARD_NOT_FOUND;

        if (card.isPresent()) {
            // id računa se uzima pre rezervacije, jer ona čisti persistence context
            Account payer = card.get().getAccount();
            tx.payerAccount(payer);
            if (decline == null && !accountRepository.reserve(payer.getId(), amountRsd)) {
                decline = DeclineReason.INSUFFICIENT_FUNDS;
            }
        }
        tx.status(decline == null ? BankTransactionStatus.RESERVED : BankTransactionStatus.DECLINED)
                .declineReason(decline == null ? null : decline.name());
        return bankTransactionRepository.saveAndFlush(tx.build());
    }

    /** Upisuje ERROR ishod u novoj transakciji, posle neuspele {@link #process}. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public BankTransaction recordError(Long paymentRequestId, String panLast4) {
        PaymentRequest pr = paymentRequestRepository.findById(paymentRequestId).orElseThrow();
        return bankTransactionRepository.saveAndFlush(BankTransaction.builder()
                .paymentRequest(pr)
                .merchantAccount(requireMerchant(pr))
                .originalAmount(pr.getAmount())
                .originalCurrency(pr.getCurrency())
                .panLast4(panLast4)
                .status(BankTransactionStatus.ERROR)
                .declineReason("PROCESSING_ERROR")
                .acquirerTimestamp(clock.instant())
                .build());
    }

    /** @return razlog odbijanja ili null ako je kartica u redu */
    private DeclineReason checkCard(Card card, CardPaymentRequest cardData) {
        if (!card.isActive()) {
            return DeclineReason.CARD_INACTIVE;
        }
        // format je već proveren validacijom zahteva
        ExpiryDate expiry = ExpiryDate.parse(cardData.expiry()).orElseThrow();
        if (!expiry.matches(card.getExpiryMonth(), card.getExpiryYear())) {
            return DeclineReason.EXPIRY_MISMATCH;
        }
        if (expiry.isExpired(clock)) {
            return DeclineReason.CARD_EXPIRED;
        }
        if (!cvvCalculator.matches(cardData.pan(), card.getExpiryMonth(), card.getExpiryYear(),
                cardData.securityCode())) {
            return DeclineReason.INVALID_CVV;
        }
        return null;
    }

    private Account requireMerchant(PaymentRequest pr) {
        return accountRepository.findByMerchantId(pr.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("Račun prodavca ne postoji za " + pr.getMerchantId()));
    }
}

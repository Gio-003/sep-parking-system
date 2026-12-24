package com.example.acquirer_bank.service;

import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.BankTransactionStatus;
import com.example.acquirer_bank.model.DeclineReason;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankTransactionRepository;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Plaćanje QR kodom posle iskorišćenog pokušaja: rezervacija iznosa u RSD (utvrđenog pri
 * kreiranju, isti koji je u QR kodu) sa računa prijavljenog klijenta i upis ishoda, u jednoj
 * transakciji. Rezervacija je isti atomski UPDATE kao kod kartice, pa istovremena plaćanja sa
 * istog računa ne mogu da ga prebace u minus.
 */
@Service
@RequiredArgsConstructor
public class QrPaymentProcessor {

    private final PaymentRequestRepository paymentRequestRepository;
    private final BankTransactionRepository bankTransactionRepository;
    private final AccountRepository accountRepository;
    private final Clock clock;

    @Transactional
    public BankTransaction process(Long paymentRequestId, Long payerAccountId) {
        PaymentRequest pr = paymentRequestRepository.findById(paymentRequestId).orElseThrow();
        Account merchant = accountRepository.findByMerchantId(pr.getMerchantId()).orElseThrow(
                () -> new IllegalStateException("Račun prodavca ne postoji za " + pr.getMerchantId()));
        Account payer = accountRepository.getReferenceById(payerAccountId);
        boolean reserved = accountRepository.reserve(payerAccountId, pr.getAmountRsd());
        return bankTransactionRepository.saveAndFlush(BankTransaction.builder()
                .paymentRequest(pr)
                .payerAccount(payer)
                .merchantAccount(merchant)
                .originalAmount(pr.getAmount())
                .originalCurrency(pr.getCurrency())
                .amountRsd(pr.getAmountRsd())
                .exchangeRate(pr.getExchangeRate())
                .status(reserved ? BankTransactionStatus.RESERVED : BankTransactionStatus.DECLINED)
                .declineReason(reserved ? null : DeclineReason.INSUFFICIENT_FUNDS.name())
                .acquirerTimestamp(clock.instant())
                .build());
    }
}

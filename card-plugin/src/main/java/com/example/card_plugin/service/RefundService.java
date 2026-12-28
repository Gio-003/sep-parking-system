package com.example.card_plugin.service;

import com.example.card_plugin.dto.PaymentStatusResponse;
import com.example.card_plugin.dto.bank.BankRefundRequest;
import com.example.card_plugin.exception.CardPluginException;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.bank.BankClient;
import com.example.card_plugin.service.bank.BankRejectedException;
import com.example.card_plugin.service.bank.BankUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

/**
 * Refundacija uspešnog plaćanja, idempotentna po {@code pspTransactionId}.
 * Banka na 9082: uspeh → REFUNDED odmah; nedostupna → REFUND_PENDING, reconciler ponavlja.
 */
@Slf4j
@Service
public class RefundService {

    public record RefundResult(PaymentStatusResponse body, HttpStatus httpStatus) {
    }

    private final CardPaymentRepository repository;
    private final BankClient bankClient;
    private final BankStatusSync statusSync;
    private final Clock clock;

    public RefundService(CardPaymentRepository repository, BankClient bankClient, BankStatusSync statusSync,
                         Clock clock) {
        this.repository = repository;
        this.bankClient = bankClient;
        this.statusSync = statusSync;
        this.clock = clock;
    }

    public RefundResult refund(UUID pspTransactionId) {
        CardPayment payment = repository.findByPspTransactionId(pspTransactionId)
                .orElseThrow(() -> new CardPluginException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno"));
        return refund(payment);
    }

    public RefundResult refund(CardPayment payment) {
        if (payment.getStatus() == CardPaymentStatus.REFUNDED) {
            return new RefundResult(PaymentStatusResponse.from(payment), HttpStatus.OK);
        }
        if (payment.getStatus() != CardPaymentStatus.SUCCESS
                && payment.getStatus() != CardPaymentStatus.REFUND_PENDING) {
            throw new CardPluginException(HttpStatus.CONFLICT, "Refundacija je moguća samo za SUCCESS");
        }
        try {
            bankClient.refund(requestOf(payment));
        } catch (BankUnavailableException e) {
            log.warn("Refundacija {}: banka nije dostupna ({})", payment.getPspTransactionId(), e.getMessage());
            repository.markRefundPending(payment.getId(), clock.instant());
            CardPayment pending = repository.findById(payment.getId()).orElseThrow();
            return new RefundResult(PaymentStatusResponse.from(pending), HttpStatus.ACCEPTED);
        } catch (BankRejectedException e) {
            return afterBankRejected(payment, e);
        }
        CardPayment refunded = statusSync.applyRefunded(payment, BankStatusSync.Notify.ASYNC).payment();
        return new RefundResult(PaymentStatusResponse.from(refunded), HttpStatus.OK);
    }

    /** Reconciler: ponovi refundaciju; true ako je ovaj prolaz upisao REFUNDED. */
    public boolean retry(CardPayment payment) {
        try {
            RefundResult result = refund(payment);
            return result.body().status() == CardPaymentStatus.REFUNDED;
        } catch (CardPluginException e) {
            log.warn("Reconciler refundacija {}: {}", payment.getPspTransactionId(), e.getReason());
            return false;
        }
    }

    private RefundResult afterBankRejected(CardPayment payment, BankRejectedException e) {
        try {
            BankStatusSync.SyncResult sync = statusSync.confirmRefund(
                    repository.findById(payment.getId()).orElseThrow());
            if (sync.payment().getStatus() == CardPaymentStatus.REFUNDED) {
                return new RefundResult(PaymentStatusResponse.from(sync.payment()), HttpStatus.OK);
            }
        } catch (BankUnavailableException unavailable) {
            repository.markRefundPending(payment.getId(), clock.instant());
            CardPayment pending = repository.findById(payment.getId()).orElseThrow();
            return new RefundResult(PaymentStatusResponse.from(pending), HttpStatus.ACCEPTED);
        }
        log.warn("Banka je odbila refundaciju {} (HTTP {})", payment.getPspTransactionId(), e.getBankStatus());
        throw new CardPluginException(HttpStatus.CONFLICT, "Refundacija je moguća samo za SUCCESS");
    }

    private static BankRefundRequest requestOf(CardPayment payment) {
        return new BankRefundRequest(payment.getGlobalTransactionId(), payment.getAcquirerMerchantId(),
                payment.getStan(), payment.getPspTimestamp());
    }
}

package com.example.acquirer_bank.service;

import com.example.acquirer_bank.dto.PaymentStatus;
import com.example.acquirer_bank.dto.RefundRequest;
import com.example.acquirer_bank.dto.RefundResponse;
import com.example.acquirer_bank.exception.BankException;
import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.BankTransactionStatus;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankTransactionRepository;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.temporal.ChronoUnit;

/**
 * Refundacija kartičnog (i QR) plaćanja: samo {@code RESERVED} otpušta rezervaciju.
 * Drugi poziv za isti red vraća {@code REFUNDED} i ne dira {@code reserved_amount} ponovo.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundService {

    private final BankTransactionRepository transactions;
    private final PaymentRequestRepository paymentRequests;
    private final AccountRepository accounts;

    @Transactional
    public RefundResponse refund(RefundRequest request) {
        BankTransaction tx = lock(request);
        if (tx.getStatus() == BankTransactionStatus.REFUNDED) {
            return response(tx);
        }
        if (tx.getStatus() != BankTransactionStatus.RESERVED) {
            throw new BankException(HttpStatus.CONFLICT, "Refundacija je moguća samo za RESERVED");
        }
        if (tx.getPayerAccount() == null || tx.getAmountRsd() == null) {
            throw new BankException(HttpStatus.CONFLICT, "Refundacija je moguća samo za RESERVED");
        }
        Long payerId = tx.getPayerAccount().getId();
        var amountRsd = tx.getAmountRsd();
        Long txId = tx.getId();
        if (transactions.markRefunded(txId, BankTransactionStatus.RESERVED, BankTransactionStatus.REFUNDED) != 1) {
            BankTransaction current = reload(txId);
            if (current.getStatus() == BankTransactionStatus.REFUNDED) {
                return response(current);
            }
            throw new BankException(HttpStatus.CONFLICT, "Refundacija je moguća samo za RESERVED");
        }
        if (!accounts.release(payerId, amountRsd)) {
            throw new IllegalStateException("Rezervacija nije mogla da se otpusti za transakciju " + txId);
        }
        BankTransaction refunded = reload(txId);
        log.info("Refundacija {}: RESERVED -> REFUNDED ({} RSD)", refunded.getGlobalTransactionId(), amountRsd);
        return response(refunded);
    }

    private BankTransaction lock(RefundRequest request) {
        if (!request.hasGlobalId() && !request.hasMerchantKey()) {
            throw new BankException(HttpStatus.BAD_REQUEST,
                    "Potreban je globalTransactionId ili merchantId, stan i pspTimestamp");
        }
        BankTransaction byGtid = request.hasGlobalId()
                ? transactions.findForUpdateByGlobalTransactionId(request.globalTransactionId()).orElse(null)
                : null;
        BankTransaction byKey = request.hasMerchantKey() ? lockByMerchantKey(request) : null;
        if (request.hasGlobalId() && request.hasMerchantKey()) {
            if (byGtid == null || byKey == null || !byGtid.getId().equals(byKey.getId())) {
                throw new BankException(HttpStatus.NOT_FOUND, "Transakcija nije pronađena");
            }
            return byGtid;
        }
        BankTransaction tx = byGtid != null ? byGtid : byKey;
        if (tx == null) {
            throw new BankException(HttpStatus.NOT_FOUND, "Transakcija nije pronađena");
        }
        return tx;
    }

    private BankTransaction lockByMerchantKey(RefundRequest request) {
        PaymentRequest pr = paymentRequests.findByMerchantIdAndStanAndPspTimestamp(
                request.merchantId(), request.stan(),
                request.pspTimestamp().truncatedTo(ChronoUnit.MICROS)).orElse(null);
        if (pr == null) {
            return null;
        }
        return transactions.findForUpdateByPaymentRequestId(pr.getId()).orElse(null);
    }

    private BankTransaction reload(Long id) {
        return transactions.findFetchedById(id).orElseThrow();
    }

    private static RefundResponse response(BankTransaction tx) {
        PaymentRequest pr = tx.getPaymentRequest();
        return new RefundResponse(pr.getPaymentId(), pr.getMerchantId(), pr.getStan(), pr.getPspTimestamp(),
                tx.getGlobalTransactionId(), tx.getOriginalAmount(), tx.getOriginalCurrency(),
                PaymentStatus.REFUNDED);
    }
}

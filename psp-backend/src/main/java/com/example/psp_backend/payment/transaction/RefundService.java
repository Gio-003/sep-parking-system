package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.common.exception.BusinessException;
import com.example.psp_backend.payment.plugin.PluginClient;
import com.example.psp_backend.payment.plugin.PluginClient.RefundOutcome;
import com.example.psp_backend.payment.plugin.PluginClient.RefundPending;
import com.example.psp_backend.payment.plugin.PluginClient.RefundRejected;
import com.example.psp_backend.payment.plugin.PluginClient.RefundUnavailable;
import com.example.psp_backend.payment.plugin.PluginClient.Refunded;
import com.example.psp_backend.payment.plugin.PluginPaymentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Refundacija SUCCESS transakcije prodavca. Idempotentna po {@code pspTransactionId}.
 * SUCCESS → REFUND_PENDING ide pre poziva plugina; plugin 200 odmah zatvara REFUNDED,
 * 202 ostavlja REFUND_PENDING dok plugin ne javi ishod.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    public record RefundResult(PspTransaction transaction, HttpStatus httpStatus) {
    }

    private final PspTransactionRepository transactions;
    private final TransactionTransitions transitions;
    private final PluginClient plugins;

    public RefundService(PspTransactionRepository transactions, TransactionTransitions transitions,
                         PluginClient plugins) {
        this.transactions = transactions;
        this.transitions = transitions;
        this.plugins = plugins;
    }

    public RefundResult refund(Long clientId, UUID pspTransactionId) {
        PspTransaction current = transactions.findByPspTransactionIdAndClientId(pspTransactionId, clientId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Transakcija ne postoji"));
        if (current.getStatus() == TransactionStatus.REFUNDED) {
            return new RefundResult(current, HttpStatus.OK);
        }
        TransactionTransitions.Outcome started = transitions.startRefund(pspTransactionId, clientId);
        if (started.result() == TransactionTransitions.Result.NOT_FOUND) {
            throw new BusinessException(HttpStatus.NOT_FOUND, started.message());
        }
        if (started.result() == TransactionTransitions.Result.CONFLICT) {
            throw new BusinessException(HttpStatus.CONFLICT, started.message());
        }
        PspTransaction pending = reload(pspTransactionId);
        if (pending.getStatus() == TransactionStatus.REFUNDED) {
            return new RefundResult(pending, HttpStatus.OK);
        }
        return afterPlugin(pending);
    }

    /**
     * Reconciler: ponovo šalje {@code POST refund} pluginu (idempotentno). Sam upit statusa nije
     * dovoljan: ako je plugin bio dole pri prvom pozivu, i dalje javlja {@code SUCCESS}.
     */
    public void reconcile(PspTransaction pending) {
        try {
            RefundResult result = afterPlugin(pending);
            if (result.transaction().getStatus() == TransactionStatus.REFUNDED) {
                return;
            }
        } catch (BusinessException e) {
            log.warn("Reconciler refundacija {}: {}", pending.getPspTransactionId(), e.getReason());
        }
        Optional<PluginPaymentStatus> reply = plugins.status(pending.getPaymentMethod(), pending.getPspTransactionId());
        if (reply.isPresent() && "REFUNDED".equals(reply.get().status())) {
            PluginPaymentStatus r = reply.get();
            transitions.applyPluginStatus(pending.getPspTransactionId(), pending.getPaymentMethod(),
                    new PluginStatusReport(TransactionStatus.REFUNDED, r.paymentId(), null, null,
                            r.globalTransactionId(), r.acquirerTimestamp()),
                    pending.getPaymentMethod() + " (upit Core-a)");
        }
    }

    private RefundResult afterPlugin(PspTransaction pending) {
        RefundOutcome outcome = plugins.refund(pending.getPaymentMethod(), pending.getPspTransactionId());
        if (outcome instanceof Refunded) {
            transitions.completeRefund(pending.getPspTransactionId(), pending.getPaymentMethod());
            return new RefundResult(reload(pending.getPspTransactionId()), HttpStatus.OK);
        }
        if (outcome instanceof RefundPending) {
            return new RefundResult(reload(pending.getPspTransactionId()), HttpStatus.ACCEPTED);
        }
        if (outcome instanceof RefundRejected) {
            Optional<PluginPaymentStatus> reply = plugins.status(pending.getPaymentMethod(),
                    pending.getPspTransactionId());
            if (reply.isPresent() && "REFUNDED".equals(reply.get().status())) {
                transitions.completeRefund(pending.getPspTransactionId(), pending.getPaymentMethod());
                return new RefundResult(reload(pending.getPspTransactionId()), HttpStatus.OK);
            }
            log.warn("Plugin {} je odbio refundaciju {}", pending.getPaymentMethod(), pending.getPspTransactionId());
            throw new BusinessException(HttpStatus.CONFLICT, "Refundacija je moguća samo za SUCCESS");
        }
        String reason = outcome instanceof RefundUnavailable u ? u.reason() : "nedostupan";
        log.warn("Refundacija {}: plugin nije potvrdio ({})", pending.getPspTransactionId(), reason);
        return new RefundResult(reload(pending.getPspTransactionId()), HttpStatus.ACCEPTED);
    }

    private PspTransaction reload(UUID pspTransactionId) {
        return transactions.findByPspTransactionId(pspTransactionId).orElseThrow();
    }
}

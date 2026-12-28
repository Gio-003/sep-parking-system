package com.example.parking_backend.payment;

import com.example.parking_backend.order.EventSource;
import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Refundacija porudžbina u {@code REFUND_PENDING} (prva kupovina i produženje). Poziva PSP
 * {@code POST /api/v1/transactions/{id}/refund} (idempotentno). {@code 200} odmah zatvara
 * {@code REFUNDED}; {@code 202} ostavlja refundaciju dok ne stigne webhook ili upit statusa.
 * PSP nedostupan: porudžbina ostaje, sledeći prolaz ponavlja.
 */
@Slf4j
@Service
public class RefundService {

    private static final int BATCH_SIZE = 50;

    private final ParkingOrderRepository orders;
    private final PspClient psp;
    private final PaymentOutcomeService outcomes;

    public RefundService(ParkingOrderRepository orders, PspClient psp, PaymentOutcomeService outcomes) {
        this.orders = orders;
        this.psp = psp;
        this.outcomes = outcomes;
    }

    public int retryPending() {
        List<String> ids = orders.findRefundPending(PageRequest.of(0, BATCH_SIZE));
        int closed = 0;
        for (String merchantOrderId : ids) {
            try {
                if (retryOne(merchantOrderId)) {
                    closed++;
                }
            } catch (RuntimeException e) {
                log.error("Refundacija porudžbine {} nije uspela", merchantOrderId, e);
            }
        }
        return closed;
    }

    private boolean retryOne(String merchantOrderId) {
        ParkingOrder order = orders.findByMerchantOrderId(merchantOrderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.REFUND_PENDING) {
            return false;
        }
        if (order.getPspTransactionId() == null) {
            log.error("Porudžbina {} je REFUND_PENDING bez pspTransactionId", merchantOrderId);
            return false;
        }
        PspClient.RefundOutcome outcome = psp.refund(order.getPspTransactionId());
        if (outcome instanceof PspClient.Refunded refunded) {
            PaymentOutcomeService.Result result =
                    outcomes.apply(PaymentOutcome.from(refunded.transaction()), EventSource.SYSTEM);
            log.info("Refundacija {}: PSP 200 -> {}", merchantOrderId, result);
            return result == PaymentOutcomeService.Result.APPLIED
                    || result == PaymentOutcomeService.Result.UNCHANGED;
        }
        if (outcome instanceof PspClient.RefundPending) {
            log.info("Refundacija {}: PSP 202, čeka se webhook", merchantOrderId);
            return false;
        }
        if (outcome instanceof PspClient.RefundRejected rejected) {
            log.error("Refundacija {}: PSP je odbio ({})", merchantOrderId, rejected.reason());
            return false;
        }
        log.warn("Refundacija {}: PSP nije dostupan ({})", merchantOrderId,
                ((PspClient.RefundUnavailable) outcome).reason());
        return false;
    }
}

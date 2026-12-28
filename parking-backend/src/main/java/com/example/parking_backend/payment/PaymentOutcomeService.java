package com.example.parking_backend.payment;

import com.example.parking_backend.order.EventSource;
import com.example.parking_backend.order.OrderStatus;
import com.example.parking_backend.order.OrderTransitions;
import com.example.parking_backend.order.ParkingOrder;
import com.example.parking_backend.order.ParkingOrderRepository;
import com.example.parking_backend.order.OrderType;
import com.example.parking_backend.session.ExtensionApplyService;
import com.example.parking_backend.session.SessionActivator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Primena ishoda koji javlja PSP (webhook ili upit statusa) na porudžbinu. Idempotentno: isti
 * ishod dva puta ne menja ništa, a završni status se ne prepisuje drugim.
 * <ul>
 *   <li>SUCCESS → aktivacija sesije i PAID (ili REFUND_PENDING ako sesija ne može da se aktivira)</li>
 *   <li>FAILED, ERROR → FAILED (ERROR uz poruku da je došlo do greške)</li>
 *   <li>EXPIRED → EXPIRED</li>
 *   <li>INITIATED, REDIRECTED → porudžbina ostaje bez ishoda (CREATED prelazi u PENDING)</li>
 *   <li>REFUND_PENDING → porudžbina ostaje u refundaciji</li>
 *   <li>REFUNDED → porudžbina i produženje REFUNDED</li>
 * </ul>
 * Pre svega se proverava da {@code pspTransactionId}, iznos i valuta odgovaraju porudžbini: iznos
 * se nikad ne uzima iz poruke, nego se poredi sa iznosom koji je parking sam izračunao.
 */
@Slf4j
@Service
public class PaymentOutcomeService {

    public enum Result {
        /** status porudžbine je promenjen */
        APPLIED,
        /** porudžbina je već u tom statusu (ponovljen događaj) */
        UNCHANGED,
        /** ishod još nije poznat */
        STILL_PENDING,
        /** porudžbina ne postoji */
        NOT_FOUND,
        /** pspTransactionId, iznos ili valuta se ne poklapaju */
        MISMATCH,
        /** porudžbina je već u drugom završnom statusu */
        CONFLICT,
        /** nepoznat status */
        IGNORED
    }

    private final ParkingOrderRepository orders;
    private final OrderTransitions transitions;
    private final SessionActivator activator;
    private final ExtensionApplyService extensions;
    private final Clock clock;

    public PaymentOutcomeService(ParkingOrderRepository orders, OrderTransitions transitions,
                                 SessionActivator activator, ExtensionApplyService extensions, Clock clock) {
        this.orders = orders;
        this.transitions = transitions;
        this.activator = activator;
        this.extensions = extensions;
        this.clock = clock;
    }

    @Transactional
    public Result apply(PaymentOutcome outcome, EventSource source) {
        if (outcome.merchantOrderId() == null) {
            return Result.NOT_FOUND;
        }
        ParkingOrder order = orders.findForUpdate(outcome.merchantOrderId()).orElse(null);
        if (order == null) {
            log.warn("PSP ({}) javlja {} za nepoznatu porudžbinu {}", source, outcome.status(), outcome.merchantOrderId());
            return Result.NOT_FOUND;
        }
        String mismatch = mismatch(order, outcome);
        if (mismatch != null) {
            log.warn("PSP ({}) za porudžbinu {}: {}; ništa se ne menja", source, order.getMerchantOrderId(), mismatch);
            return Result.MISMATCH;
        }
        OrderStatus target = target(outcome.status());
        if (target == null) {
            log.warn("PSP ({}) javlja nepoznat status {} za porudžbinu {}", source, outcome.status(),
                    order.getMerchantOrderId());
            return Result.IGNORED;
        }
        Instant now = clock.instant();
        if (order.getPspTransactionId() == null) {
            // odgovor na init nije stigao do parkinga, ali PSP transakcija postoji
            order.setPspTransactionId(outcome.pspTransactionId());
        }
        if (target == OrderStatus.REFUNDED) {
            return refunded(order, source, now);
        }
        if (target == OrderStatus.REFUND_PENDING) {
            if (order.getStatus() == OrderStatus.REFUND_PENDING || order.getStatus() == OrderStatus.REFUNDED) {
                return Result.UNCHANGED;
            }
            log.warn("PSP ({}) javlja REFUND_PENDING za porudžbinu {} koja je {}", source,
                    order.getMerchantOrderId(), order.getStatus());
            return Result.CONFLICT;
        }
        if (target == OrderStatus.PENDING) {
            if (order.getStatus() == OrderStatus.CREATED) {
                transitions.change(order, OrderStatus.PENDING, source, "PSP: " + outcome.status(), now);
                return Result.APPLIED;
            }
            return order.getStatus().isFinal() ? Result.CONFLICT : Result.STILL_PENDING;
        }
        if (order.getStatus().isFinal()) {
            boolean same = order.getStatus() == target
                    || (target == OrderStatus.PAID && (order.getStatus() == OrderStatus.REFUND_PENDING
                    || order.getStatus() == OrderStatus.REFUNDED));
            if (!same) {
                log.warn("PSP ({}) javlja {} za porudžbinu {} koja je već {}", source, outcome.status(),
                        order.getMerchantOrderId(), order.getStatus());
            }
            return same ? Result.UNCHANGED : Result.CONFLICT;
        }

        order.setPaymentMethod(outcome.paymentMethod());
        order.setGlobalTransactionId(outcome.globalTransactionId());
        order.setAcquirerTimestamp(outcome.acquirerTimestamp());
        if (target == OrderStatus.PAID) {
            paid(order, source, now);
        } else {
            String reason = target == OrderStatus.EXPIRED ? "Rok za plaćanje je istekao"
                    : "ERROR".equals(outcome.status()) ? "Došlo je do greške pri plaćanju" : "Plaćanje je odbijeno";
            if (order.getType() == OrderType.EXTENSION) {
                extensions.unpaid(order, target, reason, source, now);
            } else {
                order.setStatusReason(reason);
                transitions.change(order, target, source, reason, now);
            }
        }
        return Result.APPLIED;
    }

    private void paid(ParkingOrder order, EventSource source, Instant now) {
        if (order.getType() == OrderType.EXTENSION) {
            extensions.paid(order, source, now);
            return;
        }
        SessionActivator.Result result = activator.activate(order, now);
        if (result instanceof SessionActivator.Activated activated) {
            order.setSession(activated.session());
            transitions.change(order, OrderStatus.PAID, source,
                    "Sesija " + activated.session().getId() + " aktivirana", now);
        } else {
            String reason = ((SessionActivator.Rejected) result).reason();
            order.setStatusReason(reason + ". Iznos će biti vraćen.");
            transitions.change(order, OrderStatus.REFUND_PENDING, source, reason, now);
        }
    }

    private Result refunded(ParkingOrder order, EventSource source, Instant now) {
        if (order.getStatus() == OrderStatus.REFUNDED) {
            return Result.UNCHANGED;
        }
        if (order.getStatus() != OrderStatus.REFUND_PENDING && order.getStatus() != OrderStatus.PAID) {
            log.warn("PSP ({}) javlja REFUNDED za porudžbinu {} koja je {}", source, order.getMerchantOrderId(),
                    order.getStatus());
            return Result.CONFLICT;
        }
        order.setStatusReason("Iznos je vraćen.");
        if (order.getType() == OrderType.EXTENSION) {
            extensions.refunded(order, now);
        }
        transitions.change(order, OrderStatus.REFUNDED, source, "Refundacija završena", now);
        return Result.APPLIED;
    }

    private static String mismatch(ParkingOrder order, PaymentOutcome outcome) {
        if (order.getPspTransactionId() != null && !order.getPspTransactionId().equals(outcome.pspTransactionId())) {
            return "pspTransactionId se ne poklapa";
        }
        if (outcome.amount() == null || order.getAmount().compareTo(outcome.amount()) != 0) {
            return "iznos se ne poklapa (porudžbina " + order.getAmount().toPlainString() + ", PSP "
                    + (outcome.amount() == null ? "null" : outcome.amount().toPlainString()) + ")";
        }
        if (!Objects.equals(order.getCurrency(), outcome.currency())) {
            return "valuta se ne poklapa";
        }
        return null;
    }

    private static OrderStatus target(String pspStatus) {
        if (pspStatus == null) {
            return null;
        }
        return switch (pspStatus) {
            case "SUCCESS" -> OrderStatus.PAID;
            case "FAILED", "ERROR" -> OrderStatus.FAILED;
            case "EXPIRED" -> OrderStatus.EXPIRED;
            case "INITIATED", "REDIRECTED" -> OrderStatus.PENDING;
            case "REFUND_PENDING" -> OrderStatus.REFUND_PENDING;
            case "REFUNDED" -> OrderStatus.REFUNDED;
            default -> null;
        };
    }
}

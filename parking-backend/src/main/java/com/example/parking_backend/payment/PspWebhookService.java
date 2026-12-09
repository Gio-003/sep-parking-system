package com.example.parking_backend.payment;

import com.example.parking_backend.order.EventSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Obrada webhook-a sa već proverenim potpisom. Događaj i njegova obrada se upisuju u istoj DB
 * transakciji: ponovljen {@code eventId} se preskače, a dva istovremena prijema istog događaja
 * ne mogu oba da prođu (jedinstven {@code event_id}).
 */
@Slf4j
@Service
public class PspWebhookService {

    static final String EVENT_TYPE = "transaction.status";

    private final ReceivedWebhookRepository received;
    private final PaymentOutcomeService outcomes;
    private final Clock clock;

    public PspWebhookService(ReceivedWebhookRepository received, PaymentOutcomeService outcomes, Clock clock) {
        this.received = received;
        this.outcomes = outcomes;
        this.clock = clock;
    }

    @Transactional
    public String handle(PspWebhookEvent event) {
        if (received.existsByEventId(event.eventId())) {
            log.info("Webhook {} je već obrađen (porudžbina {})", event.eventId(), event.merchantOrderId());
            return "DUPLICATE";
        }
        String result;
        if (!EVENT_TYPE.equals(event.eventType())) {
            log.warn("Webhook {}: nepoznat tip događaja {}", event.eventId(), event.eventType());
            result = "IGNORED";
        } else {
            result = outcomes.apply(PaymentOutcome.from(event), EventSource.PSP_WEBHOOK).name();
        }
        received.save(ReceivedWebhook.builder()
                .eventId(event.eventId())
                .merchantOrderId(event.merchantOrderId())
                .status(event.status())
                .result(result)
                .receivedAt(clock.instant())
                .build());
        log.info("Webhook {}: {} za porudžbinu {} -> {}", event.eventId(), event.status(), event.merchantOrderId(),
                result);
        return result;
    }
}

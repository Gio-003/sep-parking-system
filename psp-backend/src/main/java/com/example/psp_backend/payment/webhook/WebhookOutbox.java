package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.payment.transaction.PspTransaction;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * Upis webhook događaja u outbox. Poziva ga samo TransactionTransitions, u DB transakciji
 * prelaza u završni status ({@code MANDATORY}), pa događaj postoji ako i samo ako je prelaz
 * upisan. Slanje radi WebhookDispatcher.
 */
@Component
public class WebhookOutbox {

    private final WebhookDeliveryRepository deliveries;
    private final JsonMapper json;

    public WebhookOutbox(WebhookDeliveryRepository deliveries, JsonMapper json) {
        this.deliveries = deliveries;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public WebhookDelivery enqueue(PspTransaction t, Instant now) {
        if (!t.getStatus().sendsWebhook()) {
            throw new IllegalStateException("Webhook se šalje samo za status koji prodavac treba da vidi");
        }
        UUID eventId = UUID.randomUUID();
        WebhookEvent event = new WebhookEvent(eventId, WebhookEvent.TYPE, t.getPspTransactionId(),
                t.getMerchantOrderId(), t.getStatus(), t.getAmount().setScale(2, RoundingMode.UNNECESSARY),
                t.getCurrency(), t.getPaymentMethod(), t.getGlobalTransactionId(), t.getAcquirerTimestamp(), now);
        return deliveries.save(WebhookDelivery.builder()
                .eventId(eventId)
                .transaction(t)
                .client(t.getClient())
                .payload(json.writeValueAsString(event))
                .status(WebhookDeliveryStatus.PENDING)
                .attempts(0)
                .nextAttemptAt(now)
                .createdAt(now)
                .build());
    }
}

package com.example.psp_backend.payment.webhook;

public enum WebhookDeliveryStatus {
    /** čeka slanje ili ponovni pokušaj */
    PENDING,
    /** prodavac je odgovorio 2xx */
    DELIVERED,
    /** svi pokušaji su potrošeni; prodavac status može da sazna upitom GET /api/v1/transactions */
    FAILED
}

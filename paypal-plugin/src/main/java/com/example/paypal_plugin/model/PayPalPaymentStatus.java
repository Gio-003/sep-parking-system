package com.example.paypal_plugin.model;

/**
 * {@code INITIATED}: order još nije napravljen. {@code PENDING}: čeka kupca. {@code CAPTURING}:
 * capture je pokrenut i ishod još nije potvrđen (od tada otkazivanje i istek više nisu mogući).
 */
public enum PayPalPaymentStatus {
    INITIATED,
    PENDING,
    CAPTURING,
    SUCCESS,
    FAILED,
    ERROR,
    EXPIRED;

    public boolean isFinal() {
        return this != INITIATED && this != PENDING && this != CAPTURING;
    }
}

package com.example.psp_backend.payment.transaction;

/**
 * Status PSP transakcije (vidi docs/parking-psp-api.md, "Statusi transakcije").
 * INITIATED → REDIRECTED → ishod plaćanja. SUCCESS sme da pređe u refundaciju.
 */
public enum TransactionStatus {
    /** napravljena na zahtev prodavca, kupac još nije izabrao način plaćanja */
    INITIATED,
    /** kupac je poslat na stranicu servisa za plaćanje (forma banke, …) */
    REDIRECTED,
    SUCCESS,
    FAILED,
    ERROR,
    EXPIRED,
    /** prodavac je zatražio refundaciju, plugin još nije potvrdio */
    REFUND_PENDING,
    /** plaćanje je refundirano */
    REFUNDED;

    /** Ishod plaćanja. {@code SUCCESS} i dalje sme u refundaciju; ostali se ne menjaju. */
    public boolean isFinal() {
        return this == SUCCESS || this == FAILED || this == ERROR || this == EXPIRED || this == REFUNDED;
    }

    /** Status za koji se šalje webhook, uključujući {@code REFUND_PENDING}. */
    public boolean sendsWebhook() {
        return isFinal() || this == REFUND_PENDING;
    }
}

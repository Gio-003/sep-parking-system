package com.example.psp_backend.payment.transaction;

/**
 * Status PSP transakcije (vidi docs/parking-psp-api.md, "Statusi transakcije").
 * INITIATED → REDIRECTED → jedan od završnih. Završni status se više ne menja.
 */
public enum TransactionStatus {
    /** napravljena na zahtev prodavca, kupac još nije izabrao način plaćanja */
    INITIATED,
    /** kupac je poslat na stranicu servisa za plaćanje (forma banke, …) */
    REDIRECTED,
    SUCCESS,
    FAILED,
    ERROR,
    EXPIRED;

    public boolean isFinal() {
        return this == SUCCESS || this == FAILED || this == ERROR || this == EXPIRED;
    }
}

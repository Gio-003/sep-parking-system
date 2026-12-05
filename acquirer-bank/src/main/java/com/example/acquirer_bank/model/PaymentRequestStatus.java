package com.example.acquirer_bank.model;

public enum PaymentRequestStatus {
    /** PAYMENT_URL je izdat, forma još nije poslata. */
    CREATED,
    /** Iskorišćen jedini dozvoljeni pokušaj plaćanja. */
    USED,
    /** Isteklo vreme za plaćanje pre nego što je forma poslata. */
    EXPIRED
}

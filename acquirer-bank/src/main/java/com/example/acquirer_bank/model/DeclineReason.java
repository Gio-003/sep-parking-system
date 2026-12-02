package com.example.acquirer_bank.model;

/**
 * Interni razlog odbijanja. Čuva se u BankTransaction.declineReason i ide u log,
 * ali se kupcu ne prikazuje (dobija samo opštu poruku, da forma ne bi otkrivala
 * koji je podatak kartice pogrešan).
 */
public enum DeclineReason {
    CARD_NOT_FOUND,
    CARD_INACTIVE,
    EXPIRY_MISMATCH,
    CARD_EXPIRED,
    INVALID_CVV,
    INSUFFICIENT_FUNDS
}

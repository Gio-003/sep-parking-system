package com.example.acquirer_bank.model;

public enum BankTransactionStatus {
    /** Sredstva su rezervisana; po specifikaciji se time kupovina smatra završenom. */
    RESERVED,
    /** Odbijeno: pogrešni podaci kartice, istekla kartica, nedovoljno sredstava... */
    DECLINED,
    /** Tehnička greška pri obradi. */
    ERROR,
    /** Rezervacija je otpuštena: refundacija uspešnog plaćanja. */
    REFUNDED
}

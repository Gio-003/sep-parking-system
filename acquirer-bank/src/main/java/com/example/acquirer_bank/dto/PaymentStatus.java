package com.example.acquirer_bank.dto;

/** Status plaćanja kako ga banka saopštava PSP-u (callback i upit za status) i formi. */
public enum PaymentStatus {
    /** Forma je izdata i čeka kupca, ili se pokušaj upravo obrađuje. */
    PENDING,
    /** Sredstva su rezervisana: plaćanje je uspelo. */
    RESERVED,
    /** Plaćanje je odbijeno (podaci kartice, istekla kartica, nedovoljno sredstava...). */
    DECLINED,
    /** Tehnička greška u banci; ishod nije uspeh. */
    ERROR,
    /** Kupac nije platio pre isteka forme. */
    EXPIRED,
    /** Uspešno plaćanje je refundirano; rezervacija je otpuštena. */
    REFUNDED
}

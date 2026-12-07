package com.example.psp_backend.payment.transaction;

/** Ko je izazvao promenu statusa transakcije (audit, PCI DSS 10). */
public enum EventSource {
    /** prodavac (parking) preko /api/v1/** */
    MERCHANT,
    /** kupac na stranici za izbor načina plaćanja */
    CHECKOUT,
    /** plugin načina plaćanja (detalj nosi kod metode, npr. CARD) */
    PLUGIN,
    /** sam PSP, npr. istek roka */
    SYSTEM
}

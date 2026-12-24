package com.example.parking_backend.order;

/** Ko je izazvao promenu statusa (audit trag). */
public enum EventSource {
    /** korisnik u aplikaciji */
    USER,
    /** webhook PSP-a */
    PSP_WEBHOOK,
    /** upit statusa PSP-u (webhook kasni) */
    PSP_STATUS,
    /** odgovor PSP-a na init */
    PSP_INIT,
    /** pozadinski posao (istek sesije, napuštena porudžbina) */
    SYSTEM
}

package com.example.paypal_plugin.model;

/** Kako je Core odgovorio na završni status; posle bilo koje vrednosti status se više ne šalje. */
public enum CoreNotifyResult {
    /** Core je primio status (2xx). */
    ACCEPTED,
    /** Core već ima drugi završni status (409). */
    CONFLICT,
    /** Core ne zna za transakciju (404). */
    NOT_FOUND,
    /** Core je ishod saznao iz sinhronog odgovora na init (PayPal je odbio init). */
    INIT_RESPONSE
}

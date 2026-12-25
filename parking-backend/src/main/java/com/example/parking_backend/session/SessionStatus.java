package com.example.parking_backend.session;

public enum SessionStatus {
    ACTIVE,
    /** istekla, ali produženje pokrenuto pre isteka još čeka ishod plaćanja (KO) */
    GRACE,
    EXPIRED
}

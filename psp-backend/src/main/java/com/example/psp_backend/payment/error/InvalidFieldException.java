package com.example.psp_backend.payment.error;

/**
 * Polje zahteva koje prolazi Bean Validation, ali ne i proveru koja zavisi od stanja servera
 * (npr. vreme porudžbine u odnosu na sat PSP-a). Daje 400 sa jednim {@code fieldErrors} unosom.
 */
public class InvalidFieldException extends RuntimeException {

    private final String field;

    public InvalidFieldException(String field, String message) {
        super(message, null, false, false);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}

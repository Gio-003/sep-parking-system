package com.example.card_plugin.service.bank;

/**
 * Banka nije dostupna, nije odgovorila na vreme, vratila je 5xx ili neispravan odgovor.
 * Ishod je nepoznat, pa isti zahtev sme da se ponovi (banka je idempotentna po
 * merchantId + STAN + PSP_TIMESTAMP).
 */
public class BankUnavailableException extends RuntimeException {

    public BankUnavailableException(String message) {
        super(message);
    }

    public BankUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

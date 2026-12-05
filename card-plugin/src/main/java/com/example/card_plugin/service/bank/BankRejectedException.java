package com.example.card_plugin.service.bank;

/**
 * Banka je odgovorila 4xx: zahtev je definitivno odbijen i ponavljanje istog zahteva ne pomaže.
 * {@code bankMessage} je poruka banke (njen tekst, ne vrednosti iz zahteva), može biti null.
 */
public class BankRejectedException extends RuntimeException {

    private final int bankStatus;
    private final String bankMessage;

    public BankRejectedException(int bankStatus, String bankMessage) {
        super("Banka je odbila zahtev: HTTP " + bankStatus);
        this.bankStatus = bankStatus;
        this.bankMessage = bankMessage;
    }

    public int getBankStatus() {
        return bankStatus;
    }

    public String getBankMessage() {
        return bankMessage;
    }
}

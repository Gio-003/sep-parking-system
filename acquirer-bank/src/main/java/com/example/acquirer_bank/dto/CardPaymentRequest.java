package com.example.acquirer_bank.dto;

import com.example.acquirer_bank.common.util.ExpiryDate;
import com.example.acquirer_bank.common.util.ValidPan;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Podaci kartice sa forme (PAN, SECURITY_CODE, CARD_HOLDER_NAME, EXPIRY). Iznos se namerno
 * ne prima: banka ga čita iz svog PaymentRequest-a.
 * <p>
 * PCI DSS: ovaj objekat se nikad ne čuva i ne loguje; {@link #toString()} maskira PAN i CVV.
 */
public record CardPaymentRequest(
        @NotBlank(message = "Broj kartice je obavezan") @ValidPan String pan,
        @NotNull(message = "Sigurnosni kod je obavezan")
        @Pattern(regexp = "^\\d{3}$", message = "Sigurnosni kod mora imati 3 cifre") String securityCode,
        @NotNull(message = "Ime vlasnika kartice je obavezno")
        @Pattern(regexp = "^[\\p{L} '\\-]{2,50}$",
                message = "Ime vlasnika: 2-50 karaktera, samo slova, razmak, crtica i apostrof") String cardHolderName,
        @NotNull(message = "Datum isteka je obavezan")
        @Pattern(regexp = ExpiryDate.REGEX, message = "Datum isteka mora biti u formatu MM/YY") String expiry) {

    /** Poslednje 4 cifre, jedini deo PAN-a koji sme u log i bazu. */
    public String panLast4() {
        String digits = pan == null ? "" : pan.replace(" ", "");
        return digits.length() < 4 ? null : digits.substring(digits.length() - 4);
    }

    @Override
    public String toString() {
        return "CardPaymentRequest[pan=****" + panLast4() + ", securityCode=***, cardHolderName="
                + cardHolderName + ", expiry=" + expiry + "]";
    }
}

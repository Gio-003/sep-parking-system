package com.example.acquirer_bank.common.crypto;

import com.example.acquirer_bank.common.util.LuhnValidator;
import com.example.acquirer_bank.config.BankSecurityProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Računa CVV iz PAN-a i datuma isteka pomoću tajnog CVK ključa, po uzoru na to kako
 * banke izdavaoci izvode CVV2. Zato CVV ne mora (i ne sme) da se čuva: pri plaćanju
 * se ponovo izračuna i uporedi sa unetim (PCI DSS 3.3.1).
 */
@Component
public class CvvCalculator {

    private final String cvk;

    public CvvCalculator(BankSecurityProperties properties) {
        this.cvk = properties.cvk();
    }

    /** Tri cifre, sa vodećim nulama. */
    public String compute(String pan, int expiryMonth, int expiryYear) {
        String message = LuhnValidator.normalize(pan) + "|"
                + String.format(Locale.ROOT, "%02d%02d", expiryMonth, expiryYear % 100);
        byte[] mac = HmacSupport.hmacSha256(cvk, message);
        int value = ((mac[0] & 0xFF) << 24 | (mac[1] & 0xFF) << 16
                | (mac[2] & 0xFF) << 8 | (mac[3] & 0xFF)) & 0x7FFFFFFF;
        return String.format(Locale.ROOT, "%03d", value % 1000);
    }

    /** Poređenje u konstantnom vremenu, da trajanje provere ne otkriva cifre CVV-a. */
    public boolean matches(String pan, int expiryMonth, int expiryYear, String cvv) {
        if (cvv == null || !cvv.matches("\\d{3}")) {
            return false;
        }
        return MessageDigest.isEqual(
                compute(pan, expiryMonth, expiryYear).getBytes(StandardCharsets.US_ASCII),
                cvv.getBytes(StandardCharsets.US_ASCII));
    }
}

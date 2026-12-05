package com.example.acquirer_bank.common.crypto;

import com.example.acquirer_bank.common.util.LuhnValidator;
import com.example.acquirer_bank.config.BankSecurityProperties;
import org.springframework.stereotype.Component;

import java.util.HexFormat;

/**
 * Keyed hash PAN-a (HMAC-SHA256) za pretragu kartice u bazi.
 * PAN se nikad ne čuva u čistom obliku (PCI DSS 3.5.1); bez ključa se hash ne može
 * napasti rečnikom svih mogućih PAN-ova.
 */
@Component
public class PanHasher {

    private final String key;

    public PanHasher(BankSecurityProperties properties) {
        this.key = properties.panHmacKey();
    }

    /** 64 heksadecimalna karaktera. */
    public String hash(String pan) {
        return HexFormat.of().formatHex(HmacSupport.hmacSha256(key, LuhnValidator.normalize(pan)));
    }
}

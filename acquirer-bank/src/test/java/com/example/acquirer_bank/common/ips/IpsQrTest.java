package com.example.acquirer_bank.common.ips;

import com.example.acquirer_bank.common.util.AccountNumbers;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IpsQrTest {

    private static final String ACCOUNT = AccountNumbers.build("265", 1);
    private static final String REFERENCE = IpsQr.model97("123456789012");

    private static IpsQr sample() {
        return IpsQr.transfer(ACCOUNT, "Parking servis d.o.o.", new BigDecimal("1234.5"), "221",
                "Plaćanje porudžbine", REFERENCE);
    }

    @Test
    void generisaniSadrzajJePoNbsFormatuIProlaziValidator() {
        String payload = sample().toPayload();

        assertThat(payload).isEqualTo("K:PR|V:01|C:1|R:" + ACCOUNT + "|N:Parking servis d.o.o.|I:RSD1234,50"
                + "|SF:221|S:Plaćanje porudžbine|RO:" + REFERENCE);
        assertThat(IpsQr.parse(payload)).isEqualTo(sample());
    }

    @Test
    void pozivNaBrojPoModelu97ImaIspravanKontrolniBroj() {
        assertThat(REFERENCE).startsWith("97").hasSize(16);
        String wrongControl = "97" + (REFERENCE.charAt(2) == '0' ? '1' : '0') + REFERENCE.substring(3);

        assertThatThrownBy(() -> IpsQr.parse(sample().toPayload().replace(REFERENCE, wrongControl)))
                .hasMessageContaining("RO");
    }

    @Test
    void validatorOdbijaNeispravanSadrzaj() {
        String ok = sample().toPayload();

        // račun sa pogrešnim kontrolnim brojem
        String badAccount = ACCOUNT.substring(0, 16) + (ACCOUNT.endsWith("00") ? "01" : "00");
        assertThatThrownBy(() -> IpsQr.parse(ok.replace(ACCOUNT, badAccount))).hasMessageContaining("R:");
        // strana valuta i decimalna tačka
        assertThatThrownBy(() -> IpsQr.parse(ok.replace("RSD1234,50", "EUR10,00"))).hasMessageContaining("I:");
        assertThatThrownBy(() -> IpsQr.parse(ok.replace("RSD1234,50", "RSD1234.50"))).hasMessageContaining("I:");
        // šifra plaćanja mora počinjati sa 1 ili 2
        assertThatThrownBy(() -> IpsQr.parse(ok.replace("SF:221", "SF:321"))).hasMessageContaining("SF");
        // obavezna oznaka i redosled
        assertThatThrownBy(() -> IpsQr.parse(ok.replace("|N:Parking servis d.o.o.", ""))).hasMessageContaining("N");
        assertThatThrownBy(() -> IpsQr.parse("V:01|K:PR|C:1|R:" + ACCOUNT + "|N:X|I:RSD1,00|SF:221"))
                .hasMessageContaining("redosledu");
        // nula dinara
        assertThatThrownBy(() -> IpsQr.parse(ok.replace("RSD1234,50", "RSD0,00"))).hasMessageContaining("I:");
    }
}

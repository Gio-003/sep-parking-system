package com.example.card_plugin.controller;

import com.example.card_plugin.dto.bank.BankCallback;
import com.example.card_plugin.exception.CardPluginException;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.BankStatusSync;
import com.example.card_plugin.service.bank.BankUnavailableException;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Callback banke. Dostupan je samo na mTLS portu (9083), samo sa sertifikatom banke
 * ({@code MtlsConfig}). Status iz callback-a se i dalje ne upisuje: uvek se potvrđuje upitom
 * banci ({@link BankStatusSync}), pa ni kompromitovan sertifikat ne može da podmetne ishod.
 * <p>
 * 200: callback je obrađen (i ako banka još nema ishod; tada ga kasnije uzima reconciler).
 * 404: nepoznat zahtev. 503: banka nije odgovorila na proveru, pa neka ponovi callback.
 */
@Slf4j
@RestController
public class BankCallbackController {

    private final CardPaymentRepository repository;
    private final BankStatusSync statusSync;

    public BankCallbackController(CardPaymentRepository repository, BankStatusSync statusSync) {
        this.repository = repository;
        this.statusSync = statusSync;
    }

    @PostMapping("/card/callbacks/bank")
    public ResponseEntity<Void> callback(@Valid @RequestBody BankCallback callback) {
        CardPayment payment = repository.findByAcquirerMerchantIdAndStanAndPspTimestamp(
                        callback.merchantId(), callback.stan(), callback.pspTimestamp())
                .filter(p -> callback.paymentId() == null || p.getPaymentId() == null
                        || p.getPaymentId().equals(callback.paymentId()))
                .orElseThrow(() -> {
                    log.warn("Callback za nepoznat zahtev (merchant {}, STAN {})", callback.merchantId(), callback.stan());
                    return new CardPluginException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno");
                });
        log.info("Callback banke za {}: {} (proverava se upitom banci)", payment.getPspTransactionId(),
                callback.status());
        try {
            BankStatusSync.SyncResult result = statusSync.syncAfterCallback(payment);
            if (callback.status() != null && result.payment().getStatus().isFinal()
                    && callback.status().toCardStatus() != result.payment().getStatus()) {
                log.warn("Callback za {} je tvrdio {}, a banka potvrđuje {}", payment.getPspTransactionId(),
                        callback.status(), result.payment().getStatus());
            }
        } catch (BankUnavailableException e) {
            log.warn("Callback za {}: banka nije potvrdila status ({})", payment.getPspTransactionId(), e.getMessage());
            throw new CardPluginException(HttpStatus.SERVICE_UNAVAILABLE, "Status trenutno nije moguće potvrditi");
        }
        return ResponseEntity.ok().build();
    }
}

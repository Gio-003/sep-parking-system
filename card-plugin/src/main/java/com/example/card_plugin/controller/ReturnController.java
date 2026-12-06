package com.example.card_plugin.controller;

import com.example.card_plugin.config.CoreProperties;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.BankStatusSync;
import com.example.card_plugin.service.bank.BankUnavailableException;
import com.example.card_plugin.service.core.CoreNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;

/**
 * (c) Povratak kupca posle forme banke: {@code GET /card/return?paymentId=…&status=…}.
 * <p>
 * {@code status} iz URL-a se namerno ne čita (kupac može da ga izmeni). Ako ishod još nije
 * poznat, plugin pita banku i Core-u javlja status pre preusmerenja. Kupac uvek ide na Core
 * ({@code /checkout/{id}/return}, javna putanja Core-a), koji ga preusmerava na URL prodavca prema statusu
 * iz svoje baze. Ništa iz zahteva se ne vraća u odgovoru.
 */
@Slf4j
@RestController
public class ReturnController {

    static final String NOT_FOUND_PAGE = """
            <!doctype html>
            <html lang="sr"><head><meta charset="utf-8"><title>Plaćanje nije pronađeno</title></head>
            <body style="font-family:sans-serif;max-width:32rem;margin:4rem auto;padding:0 1rem">
            <h1>Plaćanje nije pronađeno</h1>
            <p>Link za povratak nije ispravan ili je plaćanje obrisano. Vratite se na sajt prodavca.</p>
            </body></html>
            """;

    private final CardPaymentRepository repository;
    private final BankStatusSync statusSync;
    private final CoreNotifier coreNotifier;
    private final CoreProperties coreProperties;

    public ReturnController(CardPaymentRepository repository, BankStatusSync statusSync, CoreNotifier coreNotifier,
                            CoreProperties coreProperties) {
        this.repository = repository;
        this.statusSync = statusSync;
        this.coreNotifier = coreNotifier;
        this.coreProperties = coreProperties;
    }

    @GetMapping("/card/return")
    public ResponseEntity<String> customerReturn(@RequestParam(name = "paymentId", required = false) String paymentIdParam) {
        Optional<CardPayment> found = parse(paymentIdParam).flatMap(repository::findByPaymentId);
        if (found.isEmpty()) {
            log.warn("Povratak kupca sa nepoznatim paymentId");
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8))
                    .body(NOT_FOUND_PAGE);
        }
        CardPayment payment = found.get();
        if (!payment.getStatus().isFinal()) {
            try {
                payment = statusSync.sync(payment, BankStatusSync.Notify.SYNC_FIRST).payment();
            } catch (BankUnavailableException e) {
                log.warn("Povratak kupca za {}: banka nije potvrdila status ({}); Core će ga saznati kasnije",
                        payment.getPspTransactionId(), e.getMessage());
            }
        } else if (payment.getCoreNotifiedAt() == null) {
            // status je upisan (npr. callback-om), a pozadinsko javljanje možda još traje:
            // jedan pokušaj odmah, Core je idempotentan za isti status
            coreNotifier.deliver(payment.getId(), 1);
        }
        log.info("Povratak kupca za {} (status {}), preusmerenje na Core", payment.getPspTransactionId(),
                payment.getStatus());
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, coreReturnUrl(payment.getPspTransactionId()).toString())
                .build();
    }

    private URI coreReturnUrl(UUID pspTransactionId) {
        return UriComponentsBuilder.fromUriString(coreProperties.publicUrl())
                .path("/checkout/{id}/return")
                .buildAndExpand(pspTransactionId)
                .toUri();
    }

    private static Optional<UUID> parse(String value) {
        if (value == null || value.length() != 36) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}

package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/**
 * (c) Povratak kupca: {@code GET /checkout/{id}/return}. Status se čita iz baze PSP-a (nikad iz
 * URL-a), pa se kupac šalje na successUrl / failedUrl / errorUrl prodavca. Ishod još nepoznat:
 * successUrl sa {@code status=pending}; prodavac tada čeka webhook ili pita status.
 * <p>
 * Javno (browser kupca). Nepoznata transakcija dobija jednostavnu HTML stranicu, bez
 * preusmerenja i bez ičega iz zahteva.
 */
@RestController
@Tag(name = "Checkout (kupac)")
@SecurityRequirements
public class CheckoutReturnController {

    static final String NOT_FOUND_PAGE = """
            <!DOCTYPE html>
            <html lang="sr"><head><meta charset="utf-8"><title>Plaćanje nije pronađeno</title></head>
            <body><h1>Plaćanje nije pronađeno</h1><p>Vratite se na sajt prodavca.</p></body></html>
            """;
    static final String NO_URL_PAGE = """
            <!DOCTYPE html>
            <html lang="sr"><head><meta charset="utf-8"><title>Plaćanje</title></head>
            <body><h1>Plaćanje je obrađeno</h1><p>Vratite se na sajt prodavca.</p></body></html>
            """;

    private final CheckoutService service;

    public CheckoutReturnController(CheckoutService service) {
        this.service = service;
    }

    @GetMapping("/checkout/{pspTransactionId}/return")
    @Operation(summary = "Preusmerenje kupca na URL prodavca prema statusu iz PSP-a")
    ResponseEntity<String> customerReturn(@PathVariable String pspTransactionId) {
        Optional<PspTransaction> found = parse(pspTransactionId).flatMap(service::findForReturn);
        if (found.isEmpty()) {
            return page(HttpStatus.NOT_FOUND, NOT_FOUND_PAGE);
        }
        PspTransaction t = found.get();
        Client client = t.getClient();
        TransactionStatus status = t.getStatus();
        String base = switch (status) {
            case SUCCESS, INITIATED, REDIRECTED, REFUND_PENDING -> client.getSuccessUrl();
            case FAILED, EXPIRED, REFUNDED -> client.getFailedUrl();
            case ERROR -> client.getErrorUrl();
        };
        if (base == null || base.isBlank()) {
            return page(HttpStatus.OK, NO_URL_PAGE);
        }
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(base)
                .queryParam("merchantOrderId", t.getMerchantOrderId());
        if (!status.isFinal()) {
            target.queryParam("status", "pending");
        }
        URI location = target.encode().build().toUri();
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.LOCATION, location.toString())
                .build();
    }

    private static ResponseEntity<String> page(HttpStatus status, String html) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .body(html);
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

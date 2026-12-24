package com.example.parking_backend.payment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

/**
 * Webhook PSP-a (docs/parking-psp-api.md, odeljak 3). Jedini izvor istine za aktivaciju sesije,
 * zajedno sa upitom statusa; redirect korisnika na stranicu rezultata nikad ne menja porudžbinu.
 * <ol>
 *   <li>potpis se proverava nad sirovim telom, pre parsiranja: pogrešan ili istekao → 401;</li>
 *   <li>isti događaj više puta → 200 bez promene;</li>
 *   <li>svaki obrađen događaj → 200, i kad se ne poklapa sa porudžbinom (ponavljanje ne bi pomoglo).</li>
 * </ol>
 * Odgovara brzo (PSP čeka najviše 5 s): obrada je jedan upit nad bazom.
 */
@Slf4j
@RestController
public class PspWebhookController {

    static final String SIGNATURE_HEADER = "X-PSP-Signature";
    static final int MAX_BODY_BYTES = 16 * 1024;

    private final WebhookSignatureVerifier verifier;
    private final PspWebhookService webhooks;
    private final JsonMapper json;

    public PspWebhookController(WebhookSignatureVerifier verifier, PspWebhookService webhooks, JsonMapper json) {
        this.verifier = verifier;
        this.webhooks = webhooks;
        this.json = json;
    }

    @PostMapping(value = "/api/payments/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> webhook(@RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
                                        @RequestBody byte[] body) {
        if (body.length > MAX_BODY_BYTES) {
            return ResponseEntity.status(413).build();
        }
        Optional<String> problem = verifier.problem(signature, body);
        if (problem.isPresent()) {
            log.warn("Webhook odbijen (401): {}", problem.get());
            return ResponseEntity.status(401).build();
        }
        PspWebhookEvent event;
        try {
            event = json.readValue(body, PspWebhookEvent.class);
        } catch (JacksonException e) {
            log.warn("Webhook sa ispravnim potpisom, ali telo nije ispravan JSON");
            return ResponseEntity.badRequest().build();
        }
        if (event.eventId() == null || event.eventId().isBlank() || event.eventId().length() > 64) {
            log.warn("Webhook bez ispravnog eventId");
            return ResponseEntity.badRequest().build();
        }
        try {
            webhooks.handle(event);
        } catch (DataIntegrityViolationException e) {
            // isti događaj je istovremeno obrađen u drugom zahtevu; ova obrada je poništena
            log.info("Webhook {} je istovremeno obrađen dvaput; drugi prijem je zanemaren", event.eventId());
        }
        return ResponseEntity.ok().build();
    }
}

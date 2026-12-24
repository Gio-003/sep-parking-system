package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.payment.webhook.WebhookSettingsService.WebhookView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** Webhook podešavanja ulogovanog klijenta (JWT dashboard-a, rola CLIENT). */
@RestController
@RequestMapping("/api/client/webhook")
@PreAuthorize("hasRole('CLIENT')")
@Tag(name = "Webhook (klijent)")
public class ClientWebhookController {

    private final WebhookSettingsService service;

    public ClientWebhookController(WebhookSettingsService service) {
        this.service = service;
    }

    public record UpdateWebhookRequest(@NotBlank(message = "Obavezno polje") String url) {
    }

    public record WebhookSecretResponse(String secret) {
    }

    @GetMapping
    @Operation(summary = "Trenutni webhook URL i da li je tajna podešena (tajna se ne vraća)")
    WebhookView get(Principal principal) {
        return service.get(principal.getName());
    }

    @PutMapping
    @Operation(summary = "Postavljanje webhook URL-a")
    WebhookView setUrl(@Valid @RequestBody UpdateWebhookRequest request, Principal principal) {
        return service.setUrl(principal.getName(), request.url());
    }

    @PostMapping("/secret")
    @Operation(summary = "Nova tajna za potpis; prikazuje se samo jednom, stara prestaje da važi")
    ResponseEntity<WebhookSecretResponse> rotateSecret(Principal principal) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new WebhookSecretResponse(service.rotateSecret(principal.getName())));
    }
}

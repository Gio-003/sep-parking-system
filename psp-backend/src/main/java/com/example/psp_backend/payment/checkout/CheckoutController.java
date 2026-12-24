package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.payment.checkout.CheckoutService.Choice;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * API stranice za izbor načina plaćanja (psp-checkout, port 4202). Javan: otvara ga browser
 * kupca, a UUID transakcije u putanji je nepogodiv.
 */
@RestController
@RequestMapping("/checkout/api/{pspTransactionId}")
@Tag(name = "Checkout (kupac)")
@SecurityRequirements
public class CheckoutController {

    private final CheckoutService service;

    public CheckoutController(CheckoutService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Podaci o plaćanju i ponuđeni načini plaćanja")
    ResponseEntity<CheckoutView> view(@PathVariable UUID pspTransactionId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.view(pspTransactionId));
    }

    @PostMapping("/methods/{code}")
    @Operation(summary = "Izbor načina plaćanja; vraća adresu na koju se kupac preusmerava")
    ResponseEntity<Choice> choose(@PathVariable UUID pspTransactionId,
                                  @PathVariable @Pattern(regexp = "[A-Za-z]{1,20}", message = "Neispravan kod") String code) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.choose(pspTransactionId, code));
    }
}

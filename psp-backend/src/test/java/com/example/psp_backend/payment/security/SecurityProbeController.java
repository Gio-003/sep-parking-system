package com.example.psp_backend.payment.security;

import com.example.psp_backend.common.exception.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * Samo za testove: endpointi pod sva tri prefiksa PaymentSecurityConfig-a, dok pravi kontroleri
 * ne postoje. U paketu payment, pa važi i PaymentExceptionHandler.
 */
@RestController
class SecurityProbeController {

    record AmountRequest(@NotNull @Positive BigDecimal amount) {
    }

    @GetMapping("/api/v1/probe")
    String merchant(@AuthenticationPrincipal MerchantPrincipal merchant) {
        return merchant.merchantId();
    }

    @GetMapping("/api/v1/probe/conflict")
    String conflict() {
        throw new BusinessException(HttpStatus.CONFLICT, "Porudžbina već postoji sa drugim iznosom");
    }

    @GetMapping("/api/v1/probe/boom")
    String boom() {
        throw new IllegalStateException("interna greška sa detaljima koji ne smeju napolje");
    }

    @PostMapping("/api/v1/probe/amount")
    String amount(@Valid @RequestBody AmountRequest request) {
        return request.amount().toPlainString();
    }

    @GetMapping("/api/internal/probe")
    String plugin(@AuthenticationPrincipal PluginPrincipal plugin) {
        return plugin.methodCode();
    }

    @GetMapping("/checkout/probe")
    String checkout() {
        return "javno";
    }
}

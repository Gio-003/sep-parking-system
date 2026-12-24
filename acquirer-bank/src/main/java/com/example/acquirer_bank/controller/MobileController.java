package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.dto.QrPayResponse;
import com.example.acquirer_bank.dto.QrPreviewResponse;
import com.example.acquirer_bank.mobile.MobileAuthInterceptor;
import com.example.acquirer_bank.mobile.MobileService;
import com.example.acquirer_bank.service.QrPaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * API mobilne aplikacije banke kupca (bank-mobile). Sve osim prijave traži JWT klijenta
 * ({@link MobileAuthInterceptor}); plaća se uvek sa računa prijavljenog klijenta.
 */
@RestController
@RequestMapping("/bank/mobile")
@RequiredArgsConstructor
public class MobileController {

    public record LoginRequest(@NotBlank @Size(max = 50) String username, @NotBlank @Size(max = 72) String password) {
    }

    public record PreviewRequest(@NotBlank(message = "Prazan QR kod") @Size(max = 1000) String payload) {
    }

    public record PayRequest(@NotNull UUID paymentId) {
    }

    private final MobileService mobile;
    private final QrPaymentService qr;

    @PostMapping("/login")
    public MobileService.LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return mobile.login(request.username(), request.password());
    }

    @GetMapping("/account")
    public MobileService.AccountResponse account(@RequestAttribute(MobileAuthInterceptor.USER_ATTRIBUTE) Long userId) {
        return mobile.accountView(userId);
    }

    /** Skenirani QR kod: provera i prikaz pre potvrde. */
    @PostMapping("/qr/preview")
    public QrPreviewResponse preview(@RequestAttribute(MobileAuthInterceptor.USER_ATTRIBUTE) Long userId,
                                     @Valid @RequestBody PreviewRequest request) {
        return qr.preview(mobile.account(userId).getId(), request.payload());
    }

    @PostMapping("/qr/pay")
    public QrPayResponse pay(@RequestAttribute(MobileAuthInterceptor.USER_ATTRIBUTE) Long userId,
                             @Valid @RequestBody PayRequest request) {
        return qr.pay(mobile.account(userId).getId(), request.paymentId());
    }
}

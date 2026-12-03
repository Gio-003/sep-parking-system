package com.example.card_plugin.controller;

import com.example.card_plugin.dto.InitPaymentRequest;
import com.example.card_plugin.dto.InitPaymentResponse;
import com.example.card_plugin.service.PaymentInitService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API za PSP Core ({@code X-Internal-Token} proverava {@code InternalTokenFilter}). */
@RestController
@RequestMapping("/card/api/payments")
public class PaymentController {

    private final PaymentInitService initService;

    public PaymentController(PaymentInitService initService) {
        this.initService = initService;
    }

    /** (a) Init: 201 za novu formu, 200 za ponovljen init sa istim pspTransactionId. */
    @PostMapping
    public ResponseEntity<InitPaymentResponse> init(@Valid @RequestBody InitPaymentRequest request) {
        PaymentInitService.InitResult result = initService.init(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.response());
    }
}

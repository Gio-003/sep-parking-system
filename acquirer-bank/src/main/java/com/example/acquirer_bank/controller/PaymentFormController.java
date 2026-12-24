package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.dto.CardPaymentRequest;
import com.example.acquirer_bank.dto.CardPaymentResponse;
import com.example.acquirer_bank.dto.PaymentFormResponse;
import com.example.acquirer_bank.service.CardPaymentService;
import com.example.acquirer_bank.service.PaymentRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** API za formu za plaćanje (bank-payment-form) koju otvara kupac. */
@RestController
@RequestMapping("/bank/pay")
@RequiredArgsConstructor
public class PaymentFormController {

    private final PaymentRequestService paymentRequestService;
    private final CardPaymentService cardPaymentService;

    @GetMapping("/{paymentId}")
    public PaymentFormResponse form(@PathVariable UUID paymentId) {
        return paymentRequestService.getForm(paymentId);
    }

    @PostMapping("/{paymentId}")
    public CardPaymentResponse pay(@PathVariable UUID paymentId, @Valid @RequestBody CardPaymentRequest request) {
        return cardPaymentService.pay(paymentId, request);
    }
}

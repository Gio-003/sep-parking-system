package com.example.paypal_plugin.controller;

import com.example.paypal_plugin.dto.InitPaymentRequest;
import com.example.paypal_plugin.dto.InitPaymentResponse;
import com.example.paypal_plugin.dto.PaymentStatusResponse;
import com.example.paypal_plugin.exception.PayPalPluginException;
import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.repository.PayPalPaymentRepository;
import com.example.paypal_plugin.service.PaymentInitService;
import com.example.paypal_plugin.service.PaymentSync;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** API za PSP Core ({@code X-Internal-Token}) */
@RestController
@RequestMapping("/paypal/api/payments")
public class PaymentController {

    private final PaymentInitService initService;
    private final PayPalPaymentRepository repository;
    private final PaymentSync sync;

    public PaymentController(PaymentInitService initService, PayPalPaymentRepository repository, PaymentSync sync) {
        this.initService = initService;
        this.repository = repository;
        this.sync = sync;
    }

    @PostMapping
    public ResponseEntity<InitPaymentResponse> init(@Valid @RequestBody InitPaymentRequest request) {
        PaymentInitService.InitResult result = initService.init(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.response());
    }

    @GetMapping("/{pspTransactionId}")
    public PaymentStatusResponse status(@PathVariable UUID pspTransactionId) {
        PayPalPayment payment = repository.findByPspTransactionId(pspTransactionId)
                .orElseThrow(() -> new PayPalPluginException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno"));
        return PaymentStatusResponse.from(sync.sync(payment, false));
    }
}

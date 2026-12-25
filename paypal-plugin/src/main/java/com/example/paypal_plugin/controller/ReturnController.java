package com.example.paypal_plugin.controller;

import com.example.paypal_plugin.config.CoreProperties;
import com.example.paypal_plugin.exception.PayPalPluginException;
import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.repository.PayPalPaymentRepository;
import com.example.paypal_plugin.service.PaymentSync;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

/** Povratak kupca sa PayPal-a; {@code token} je ID ordera. */
@RestController
public class ReturnController {

    private final PayPalPaymentRepository repository;
    private final PaymentSync sync;
    private final CoreProperties core;

    public ReturnController(PayPalPaymentRepository repository, PaymentSync sync, CoreProperties core) {
        this.repository = repository;
        this.sync = sync;
        this.core = core;
    }

    @GetMapping("/paypal/return")
    public ResponseEntity<Void> approved(@RequestParam("token") String orderId) {
        return toCore(sync.sync(find(orderId), true));
    }

    @GetMapping("/paypal/cancel")
    public ResponseEntity<Void> cancelled(@RequestParam("token") String orderId) {
        return toCore(sync.cancel(find(orderId)));
    }

    private PayPalPayment find(String orderId) {
        return repository.findByOrderId(orderId)
                .orElseThrow(() -> new PayPalPluginException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno"));
    }

    private ResponseEntity<Void> toCore(PayPalPayment payment) {
        URI location = UriComponentsBuilder.fromUriString(core.publicUrl())
                .path("/checkout/{id}/return")
                .buildAndExpand(payment.getPspTransactionId())
                .toUri();
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, location.toString()).build();
    }
}

package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.dto.QrPageResponse;
import com.example.acquirer_bank.service.QrPaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Stranica banke sa IPS QR kodom (bank-payment-form, /qr/:paymentId), koju otvara kupac. */
@RestController
@RequestMapping("/bank/qr")
@RequiredArgsConstructor
public class QrPageController {

    private final QrPaymentService qr;

    @GetMapping("/{paymentId}")
    public QrPageResponse page(@PathVariable UUID paymentId) {
        return qr.page(paymentId);
    }
}

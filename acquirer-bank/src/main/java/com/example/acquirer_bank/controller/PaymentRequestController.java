package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.dto.CreatePaymentRequest;
import com.example.acquirer_bank.dto.CreatePaymentResponse;
import com.example.acquirer_bank.dto.TransactionStatusResponse;
import com.example.acquirer_bank.service.PaymentRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

/**
 * API za PSP (card-plugin), server-server. Kasnije se štiti mTLS-om (sertifikat PSP-a).
 */
@RestController
@RequestMapping("/bank/api")
@RequiredArgsConstructor
public class PaymentRequestController {

    private final PaymentRequestService paymentRequestService;

    /** Nova forma za plaćanje: 201 za novu, 200 za ponovljen isti zahtev. */
    @PostMapping("/payment-requests")
    public ResponseEntity<CreatePaymentResponse> create(@Valid @RequestBody CreatePaymentRequest request) {
        PaymentRequestService.CreateResult result = paymentRequestService.create(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.response());
    }

    /** Status po MERCHANT_ID + STAN + PSP_TIMESTAMP, kad PSP nije dobio callback. */
    @GetMapping("/transactions")
    public TransactionStatusResponse status(
            @RequestParam String merchantId,
            @RequestParam String stan,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant pspTimestamp) {
        return paymentRequestService.getStatus(merchantId, stan, pspTimestamp);
    }
}

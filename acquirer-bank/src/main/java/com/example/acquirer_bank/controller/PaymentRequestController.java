package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.dto.CreatePaymentRequest;
import com.example.acquirer_bank.dto.CreatePaymentResponse;
import com.example.acquirer_bank.dto.RefundRequest;
import com.example.acquirer_bank.dto.RefundResponse;
import com.example.acquirer_bank.dto.TransactionStatusResponse;
import com.example.acquirer_bank.exception.BankException;
import com.example.acquirer_bank.model.PaymentMethod;
import com.example.acquirer_bank.security.ClientCertificateFilter;
import com.example.acquirer_bank.service.PaymentRequestService;
import com.example.acquirer_bank.service.RefundService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

/**
 * API za PSP (card-plugin i qr-plugin), server-server, samo na mTLS portu (sertifikat plugina).
 */
@RestController
@RequestMapping("/bank/api")
@RequiredArgsConstructor
public class PaymentRequestController {

    private final PaymentRequestService paymentRequestService;
    private final RefundService refundService;

    /** Nova forma za plaćanje: 201 za novu, 200 za ponovljen isti zahtev. */
    @PostMapping("/payment-requests")
    public ResponseEntity<CreatePaymentResponse> create(@Valid @RequestBody CreatePaymentRequest request) {
        PaymentRequestService.CreateResult result = paymentRequestService.create(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.response());
    }

    /**
     * Novi zahtev za plaćanje IPS QR kodom (qr-plugin): isti podaci i ista pravila kao forma,
     * PAYMENT_URL vodi na stranicu sa QR kodom.
     */
    @PostMapping("/qr-payment-requests")
    public ResponseEntity<CreatePaymentResponse> createQr(@Valid @RequestBody CreatePaymentRequest request) {
        PaymentRequestService.CreateResult result = paymentRequestService.create(request, PaymentMethod.QR);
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

    /**
     * Refundacija RESERVED transakcije. Samo card-plugin (CN); ponovljen zahtev vraća isti ishod.
     */
    @PostMapping("/refunds")
    public RefundResponse refund(@Valid @RequestBody RefundRequest request, HttpServletRequest http) {
        Object client = http.getAttribute(ClientCertificateFilter.CLIENT_ATTRIBUTE);
        if (client != null && !"card-plugin".equals(client)) {
            throw new BankException(HttpStatus.FORBIDDEN, "Klijentski sertifikat nije dozvoljen");
        }
        return refundService.refund(request);
    }
}

package com.example.qr_plugin.controller;

import com.example.qr_plugin.dto.InitPaymentRequest;
import com.example.qr_plugin.dto.InitPaymentResponse;
import com.example.qr_plugin.dto.PaymentStatusResponse;
import com.example.qr_plugin.exception.QrPluginException;
import com.example.qr_plugin.model.QrPayment;
import com.example.qr_plugin.repository.QrPaymentRepository;
import com.example.qr_plugin.service.BankStatusSync;
import com.example.qr_plugin.service.PaymentInitService;
import com.example.qr_plugin.service.bank.BankUnavailableException;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** API za PSP Core ({@code X-Internal-Token} proverava {@code InternalTokenFilter}). */
@Slf4j
@RestController
@RequestMapping("/qr/api/payments")
public class PaymentController {

    private final PaymentInitService initService;
    private final QrPaymentRepository repository;
    private final BankStatusSync statusSync;

    public PaymentController(PaymentInitService initService, QrPaymentRepository repository,
                             BankStatusSync statusSync) {
        this.initService = initService;
        this.repository = repository;
        this.statusSync = statusSync;
    }

    /** (a) Init: 201 za novu formu, 200 za ponovljen init sa istim pspTransactionId. */
    @PostMapping
    public ResponseEntity<InitPaymentResponse> init(@Valid @RequestBody InitPaymentRequest request) {
        PaymentInitService.InitResult result = initService.init(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.response());
    }

    /**
     * Status kod plugina, kad Core ne dobije (b). Ako ishod još nije poznat, plugin prvo pita banku;
     * ako banka ne odgovori, vraća trenutni status (PENDING ili INITIATED).
     */
    @GetMapping("/{pspTransactionId}")
    public PaymentStatusResponse status(@PathVariable UUID pspTransactionId) {
        QrPayment payment = repository.findByPspTransactionId(pspTransactionId)
                .orElseThrow(() -> new QrPluginException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno"));
        if (!payment.getStatus().isFinal()) {
            try {
                payment = statusSync.sync(payment).payment();
            } catch (BankUnavailableException e) {
                log.warn("Upit Core-a za {}: banka nije odgovorila ({})", pspTransactionId, e.getMessage());
            }
        }
        return PaymentStatusResponse.from(payment);
    }
}

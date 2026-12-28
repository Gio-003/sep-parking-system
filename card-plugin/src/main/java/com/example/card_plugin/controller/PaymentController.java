package com.example.card_plugin.controller;

import com.example.card_plugin.dto.InitPaymentRequest;
import com.example.card_plugin.dto.InitPaymentResponse;
import com.example.card_plugin.dto.PaymentStatusResponse;
import com.example.card_plugin.exception.CardPluginException;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.BankStatusSync;
import com.example.card_plugin.service.PaymentInitService;
import com.example.card_plugin.service.RefundService;
import com.example.card_plugin.service.bank.BankUnavailableException;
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
@RequestMapping("/card/api/payments")
public class PaymentController {

    private final PaymentInitService initService;
    private final CardPaymentRepository repository;
    private final BankStatusSync statusSync;
    private final RefundService refundService;

    public PaymentController(PaymentInitService initService, CardPaymentRepository repository,
                             BankStatusSync statusSync, RefundService refundService) {
        this.initService = initService;
        this.repository = repository;
        this.statusSync = statusSync;
        this.refundService = refundService;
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
        CardPayment payment = repository.findByPspTransactionId(pspTransactionId)
                .orElseThrow(() -> new CardPluginException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno"));
        if (!payment.getStatus().isFinal() || payment.getStatus().watchesRefund()) {
            try {
                payment = statusSync.sync(payment).payment();
            } catch (BankUnavailableException e) {
                log.warn("Upit Core-a za {}: banka nije odgovorila ({})", pspTransactionId, e.getMessage());
            }
        }
        return PaymentStatusResponse.from(payment);
    }

    /**
     * Refundacija SUCCESS plaćanja. Ponovljen poziv sa istim {@code pspTransactionId} vraća isti ishod.
     * 200 REFUNDED kad banka potvrdi; 202 REFUND_PENDING kad banka nije dostupna.
     */
    @PostMapping("/{pspTransactionId}/refund")
    public ResponseEntity<PaymentStatusResponse> refund(@PathVariable UUID pspTransactionId) {
        RefundService.RefundResult result = refundService.refund(pspTransactionId);
        return ResponseEntity.status(result.httpStatus()).body(result.body());
    }
}

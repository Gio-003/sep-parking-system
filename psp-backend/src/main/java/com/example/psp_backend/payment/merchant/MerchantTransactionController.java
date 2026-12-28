package com.example.psp_backend.payment.merchant;

import com.example.psp_backend.common.exception.BusinessException;
import com.example.psp_backend.payment.security.MerchantPrincipal;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.RefundService;
import com.example.psp_backend.payment.transaction.TransactionService;
import com.example.psp_backend.payment.transaction.TransactionService.InitCommand;
import com.example.psp_backend.payment.transaction.TransactionService.InitResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * API za prodavca (parking): pokretanje plaćanja i upit statusa. Autentifikacija je API ključ
 * (PaymentSecurityConfig); prodavac vidi samo svoje transakcije, tuđa daje 404.
 */
@RestController
@RequestMapping("/api/v1/transactions")
@PreAuthorize("hasAuthority('ROLE_MERCHANT')")
@Tag(name = "Transakcije (prodavac)", description = "Zaglavlja X-Merchant-Id i X-Api-Key")
public class MerchantTransactionController {

    private final TransactionService service;
    private final RefundService refunds;

    public MerchantTransactionController(TransactionService service, RefundService refunds) {
        this.service = service;
        this.refunds = refunds;
    }

    @PostMapping
    @Operation(summary = "Pokretanje plaćanja (201 nova, 200 ponovljen isti zahtev, 409 drugi iznos ili valuta)")
    ResponseEntity<InitTransactionResponse> init(@AuthenticationPrincipal MerchantPrincipal merchant,
                                                 @Valid @RequestBody InitTransactionRequest request) {
        InitResult result = service.init(merchant.clientId(), new InitCommand(request.merchantOrderId(),
                request.amount(), request.currency(), request.merchantTimestamp().toInstant()));
        PspTransaction t = result.transaction();
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(InitTransactionResponse.of(t, service.paymentPageUrl(t)));
    }

    @GetMapping
    @Operation(summary = "Upit statusa: tačno jedan od parametara merchantOrderId i globalTransactionId")
    TransactionStatusResponse status(@AuthenticationPrincipal MerchantPrincipal merchant,
                                     @RequestParam(required = false) String merchantOrderId,
                                     @RequestParam(required = false) String globalTransactionId) {
        boolean byOrder = merchantOrderId != null && !merchantOrderId.isBlank();
        boolean byGlobal = globalTransactionId != null && !globalTransactionId.isBlank();
        if (byOrder == byGlobal) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "Navesti tačno jedan parametar: merchantOrderId ili globalTransactionId");
        }
        PspTransaction t = byOrder
                ? service.findByMerchantOrderId(merchant.clientId(), merchantOrderId)
                : service.findByGlobalTransactionId(merchant.clientId(), globalTransactionId);
        return TransactionStatusResponse.of(t);
    }

    @PostMapping("/{pspTransactionId}/refund")
    @Operation(summary = "Refundacija SUCCESS transakcije (200 REFUNDED, 202 REFUND_PENDING, 409 inače)")
    ResponseEntity<TransactionStatusResponse> refund(@AuthenticationPrincipal MerchantPrincipal merchant,
                                                     @PathVariable UUID pspTransactionId) {
        RefundService.RefundResult result = refunds.refund(merchant.clientId(), pspTransactionId);
        return ResponseEntity.status(result.httpStatus()).body(TransactionStatusResponse.of(result.transaction()));
    }
}

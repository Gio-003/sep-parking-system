package com.example.psp_backend.payment.internal;

import com.example.psp_backend.common.exception.BusinessException;
import com.example.psp_backend.payment.error.InvalidFieldException;
import com.example.psp_backend.payment.security.PluginPrincipal;
import com.example.psp_backend.payment.transaction.PluginStatusReport;
import com.example.psp_backend.payment.transaction.TransactionTransitions;
import com.example.psp_backend.payment.transaction.TransactionTransitions.Outcome;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.UUID;

/**
 * (b) Plugin javlja ishod plaćanja ({@code X-Internal-Token}). Odgovori po
 * docs/card-plugin-api.md: 200 primljeno (i kad je isti status već upisan), 409 drugi završni
 * status ili tuđa transakcija, 404 nepoznata transakcija.
 */
@RestController
@RequestMapping("/api/internal/transactions")
@PreAuthorize("hasAuthority('ROLE_PLUGIN')")
@Tag(name = "Interni API (plugin-i)", description = "Zaglavlje X-Internal-Token")
public class InternalTransactionController {

    private final TransactionTransitions transitions;

    public InternalTransactionController(TransactionTransitions transitions) {
        this.transitions = transitions;
    }

    public record StatusResponse(UUID pspTransactionId, TransactionStatus status) {
    }

    @PostMapping("/{pspTransactionId}/status")
    @Operation(summary = "Ishod plaćanja od plugina (samo završni statusi)")
    StatusResponse status(@AuthenticationPrincipal PluginPrincipal plugin, @PathVariable UUID pspTransactionId,
                          @Valid @RequestBody PluginStatusRequest request) {
        if (!plugin.methodCode().equals(request.method().toUpperCase(Locale.ROOT))) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Plugin sme da javlja samo za svoj način plaćanja");
        }
        if (!request.status().isFinal()) {
            throw new InvalidFieldException("status", "Dozvoljeni su samo SUCCESS, FAILED, ERROR, EXPIRED i REFUNDED");
        }
        if (request.status() == TransactionStatus.SUCCESS
                && (request.globalTransactionId() == null || request.acquirerTimestamp() == null)) {
            throw new InvalidFieldException("globalTransactionId",
                    "Za SUCCESS su obavezni globalTransactionId i acquirerTimestamp");
        }
        Outcome outcome = transitions.applyPluginStatus(pspTransactionId, plugin.methodCode(), new PluginStatusReport(
                request.status(), request.paymentId(), request.stan(), request.pspTimestamp(),
                request.globalTransactionId(), request.acquirerTimestamp()), plugin.methodCode());
        return switch (outcome.result()) {
            case APPLIED, UNCHANGED -> new StatusResponse(pspTransactionId, outcome.status());
            case NOT_FOUND -> throw new BusinessException(HttpStatus.NOT_FOUND, outcome.message());
            case CONFLICT -> throw new BusinessException(HttpStatus.CONFLICT, outcome.message());
        };
    }
}

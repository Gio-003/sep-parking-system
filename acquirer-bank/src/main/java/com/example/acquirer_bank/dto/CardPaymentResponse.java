package com.example.acquirer_bank.dto;

import java.util.UUID;

/**
 * Ishod plaćanja za formu. {@code redirectUrl} vraća kupca na PSP; status u njemu je
 * samo za prikaz, PSP veruje isključivo callback-u ili upitu za status.
 */
public record CardPaymentResponse(UUID paymentId, PaymentStatus status, String message, String redirectUrl) {
}

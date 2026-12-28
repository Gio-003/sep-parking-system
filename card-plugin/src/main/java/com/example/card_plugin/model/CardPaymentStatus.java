package com.example.card_plugin.model;

/**
 * Status plaćanja karticom kod plugina. Završni statusi su isti oni koji se šalju PSP Core-u.
 * <ul>
 *     <li>{@code INITIATED}: red je upisan, banka još nije vratila formu (ili je poziv pukao)</li>
 *     <li>{@code PENDING}: banka je vratila PAYMENT_URL, čeka se ishod</li>
 *     <li>{@code SUCCESS}, {@code FAILED}, {@code ERROR}, {@code EXPIRED}: ishod plaćanja (banka:
 *     RESERVED, DECLINED, ERROR, EXPIRED)</li>
 *     <li>{@code REFUND_PENDING}: refundacija je zatražena, banka još nije potvrdila</li>
 *     <li>{@code REFUNDED}: banka je otpustila rezervaciju</li>
 * </ul>
 */
public enum CardPaymentStatus {
    INITIATED,
    PENDING,
    SUCCESS,
    FAILED,
    ERROR,
    EXPIRED,
    REFUND_PENDING,
    REFUNDED;

    /** Ishod koji se šalje Core-u. {@code REFUND_PENDING} se ne šalje; čeka se {@code REFUNDED}. */
    public boolean isFinal() {
        return this != INITIATED && this != PENDING && this != REFUND_PENDING;
    }

    /** Init sa istim {@code pspTransactionId} više ne sme da traži novu formu. */
    public boolean isClosedForInit() {
        return this != INITIATED && this != PENDING;
    }

    /**
     * Tokom započete refundacije banka se i dalje pita. {@code SUCCESS} se ne prati periodično:
     * banka ne može sama da refundira.
     */
    public boolean watchesRefund() {
        return this == REFUND_PENDING;
    }
}

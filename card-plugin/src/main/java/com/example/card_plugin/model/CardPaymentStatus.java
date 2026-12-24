package com.example.card_plugin.model;

/**
 * Status plaćanja karticom kod plugina. Završni statusi su isti oni koji se šalju PSP Core-u.
 * <ul>
 *     <li>{@code INITIATED}: red je upisan, banka još nije vratila formu (ili je poziv pukao)</li>
 *     <li>{@code PENDING}: banka je vratila PAYMENT_URL, čeka se ishod</li>
 *     <li>{@code SUCCESS}, {@code FAILED}, {@code ERROR}, {@code EXPIRED}: završni (banka:
 *     RESERVED, DECLINED, ERROR, EXPIRED)</li>
 * </ul>
 */
public enum CardPaymentStatus {
    INITIATED,
    PENDING,
    SUCCESS,
    FAILED,
    ERROR,
    EXPIRED;

    public boolean isFinal() {
        return this != INITIATED && this != PENDING;
    }
}

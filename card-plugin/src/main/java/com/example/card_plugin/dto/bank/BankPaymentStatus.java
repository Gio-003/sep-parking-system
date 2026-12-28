package com.example.card_plugin.dto.bank;

import com.example.card_plugin.model.CardPaymentStatus;

/** Status plaćanja kako ga saopštava banka (callback i upit za status). */
public enum BankPaymentStatus {
    PENDING,
    RESERVED,
    DECLINED,
    ERROR,
    EXPIRED,
    REFUNDED;

    /**
     * Status za Core: RESERVED→SUCCESS, DECLINED→FAILED, ERROR→ERROR, EXPIRED→EXPIRED,
     * REFUNDED→REFUNDED. {@code REFUNDED} se nikad ne mapira na SUCCESS ni na ERROR.
     */
    public CardPaymentStatus toCardStatus() {
        return switch (this) {
            case PENDING -> CardPaymentStatus.PENDING;
            case RESERVED -> CardPaymentStatus.SUCCESS;
            case DECLINED -> CardPaymentStatus.FAILED;
            case ERROR -> CardPaymentStatus.ERROR;
            case EXPIRED -> CardPaymentStatus.EXPIRED;
            case REFUNDED -> CardPaymentStatus.REFUNDED;
        };
    }
}

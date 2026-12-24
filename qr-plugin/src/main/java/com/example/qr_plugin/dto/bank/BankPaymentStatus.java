package com.example.qr_plugin.dto.bank;

import com.example.qr_plugin.model.QrPaymentStatus;

/** Status plaćanja kako ga saopštava banka (upit za status). */
public enum BankPaymentStatus {
    PENDING,
    RESERVED,
    DECLINED,
    ERROR,
    EXPIRED;

    /** Status za Core: RESERVED→SUCCESS, DECLINED→FAILED, ERROR→ERROR, EXPIRED→EXPIRED. */
    public QrPaymentStatus toQrStatus() {
        return switch (this) {
            case PENDING -> QrPaymentStatus.PENDING;
            case RESERVED -> QrPaymentStatus.SUCCESS;
            case DECLINED -> QrPaymentStatus.FAILED;
            case ERROR -> QrPaymentStatus.ERROR;
            case EXPIRED -> QrPaymentStatus.EXPIRED;
        };
    }
}

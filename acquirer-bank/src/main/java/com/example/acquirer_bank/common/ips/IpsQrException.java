package com.example.acquirer_bank.common.ips;

/** Sadržaj nije ispravan IPS QR kod; poruka kaže koje pravilo nije ispunjeno. */
public class IpsQrException extends IllegalArgumentException {

    public IpsQrException(String message) {
        super(message);
    }
}

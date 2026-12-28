package com.example.parking_backend.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/** Drugo produženje iste sesije dok prvo čeka plaćanje (slučaj 6): 409 i link na postojeće plaćanje. */
@Getter
public class ExtensionInProgressException extends ParkingException {

    private final String paymentPageUrl;

    public ExtensionInProgressException(String paymentPageUrl) {
        super(HttpStatus.CONFLICT, "Produženje je već u toku");
        this.paymentPageUrl = paymentPageUrl;
    }
}

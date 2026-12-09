package com.example.parking_backend.pricing;

import com.example.parking_backend.common.ParkingException;
import org.springframework.http.HttpStatus;

/** Zahtev je suprotan pravilima zone (trajanje, vreme naplate): 422 sa porukom za korisnika. */
public class ParkingRuleViolation extends ParkingException {

    public ParkingRuleViolation(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}

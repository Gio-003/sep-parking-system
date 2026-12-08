package com.example.parking_backend.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/** Poslovna greška sa HTTP statusom i porukom za korisnika (na srpskom, bez internih detalja). */
@Getter
public class ParkingException extends RuntimeException {

    private final HttpStatus status;

    public ParkingException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public static ParkingException notFound(String message) {
        return new ParkingException(HttpStatus.NOT_FOUND, message);
    }

    public static ParkingException conflict(String message) {
        return new ParkingException(HttpStatus.CONFLICT, message);
    }

    public static ParkingException badRequest(String message) {
        return new ParkingException(HttpStatus.BAD_REQUEST, message);
    }
}

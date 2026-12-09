package com.example.qr_plugin.dto.bank;

/** Samo poruka iz bankinog {@code ApiError}; ostala polja plugin ne koristi. */
public record BankErrorBody(String message) {
}

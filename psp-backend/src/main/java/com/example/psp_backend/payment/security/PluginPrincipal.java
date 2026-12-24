package com.example.psp_backend.payment.security;

/** Plugin autentifikovan internim tokenom na /api/internal/**; {@code methodCode} je npr. CARD. */
public record PluginPrincipal(String methodCode) {
}

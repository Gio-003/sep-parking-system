package com.example.psp_backend.payment.security;

/**
 * Prodavac autentifikovan API ključem na /api/v1/**. Kontroleri ga dobijaju sa
 * {@code @AuthenticationPrincipal}.
 */
public record MerchantPrincipal(Long clientId, String merchantId) {
}

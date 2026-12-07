package com.example.psp_backend.payment.security;

import jakarta.servlet.http.HttpServletRequest;

/** Putanje koje pokriva PaymentSecurityConfig. */
final class PaymentPaths {

    static final String MERCHANT_API = "/api/v1/";
    static final String INTERNAL_API = "/api/internal/";
    static final String CHECKOUT = "/checkout/";

    private PaymentPaths() {
    }

    static boolean isMerchantApi(HttpServletRequest request) {
        return path(request).startsWith(MERCHANT_API);
    }

    static boolean isInternalApi(HttpServletRequest request) {
        return path(request).startsWith(INTERNAL_API);
    }

    /** putanja bez context path-a, kako je vidi aplikacija */
    private static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        return context != null && !context.isEmpty() && uri.startsWith(context) ? uri.substring(context.length()) : uri;
    }
}

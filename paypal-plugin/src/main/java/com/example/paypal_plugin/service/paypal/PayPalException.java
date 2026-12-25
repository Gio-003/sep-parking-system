package com.example.paypal_plugin.service.paypal;

/** {@code status} 0 znači da odgovora nije bilo. {@code body} služi za prepoznavanje PayPal issue koda. */
public class PayPalException extends RuntimeException {

    private final int status;
    private final String body;

    public PayPalException(int status, String body) {
        super("PayPal HTTP " + status);
        this.status = status;
        this.body = body == null ? "" : body;
    }

    public int status() {
        return status;
    }

    public boolean hasIssue(String issue) {
        return body.contains("\"" + issue + "\"");
    }

    /** PayPal je zahtev odbio; ponavljanje istog zahteva ne pomaže */
    public boolean isRejection() {
        return status == 400 || status == 422;
    }
}

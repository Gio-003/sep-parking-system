package com.example.paypal_plugin.service.paypal;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/** Deo odgovora Orders v2 koji plugin koristi */
public record PayPalOrder(String id, String status, List<Link> links,
                          @JsonProperty("purchase_units") List<Unit> purchaseUnits) {

    public record Link(String href, String rel) {
    }

    public record Unit(Payments payments) {
    }

    public record Payments(List<Capture> captures) {
    }

    public record Capture(String id, String status, Amount amount,
                          @JsonProperty("create_time") Instant createTime) {
    }

    public record Amount(@JsonProperty("currency_code") String currencyCode, String value) {
    }

    public String approvalUrl() {
        if (links == null) {
            return null;
        }
        return links.stream()
                .filter(l -> "payer-action".equals(l.rel()) || "approve".equals(l.rel()))
                .map(Link::href)
                .findFirst()
                .orElse(null);
    }

    public Capture capture() {
        if (purchaseUnits == null) {
            return null;
        }
        return purchaseUnits.stream()
                .filter(u -> u.payments() != null && u.payments().captures() != null)
                .flatMap(u -> u.payments().captures().stream())
                .findFirst()
                .orElse(null);
    }
}

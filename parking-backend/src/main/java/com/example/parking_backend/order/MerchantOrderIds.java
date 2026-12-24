package com.example.parking_backend.order;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;

/**
 * MERCHANT_ORDER_ID: {@code ORD-<godina>-<12 nasumičnih znakova>}, npr. ORD-2026-7KQ2M9XA4BFD.
 * Nasumičan (spec: "Generiše se nasumično"), pa ne otkriva broj porudžbina i ne može se pogoditi.
 * Dozvoljeni znakovi su podskup onih koje PSP prima ({@code [A-Za-z0-9._-]{1,64}}).
 */
public final class MerchantOrderIds {

    /** bez 0/O i 1/I, da se lakše čita */
    private static final char[] ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final int RANDOM_LENGTH = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private MerchantOrderIds() {
    }

    public static String next(Instant now) {
        StringBuilder sb = new StringBuilder("ORD-").append(now.atZone(ZoneOffset.UTC).getYear()).append('-');
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
